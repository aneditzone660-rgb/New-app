package com.example.vault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.documentfile.provider.DocumentFile
import com.example.data.db.VaultCategory
import com.example.data.db.VaultItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import kotlin.coroutines.coroutineContext

sealed class PinVerifyResult {
    data object Success : PinVerifyResult()
    data class Invalid(val attemptsRemaining: Int) : PinVerifyResult()
    data class LockedOut(val remainingSeconds: Long) : PinVerifyResult()
}

data class VaultFileMeta(
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val extension: String,
)

/**
 * Cryptographic manager for KazisTube's Private Store / Secure Vault.
 *
 * Security design:
 * - Files are AES-256-GCM encrypted using an Android Keystore master key.
 * - Encrypted files and encrypted thumbnails live strictly inside app-private
 *   filesDir/private_vault/ with a .nomedia marker so MediaStore never indexes them.
 * - PIN/password is hashed with PBKDF2WithHmacSHA256 (120,000 iterations) and a
 *   random 16-byte salt, compared in constant time via MessageDigest.isEqual().
 * - Full EOF verification drains CipherInputStream so the 128-bit GCM auth tag is
 *   cryptographically checked before declaring any import successful.
 * - Streaming 64 KB buffers avoid loading large videos/files into memory.
 */
class VaultCryptoManager(private val context: Context) {

    private val prefs = context.getSharedPreferences(AUTH_PREFS, Context.MODE_PRIVATE)
    private val keyAlias = "kazistube_vault_master_v1"

    val vaultDir: File = File(context.filesDir, "private_vault").apply {
        mkdirs()
        runCatching { File(this, ".nomedia").createNewFile() }
    }
    private val thumbDir: File = File(vaultDir, ".thumbs").apply {
        mkdirs()
        runCatching { File(this, ".nomedia").createNewFile() }
    }
    private val tempViewDir: File = File(context.cacheDir, "vault_view_tmp").apply { mkdirs() }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun isPinConfigured(): Boolean =
        prefs.getString(KEY_PIN_HASH, null).isNullOrBlank().not() &&
            prefs.getString(KEY_PIN_SALT, null).isNullOrBlank().not()

    fun getLockoutRemainingSeconds(): Long {
        val until = prefs.getLong(KEY_LOCKOUT_UNTIL, 0L)
        val remainingMs = until - System.currentTimeMillis()
        return if (remainingMs > 0L) (remainingMs + 999L) / 1000L else 0L
    }

    fun setupOrChangePin(newPin: String) {
        require(newPin.length >= 4) { "PIN must be at least 4 characters." }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = pbkdf2(newPin, salt)
        prefs.edit()
            .putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .apply()
        Arrays.fill(salt, 0)
        Arrays.fill(hash, 0)
    }

    fun verifyPin(candidatePin: String): PinVerifyResult {
        val lockout = getLockoutRemainingSeconds()
        if (lockout > 0L) return PinVerifyResult.LockedOut(lockout)

        val storedSaltB64 = prefs.getString(KEY_PIN_SALT, null) ?: return PinVerifyResult.Invalid(0)
        val storedHashB64 = prefs.getString(KEY_PIN_HASH, null) ?: return PinVerifyResult.Invalid(0)
        val salt = Base64.decode(storedSaltB64, Base64.NO_WRAP)
        val storedHash = Base64.decode(storedHashB64, Base64.NO_WRAP)
        val computed = pbkdf2(candidatePin, salt)

        val match = MessageDigest.isEqual(storedHash, computed)
        Arrays.fill(salt, 0)
        Arrays.fill(storedHash, 0)
        Arrays.fill(computed, 0)

        return if (match) {
            prefs.edit().putInt(KEY_FAILED_ATTEMPTS, 0).putLong(KEY_LOCKOUT_UNTIL, 0L).apply()
            PinVerifyResult.Success
        } else {
            val fails = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
            if (fails >= MAX_ATTEMPTS_BEFORE_LOCKOUT) {
                val cooldownSec = when {
                    fails >= 10 -> 300L
                    fails >= 8 -> 120L
                    else -> 30L
                }
                prefs.edit()
                    .putInt(KEY_FAILED_ATTEMPTS, fails)
                    .putLong(KEY_LOCKOUT_UNTIL, System.currentTimeMillis() + cooldownSec * 1000L)
                    .apply()
                PinVerifyResult.LockedOut(cooldownSec)
            } else {
                prefs.edit().putInt(KEY_FAILED_ATTEMPTS, fails).apply()
                PinVerifyResult.Invalid(MAX_ATTEMPTS_BEFORE_LOCKOUT - fails)
            }
        }
    }

    fun encryptShortSecret(plain: String): String {
        if (plain.isBlank()) return ""
        return runCatching {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
            val iv = cipher.iv
            val plainBytes = plain.toByteArray(Charsets.UTF_8)
            val encrypted = cipher.doFinal(plainBytes)
            Arrays.fill(plainBytes, 0)
            "${Base64.encodeToString(iv, Base64.NO_WRAP)}:${Base64.encodeToString(encrypted, Base64.NO_WRAP)}"
        }.getOrDefault("")
    }

    fun decryptShortSecret(blob: String): String {
        if (blob.isBlank() || !blob.contains(":")) return ""
        return runCatching {
            val parts = blob.split(":", limit = 2)
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val data = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plain = cipher.doFinal(data)
            val result = String(plain, Charsets.UTF_8)
            Arrays.fill(plain, 0)
            result
        }.getOrDefault("")
    }

    fun querySourceMeta(sourceUri: Uri): VaultFileMeta {
        val resolver = context.contentResolver
        var displayName = sourceUri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "vault_item"
        var sizeBytes = 0L
        runCatching {
            resolver.query(
                sourceUri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)?.ifBlank { displayName } ?: displayName
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                    }
                }
            }
        }
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mimeType = resolver.getType(sourceUri)?.takeIf { it.isNotBlank() }
            ?: guessMimeFromExtension(ext)
        return VaultFileMeta(
            displayName = displayName,
            sizeBytes = sizeBytes,
            mimeType = mimeType,
            extension = ext,
        )
    }

    /**
     * Collects readable files from a user-selected SAF directory tree (capped safely).
     */
    suspend fun collectFilesFromTree(treeUri: Uri, maxFiles: Int = 200): List<Uri> = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
        val results = mutableListOf<Uri>()
        fun walk(dir: DocumentFile, depth: Int) {
            if (depth > 4 || results.size >= maxFiles) return
            val children = runCatching { dir.listFiles() }.getOrNull() ?: return
            for (child in children) {
                if (results.size >= maxFiles) break
                if (child.isDirectory) {
                    walk(child, depth + 1)
                } else if (child.isFile && child.canRead()) {
                    results.add(child.uri)
                }
            }
        }
        walk(root, 0)
        results
    }

    /**
     * Imports a user-selected URI into AES-256-GCM encrypted app-private storage using
     * streaming 64 KB buffers, full-EOF GCM authentication tag verification, and encrypted
     * thumbnail generation for photos and videos.
     */
    suspend fun encryptAndImportFile(
        sourceUri: Uri,
        onProgress: ((copiedBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): Result<VaultItemEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val meta = querySourceMeta(sourceUri)
            val category = categorizeMime(meta.mimeType, meta.extension)
            val encryptedName = "${UUID.randomUUID()}.kvlt"
            val destFile = File(vaultDir, encryptedName)
            val thumbFile = thumbFileFor(encryptedName)

            val masterKey = getOrCreateMasterKey()
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
            cipher.init(Cipher.ENCRYPT_MODE, masterKey)
            val iv = cipher.iv
            var copiedBytes = 0L

            try {
                val input = resolver.openInputStream(sourceUri)
                    ?: throw IOException("Could not open selected file.")

                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                var lastProgressBytes = 0L
                try {
                    input.use { stream ->
                        CipherOutputStream(FileOutputStream(destFile), cipher).use { cos ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = stream.read(buffer)
                                if (read == -1) break
                                cos.write(buffer, 0, read)
                                copiedBytes += read
                                if (onProgress != null && copiedBytes - lastProgressBytes >= PROGRESS_STEP_BYTES) {
                                    lastProgressBytes = copiedBytes
                                    onProgress(copiedBytes, meta.sizeBytes)
                                }
                            }
                            cos.flush()
                        }
                    }
                } finally {
                    Arrays.fill(buffer, 0)
                }

                if (copiedBytes == 0L || !destFile.exists() || destFile.length() <= GCM_TAG_BYTES) {
                    throw IOException("Selected file is empty or could not be encrypted.")
                }

                onProgress?.invoke(copiedBytes, if (meta.sizeBytes > 0L) meta.sizeBytes else copiedBytes)

                // Full-EOF verification: draining CipherInputStream forces Android Keystore /
                // Conscrypt to verify the entire 128-bit AES-GCM authentication tag.
                val verifyCipher = Cipher.getInstance(AES_GCM_TRANSFORM)
                verifyCipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_BITS, iv))
                var verifiedBytes = 0L
                val verifyBuf = ByteArray(STREAM_BUFFER_SIZE)
                try {
                    CipherInputStream(FileInputStream(destFile), verifyCipher).use { cis ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = cis.read(verifyBuf)
                            if (n == -1) break
                            verifiedBytes += n
                        }
                    }
                } finally {
                    Arrays.fill(verifyBuf, 0)
                }
                if (verifiedBytes != copiedBytes) {
                    throw IOException("Encryption integrity check failed (verified $verifiedBytes of $copiedBytes bytes).")
                }

                // Generate and encrypt thumbnail strictly inside private_vault/.thumbs/
                if (category == VaultCategory.PHOTO || category == VaultCategory.VIDEO) {
                    runCatching {
                        val thumbBytes = createThumbnailJpeg(sourceUri, category == VaultCategory.VIDEO)
                        if (thumbBytes != null && thumbBytes.isNotEmpty()) {
                            writeEncryptedThumbnail(thumbFile, thumbBytes, masterKey)
                            Arrays.fill(thumbBytes, 0)
                        }
                    }
                }
            } catch (e: Exception) {
                destFile.delete()
                thumbFile.delete()
                throw e
            }

            VaultItemEntity(
                displayName = meta.displayName,
                encryptedFileName = encryptedName,
                mimeType = meta.mimeType,
                category = category.name,
                sizeBytes = copiedBytes,
                originalExtension = meta.extension,
                ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
            )
        }
    }

    /**
     * Checks that the encrypted vault payload exists and contains at least ciphertext + GCM tag.
     */
    fun isEncryptedFilePresent(item: VaultItemEntity): Boolean {
        val file = safeVaultChild(vaultDir, item.encryptedFileName) ?: return false
        return file.exists() && file.isFile && file.length() > GCM_TAG_BYTES
    }

    /**
     * Decrypts a photo/video thumbnail strictly into an in-memory Bitmap after authentication.
     * Never writes unencrypted thumbnail bytes to disk.
     */
    suspend fun decryptThumbnailBitmap(item: VaultItemEntity): Bitmap? = withContext(Dispatchers.IO) {
        val thumbFile = thumbFileFor(item.encryptedFileName)
        if (!thumbFile.exists() || thumbFile.length() <= GCM_IV_BYTES + GCM_TAG_BYTES) {
            return@withContext null
        }
        runCatching {
            val allBytes = thumbFile.readBytes()
            val iv = allBytes.copyOfRange(0, GCM_IV_BYTES)
            val cipherBytes = allBytes.copyOfRange(GCM_IV_BYTES, allBytes.size)
            Arrays.fill(allBytes, 0)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plain = cipher.doFinal(cipherBytes)
            Arrays.fill(cipherBytes, 0)
            val bmp = BitmapFactory.decodeByteArray(plain, 0, plain.size)
            Arrays.fill(plain, 0)
            bmp
        }.getOrNull()
    }

    /**
     * Decrypts a vault item strictly into app-private cacheDir/vault_view_tmp/ for in-vault viewing.
     */
    suspend fun decryptToTempPreview(item: VaultItemEntity): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val encFile = safeVaultChild(vaultDir, item.encryptedFileName)
                ?: throw IOException("Invalid vault file reference.")
            if (!encFile.exists()) throw IOException("Encrypted vault file is missing.")
            val iv = Base64.decode(item.ivBase64, Base64.NO_WRAP)
            val suffix = item.originalExtension.filter { it.isLetterOrDigit() }.ifBlank { "bin" }
            val outFile = File(tempViewDir, "preview_${item.id}_${System.currentTimeMillis()}.$suffix")

            val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val buffer = ByteArray(STREAM_BUFFER_SIZE)
            try {
                CipherInputStream(FileInputStream(encFile), cipher).use { cis ->
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = cis.read(buffer)
                            if (read == -1) break
                            fos.write(buffer, 0, read)
                        }
                        fos.flush()
                    }
                }
            } catch (e: Exception) {
                outFile.delete()
                throw e
            } finally {
                Arrays.fill(buffer, 0)
            }
            if (!outFile.exists() || (item.sizeBytes > 0L && outFile.length() == 0L)) {
                outFile.delete()
                throw IOException("Decrypted preview is empty. The encryption key or file may be corrupted.")
            }
            outFile
        }
    }

    /**
     * Exports a decrypted copy directly to a user-chosen SAF destination URI.
     */
    suspend fun exportToDestinationUri(item: VaultItemEntity, targetUri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encFile = safeVaultChild(vaultDir, item.encryptedFileName)
                    ?: throw IOException("Invalid vault file reference.")
                if (!encFile.exists()) throw IOException("Encrypted vault file is missing.")
                val iv = Base64.decode(item.ivBase64, Base64.NO_WRAP)
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
                val out = context.contentResolver.openOutputStream(targetUri)
                    ?: throw IOException("Could not open export destination.")
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                try {
                    CipherInputStream(FileInputStream(encFile), cipher).use { cis ->
                        out.use { fos ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = cis.read(buffer)
                                if (read == -1) break
                                fos.write(buffer, 0, read)
                            }
                            fos.flush()
                        }
                    }
                } finally {
                    Arrays.fill(buffer, 0)
                }
            }
        }

    /**
     * Attempts to delete a user-confirmed original document URI after verified encryption.
     * Returns false gracefully if the storage provider does not allow programmatic deletion.
     */
    suspend fun deleteOriginalDocument(sourceUri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (DocumentsContract.isDocumentUri(context, sourceUri)) {
                DocumentsContract.deleteDocument(context.contentResolver, sourceUri)
            } else {
                DocumentFile.fromSingleUri(context, sourceUri)?.delete()
                    ?: (context.contentResolver.delete(sourceUri, null, null) > 0)
            }
        }.getOrDefault(false)
    }

    fun deleteEncryptedFile(item: VaultItemEntity) {
        safeVaultChild(vaultDir, item.encryptedFileName)?.let { file ->
            if (file.exists()) runCatching { file.delete() }
        }
        val thumb = thumbFileFor(item.encryptedFileName)
        if (thumb.exists()) runCatching { thumb.delete() }
    }

    fun wipeTempViewCache() {
        runCatching {
            tempViewDir.listFiles()?.forEach { it.delete() }
        }
    }

    fun getEncryptedVaultDiskSize(): Long {
        val dataSize = vaultDir.listFiles()?.sumOf {
            if (it.isFile && it.name != ".nomedia") it.length() else 0L
        } ?: 0L
        val thumbSize = thumbDir.listFiles()?.sumOf {
            if (it.isFile && it.name != ".nomedia") it.length() else 0L
        } ?: 0L
        return dataSize + thumbSize
    }

    private fun thumbFileFor(encryptedFileName: String): File {
        val safeName = File(encryptedFileName).name
        return File(thumbDir, "$safeName.thm")
    }

    private fun safeVaultChild(baseDir: File, fileName: String): File? {
        if (fileName.isBlank()) return null
        val candidate = File(baseDir, File(fileName).name)
        val baseCanonical = runCatching { baseDir.canonicalPath }.getOrNull() ?: return null
        val candCanonical = runCatching { candidate.canonicalPath }.getOrNull() ?: return null
        return if (candCanonical.startsWith(baseCanonical + File.separator)) candidate else null
    }

    private fun writeEncryptedThumbnail(dest: File, plainJpeg: ByteArray, key: SecretKey) {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val enc = cipher.doFinal(plainJpeg)
        FileOutputStream(dest).use { fos ->
            fos.write(iv)
            fos.write(enc)
            fos.flush()
        }
    }

    private fun createThumbnailJpeg(sourceUri: Uri, isVideo: Boolean): ByteArray? {
        val bitmap: Bitmap = if (isVideo) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, sourceUri)
                val raw = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: return null
                scaleDown(raw, THUMB_MAX_PX)
            } finally {
                runCatching { retriever.release() }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(sourceUri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > THUMB_MAX_PX * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = context.contentResolver.openInputStream(sourceUri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null
            scaleDown(decoded, THUMB_MAX_PX)
        }
        return try {
            ByteArrayOutputStream().use { baos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 75, baos)
                baos.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun scaleDown(src: Bitmap, maxDim: Int): Bitmap {
        val w = src.width
        val h = src.height
        val longest = maxOf(w, h)
        if (longest <= maxDim) return src
        val ratio = maxDim.toFloat() / longest.toFloat()
        val dstW = (w * ratio).toInt().coerceAtLeast(1)
        val dstH = (h * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, dstW, dstH, true)
        if (scaled !== src) src.recycle()
        return scaled
    }

    private fun pbkdf2(pin: String, salt: ByteArray): ByteArray {
        val chars = pin.toCharArray()
        val spec = PBEKeySpec(chars, salt, PBKDF2_ITERATIONS, 256)
        val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val derived = skf.generateSecret(spec).encoded
        Arrays.fill(chars, '\u0000')
        return derived
    }

    internal fun categorizeMime(mime: String, ext: String): VaultCategory = when {
        mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp", "avif") ->
            VaultCategory.PHOTO
        mime.startsWith("video/") || ext in setOf("mp4", "webm", "mkv", "mov", "3gp", "ts", "m4v", "avi", "flv") ->
            VaultCategory.VIDEO
        mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac", "amr") ->
            VaultCategory.AUDIO
        mime.contains("pdf") ||
            mime.startsWith("text/") ||
            mime.contains("word") ||
            mime.contains("spreadsheet") ||
            mime.contains("presentation") ||
            ext in setOf("pdf", "doc", "docx", "txt", "xlsx", "xls", "pptx", "ppt", "csv", "json", "md", "rtf", "epub", "zip", "rar", "7z") ->
            VaultCategory.DOCUMENT
        else -> VaultCategory.OTHER
    }

    private fun guessMimeFromExtension(ext: String): String = when (ext) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "heic", "heif" -> "image/heic"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "ts" -> "video/mp2t"
        "3gp" -> "video/3gpp"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg", "opus" -> "audio/ogg"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain"
        "csv" -> "text/csv"
        "json" -> "application/json"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }

    companion object {
        private const val AUTH_PREFS = "kazis_vault_auth"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until"
        private const val PBKDF2_ITERATIONS = 120_000
        private const val MAX_ATTEMPTS_BEFORE_LOCKOUT = 5
        private const val AES_GCM_TRANSFORM = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = 16L
        private const val GCM_IV_BYTES = 12
        private const val STREAM_BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_STEP_BYTES = 128L * 1024L
        private const val THUMB_MAX_PX = 256
    }
}
