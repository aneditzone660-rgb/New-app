package com.example.vault

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.example.data.db.VaultCategory
import com.example.data.db.VaultItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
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
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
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

sealed class OriginalDeleteResult {
    data object Deleted : OriginalDeleteResult()
    data class RequiresSystemConfirmation(val intentSender: IntentSender) : OriginalDeleteResult()
    data class UnsupportedOrDenied(val reason: String) : OriginalDeleteResult()
}

data class MoveVerificationSummary(
    val encryptedFileExists: Boolean,
    val authTagVerified: Boolean,
    val decryptVerified: Boolean,
    val dbRecordVerified: Boolean,
    val originalDeleted: Boolean,
) {
    val allEncryptionAndDbVerified: Boolean
        get() = encryptedFileExists && authTagVerified && decryptVerified && dbRecordVerified
    val fullyMoved: Boolean
        get() = allEncryptionAndDbVerified && originalDeleted
}

/**
 * Cryptographic manager for KazisTube's Private Store / Secure Vault.
 *
 * Security & reliability design (v2 envelope format `KVT2`):
 * - Each imported file uses a fresh random 256-bit AES Data Encryption Key (DEK)
 *   encrypted (wrapped) ONCE with the Android Keystore master key (`kazistube_vault_master_v1`).
 * - Bulk streaming uses in-process JCA AES-256-GCM with explicit `cipher.update()` + `cipher.doFinal()`
 *   into a temporary `.part` file, `fd.sync()`, full-EOF explicit GCM auth-tag verification,
 *   and atomic move into `filesDir/private_vault/`. This eliminates Android Keystore Binder IPC
 *   stalls at 100% and prevents `CipherOutputStream`/`CipherInputStream` from swallowing tag errors.
 * - Backward compatible with legacy v1 `.kvlt` files encrypted directly with the master key.
 * - Zero private filenames, file contents, keys, or PINs are ever written to logs.
 */
class VaultCryptoManager(private val context: Context) {

    private val prefs = context.getSharedPreferences(AUTH_PREFS, Context.MODE_PRIVATE)
    private val keyAlias = "kazistube_vault_master_v1"
    private val secureRandom = SecureRandom()

    // Fallback strictly for pure JVM / Robolectric unit tests where AndroidKeyStore HAL is absent
    private var testOnlySoftwareKey: SecretKey? = null

    val vaultDir: File = File(context.filesDir, "private_vault").apply {
        mkdirs()
        runCatching { File(this, ".nomedia").createNewFile() }
    }
    private val tmpImportDir: File = File(vaultDir, ".tmp").apply {
        mkdirs()
        runCatching { File(this, ".nomedia").createNewFile() }
    }
    private val thumbDir: File = File(vaultDir, ".thumbs").apply {
        mkdirs()
        runCatching { File(this, ".nomedia").createNewFile() }
    }
    private val tempViewDir: File = File(context.cacheDir, "vault_view_tmp").apply { mkdirs() }

    private fun getOrCreateMasterKey(): SecretKey {
        return try {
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
            gen.generateKey()
        } catch (e: Throwable) {
            if (e is KeyPermanentlyInvalidatedException) throw e
            testOnlySoftwareKey ?: if (isRobolectricOrJvmTest()) {
                KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also {
                    testOnlySoftwareKey = it
                }
            } else {
                Log.w(LOG_TAG, "Keystore unavailable (${e.javaClass.simpleName})")
                throw IOException("Android Keystore encryption key is unavailable or invalidated.")
            }
        }
    }

    private fun isRobolectricOrJvmTest(): Boolean {
        return Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
            System.getProperty("java.vendor")?.contains("Android", ignoreCase = true) == false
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
        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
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

    /**
     * Attempts to persist read permission for SAF document URIs so batch imports
     * never lose permission mid-run. Fails silently for Photo Picker / non-persistable URIs.
     */
    fun tryPersistReadPermission(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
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
        // Fallback size check via ParcelFileDescriptor when OpenableColumns.SIZE is missing/unknown
        if (sizeBytes <= 0L) {
            runCatching {
                resolver.openAssetFileDescriptor(sourceUri, "r")?.use { afd ->
                    if (afd.length > 0L) sizeBytes = afd.length
                }
            }
        }
        val cleanName = sanitizeDisplayName(displayName)
        val ext = cleanName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mimeType = resolver.getType(sourceUri)?.takeIf { it.isNotBlank() }
            ?: guessMimeFromExtension(ext)
        return VaultFileMeta(
            displayName = cleanName,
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
     * Reliable streaming AES-256-GCM envelope import sequence:
     * 1. Validate URI metadata & available app-private disk space.
     * 2. Open source via ContentResolver.
     * 3. Write encrypted `KVT2` payload (wrapped DEK + explicit `update()`/`doFinal()`)
     *    to temp file `vaultDir/.tmp/<uuid>.kvlt.part` (progress 0..85%).
     * 4. Flush and `fd.sync()` the temp file.
     * 5. Verify full-EOF GCM authentication tag with explicit `update()`/`doFinal()` (progress 86..94%).
     * 6. Move verified temp file atomically to `vaultDir/<uuid>.kvlt` (progress 95%).
     * 7. Generate & encrypt thumbnail strictly inside `private_vault/.thumbs/`.
     * 8. Return entity (caller inserts transactionally into Room, verifies both exist, THEN reports 100%).
     */
    suspend fun encryptAndImportFile(
        sourceUri: Uri,
        existingNames: Set<String> = emptySet(),
        onProgress: ((percent: Int, stageLabel: String) -> Unit)? = null,
    ): Result<VaultItemEntity> = withContext(Dispatchers.IO) {
        val encryptedName = "${UUID.randomUUID()}.kvlt"
        val tempFile = File(tmpImportDir, "$encryptedName.part")
        val finalFile = File(vaultDir, encryptedName)
        val thumbFile = thumbFileFor(encryptedName)

        runCatching {
            val resolver = context.contentResolver
            val meta = querySourceMeta(sourceUri)
            val displayName = resolveUniqueDisplayName(meta.displayName, existingNames)
            val category = categorizeMime(meta.mimeType, meta.extension)

            // Step 1: Check available storage space before allocating buffers/temp files
            val requiredBytes = if (meta.sizeBytes > 0L) meta.sizeBytes + STORAGE_SAFETY_MARGIN_BYTES else MIN_FREE_SPACE_BYTES
            val availableBytes = vaultDir.usableSpace
            if (availableBytes in 1L until requiredBytes) {
                throw IOException("Not enough storage space to encrypt this file safely.")
            }

            onProgress?.invoke(2, "Initializing encryption…")

            // Step 2: Generate random 256-bit DEK and wrap it once with Android Keystore master key
            val masterKey = getOrCreateMasterKey()
            val dekBytes = ByteArray(32).also { secureRandom.nextBytes(it) }
            val fileIv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
            val dekKey = SecretKeySpec(dekBytes, "AES")

            val wrapCipher = Cipher.getInstance(AES_GCM_TRANSFORM)
            wrapCipher.init(Cipher.ENCRYPT_MODE, masterKey)
            val wrappedDekIv = wrapCipher.iv
            val wrappedDek = wrapCipher.doFinal(dekBytes)
            Arrays.fill(dekBytes, 0)

            var copiedBytes = 0L
            var payloadCiphertextStartOffset = 0L

            try {
                // Step 3: Open source stream and encrypt in 64 KB chunks to temp `.part` file
                val input = resolver.openInputStream(sourceUri)
                    ?: throw IOException("Could not open the selected file (permission denied or file moved).")

                val dataCipher = Cipher.getInstance(AES_GCM_TRANSFORM)
                dataCipher.init(Cipher.ENCRYPT_MODE, dekKey, GCMParameterSpec(GCM_TAG_BITS, fileIv))

                val inBuf = ByteArray(STREAM_BUFFER_SIZE)
                var lastReportedPct = 2
                try {
                    FileOutputStream(tempFile).use { fos ->
                        val dos = DataOutputStream(BufferedOutputStream(fos, STREAM_BUFFER_SIZE))
                        dos.write(V2_MAGIC)
                        dos.writeByte(wrappedDekIv.size)
                        dos.write(wrappedDekIv)
                        dos.writeShort(wrappedDek.size)
                        dos.write(wrappedDek)
                        dos.write(fileIv)
                        dos.flush()
                        payloadCiphertextStartOffset = (V2_MAGIC.size + 1 + wrappedDekIv.size + 2 + wrappedDek.size + fileIv.size).toLong()

                        input.use { stream ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = stream.read(inBuf)
                                if (read == -1) break
                                if (read == 0) continue
                                val chunk = dataCipher.update(inBuf, 0, read)
                                if (chunk != null && chunk.isNotEmpty()) {
                                    dos.write(chunk)
                                }
                                copiedBytes += read
                                if (meta.sizeBytes > 0L) {
                                    val pct = 2 + ((copiedBytes * 83L) / meta.sizeBytes).toInt().coerceIn(0, 83)
                                    if (pct > lastReportedPct) {
                                        lastReportedPct = pct
                                        onProgress?.invoke(pct, "Encrypting…")
                                    }
                                }
                            }
                        }

                        // Explicit doFinal() guarantees the 16-byte GCM authentication tag is written
                        val finalTagBytes = dataCipher.doFinal()
                        if (finalTagBytes != null && finalTagBytes.isNotEmpty()) {
                            dos.write(finalTagBytes)
                        }
                        dos.flush()
                        // Flush OS file buffers to disk before verifying
                        runCatching { fos.fd.sync() }
                    }
                } finally {
                    Arrays.fill(inBuf, 0)
                }

                if (copiedBytes == 0L || !tempFile.exists() || tempFile.length() <= payloadCiphertextStartOffset + GCM_TAG_BYTES) {
                    throw IOException("Selected file is empty or encryption produced incomplete output.")
                }

                // Step 4: Explicit full-EOF GCM authentication-tag verification (never swallowed by CipherInputStream)
                onProgress?.invoke(86, "Verifying encrypted file…")
                val verifiedBytes = verifyEncryptedEnvelope(tempFile, masterKey, copiedBytes) { pct ->
                    onProgress?.invoke(86 + ((pct * 8) / 100), "Verifying encrypted file…")
                }
                if (verifiedBytes != copiedBytes) {
                    throw IOException("Encryption integrity check failed (byte count mismatch).")
                }

                // Step 5: Atomic move from temp `.part` file to permanent vault path
                onProgress?.invoke(95, "Finalizing storage…")
                moveFileAtomically(tempFile, finalFile)
                if (!finalFile.exists() || finalFile.length() <= payloadCiphertextStartOffset + GCM_TAG_BYTES) {
                    throw IOException("Could not move encrypted file to Private Store.")
                }

                // Step 6: Generate and encrypt thumbnail strictly inside private_vault/.thumbs/
                if (category == VaultCategory.PHOTO || category == VaultCategory.VIDEO) {
                    runCatching {
                        val thumbBytes = createThumbnailJpeg(sourceUri, category == VaultCategory.VIDEO)
                        if (thumbBytes != null && thumbBytes.isNotEmpty()) {
                            writeEncryptedThumbnail(thumbFile, thumbBytes, masterKey)
                            Arrays.fill(thumbBytes, 0)
                        }
                    }
                }

                VaultItemEntity(
                    displayName = displayName,
                    encryptedFileName = encryptedName,
                    mimeType = meta.mimeType,
                    category = category.name,
                    sizeBytes = copiedBytes,
                    originalExtension = meta.extension,
                    ivBase64 = "$V2_IV_PREFIX${Base64.encodeToString(fileIv, Base64.NO_WRAP)}",
                )
            } catch (e: Exception) {
                Log.w(LOG_TAG, "Vault import failed (${e.javaClass.simpleName})")
                runCatching { tempFile.delete() }
                runCatching { finalFile.delete() }
                runCatching { thumbFile.delete() }
                throw when (e) {
                    is KeyPermanentlyInvalidatedException ->
                        IOException("Device encryption key was invalidated. Reset vault settings to continue.")
                    is AEADBadTagException ->
                        IOException("Encryption verification failed (authentication tag mismatch).")
                    else -> e
                }
            }
        }
    }

    /**
     * Checks that the encrypted vault payload exists and contains at least header + GCM tag.
     */
    fun isEncryptedFilePresent(item: VaultItemEntity): Boolean {
        val file = safeVaultChild(vaultDir, item.encryptedFileName) ?: return false
        return file.exists() && file.isFile && file.length() > GCM_TAG_BYTES
    }

    /**
     * Decrypts a photo/video thumbnail strictly into an in-memory Bitmap after authentication.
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
     * Decrypts a vault item (both `KVT2` envelope and legacy v1 format) strictly into
     * app-private `cacheDir/vault_view_tmp/` for in-vault viewing/playback.
     */
    suspend fun decryptToTempPreview(item: VaultItemEntity): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val encFile = safeVaultChild(vaultDir, item.encryptedFileName)
                ?: throw IOException("Invalid vault file reference.")
            if (!encFile.exists()) throw IOException("Encrypted vault file is missing.")
            val suffix = item.originalExtension.filter { it.isLetterOrDigit() }.ifBlank { "bin" }
            val outFile = File(tempViewDir, "preview_${item.id}_${System.currentTimeMillis()}.$suffix")

            try {
                FileOutputStream(outFile).use { fos ->
                    BufferedOutputStream(fos, STREAM_BUFFER_SIZE).use { bos ->
                        decryptVaultFileToStream(encFile, item.ivBase64) { plainChunk, len ->
                            bos.write(plainChunk, 0, len)
                        }
                        bos.flush()
                    }
                }
            } catch (e: Exception) {
                runCatching { outFile.delete() }
                Log.w(LOG_TAG, "Vault preview decrypt failed (${e.javaClass.simpleName})")
                throw when (e) {
                    is KeyPermanentlyInvalidatedException ->
                        IOException("Device security key was invalidated; file cannot be decrypted.")
                    is AEADBadTagException ->
                        IOException("Encrypted file failed integrity verification and may be corrupted.")
                    else -> e
                }
            }
            if (!outFile.exists() || (item.sizeBytes > 0L && outFile.length() == 0L)) {
                outFile.delete()
                throw IOException("Decrypted preview is empty.")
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
                val out = context.contentResolver.openOutputStream(targetUri)
                    ?: throw IOException("Could not open export destination.")
                out.use { stream ->
                    BufferedOutputStream(stream, STREAM_BUFFER_SIZE).use { bos ->
                        decryptVaultFileToStream(encFile, item.ivBase64) { plainChunk, len ->
                            bos.write(plainChunk, 0, len)
                        }
                        bos.flush()
                    }
                }
            }
        }

    /**
     * Checks whether a source URI still exists / remains readable after a deletion attempt.
     */
    suspend fun doesOriginalUriStillExist(sourceUri: Uri): Boolean = withContext(Dispatchers.IO) {
        if (sourceUri.scheme.equals("file", ignoreCase = true)) {
            val path = sourceUri.path ?: return@withContext false
            return@withContext File(path).exists()
        }
        val queryFound = runCatching {
            context.contentResolver.query(
                sourceUri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor -> cursor.count > 0 }
        }.getOrNull()
        if (queryFound == false) return@withContext false
        if (queryFound == true) return@withContext true

        // Fallback probe via AssetFileDescriptor
        runCatching {
            context.contentResolver.openAssetFileDescriptor(sourceUri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    /**
     * Attempts to delete a user-confirmed original document/media URI after verified encryption.
     * Always re-verifies that the source no longer exists before returning [OriginalDeleteResult.Deleted].
     * On Android 11+ (API 30+), MediaStore URIs that require user approval return
     * [OriginalDeleteResult.RequiresSystemConfirmation] with the OS `IntentSender`.
     */
    suspend fun deleteOriginalDocumentWithResult(sourceUri: Uri): OriginalDeleteResult = withContext(Dispatchers.IO) {
        try {
            if (sourceUri.scheme.equals("file", ignoreCase = true)) {
                val path = sourceUri.path
                val file = if (path != null) File(path) else null
                if (file == null || !file.exists()) return@withContext OriginalDeleteResult.Deleted
                val deleted = file.delete()
                return@withContext if (deleted && !file.exists()) {
                    OriginalDeleteResult.Deleted
                } else {
                    OriginalDeleteResult.UnsupportedOrDenied("Could not delete the original file from storage.")
                }
            }

            if (isMediaStoreUri(sourceUri) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // First try direct delete (succeeds if app owns the item)
                val direct = runCatching { context.contentResolver.delete(sourceUri, null, null) }.getOrDefault(0)
                if (direct > 0 && !doesOriginalUriStillExist(sourceUri)) {
                    return@withContext OriginalDeleteResult.Deleted
                }
                val pi = MediaStore.createDeleteRequest(context.contentResolver, listOf(sourceUri))
                return@withContext OriginalDeleteResult.RequiresSystemConfirmation(pi.intentSender)
            }

            val deleted = runCatching {
                if (DocumentsContract.isDocumentUri(context, sourceUri)) {
                    DocumentsContract.deleteDocument(context.contentResolver, sourceUri)
                } else {
                    DocumentFile.fromSingleUri(context, sourceUri)?.delete()
                        ?: (context.contentResolver.delete(sourceUri, null, null) > 0)
                }
            }.getOrElse { err ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && err is RecoverableSecurityException) {
                    return@withContext OriginalDeleteResult.RequiresSystemConfirmation(
                        err.userAction.actionIntent.intentSender
                    )
                }
                false
            }

            if (deleted && !doesOriginalUriStillExist(sourceUri)) {
                OriginalDeleteResult.Deleted
            } else {
                OriginalDeleteResult.UnsupportedOrDenied(
                    "Storage provider denied or does not support deleting this original file."
                )
            }
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && e is RecoverableSecurityException) {
                OriginalDeleteResult.RequiresSystemConfirmation(e.userAction.actionIntent.intentSender)
            } else {
                OriginalDeleteResult.UnsupportedOrDenied("Permission denied to delete original file.")
            }
        } catch (_: Exception) {
            OriginalDeleteResult.UnsupportedOrDenied("Storage provider does not support deleting this original file.")
        }
    }

    /**
     * Batch-safe MediaStore delete request helper for API 30+.
     */
    fun buildMediaStoreDeleteIntentSender(uris: List<Uri>): IntentSender? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val mediaUris = uris.filter { isMediaStoreUri(it) }
        if (mediaUris.isEmpty()) return null
        return runCatching {
            MediaStore.createDeleteRequest(context.contentResolver, mediaUris).intentSender
        }.getOrNull()
    }

    fun isMediaStoreUri(uri: Uri): Boolean {
        return uri.scheme.equals("content", ignoreCase = true) &&
            uri.authority?.equals(MediaStore.AUTHORITY, ignoreCase = true) == true
    }

    /**
     * Backward-compatible boolean helper used by existing callers/tests.
     */
    suspend fun deleteOriginalDocument(sourceUri: Uri): Boolean {
        return deleteOriginalDocumentWithResult(sourceUri) is OriginalDeleteResult.Deleted
    }

    /**
     * Re-verifies an already-encrypted vault file's full-EOF GCM authentication tag & decryptability.
     */
    suspend fun verifyDecryptionIntegrity(item: VaultItemEntity): Boolean = withContext(Dispatchers.IO) {
        val encFile = safeVaultChild(vaultDir, item.encryptedFileName) ?: return@withContext false
        if (!encFile.exists() || !encFile.isFile) return@withContext false
        runCatching {
            var count = 0L
            decryptVaultFileToStream(encFile, item.ivBase64) { _, len -> count += len }
            count == item.sizeBytes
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
            tmpImportDir.listFiles()?.forEach {
                if (it.name != ".nomedia") it.delete()
            }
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

    private suspend fun verifyEncryptedEnvelope(
        file: File,
        masterKey: SecretKey,
        expectedPlainBytes: Long,
        onVerifyPct: (Int) -> Unit,
    ): Long {
        val totalLen = file.length()
        var decryptedCount = 0L
        var lastPct = 0
        FileInputStream(file).use { fis ->
            val dis = DataInputStream(BufferedInputStream(fis, STREAM_BUFFER_SIZE))
            val magic = ByteArray(V2_MAGIC.size)
            dis.readFully(magic)
            if (!Arrays.equals(magic, V2_MAGIC)) {
                throw IOException("Invalid vault envelope header.")
            }
            val wrappedIvLen = dis.readUnsignedByte()
            val wrappedIv = ByteArray(wrappedIvLen).also { dis.readFully(it) }
            val wrappedDekLen = dis.readUnsignedShort()
            val wrappedDek = ByteArray(wrappedDekLen).also { dis.readFully(it) }
            val fileIv = ByteArray(GCM_IV_BYTES).also { dis.readFully(it) }

            val dekKey = unwrapDek(wrappedDek, wrappedIv, masterKey)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, dekKey, GCMParameterSpec(GCM_TAG_BITS, fileIv))

            val buf = ByteArray(STREAM_BUFFER_SIZE)
            var bytesReadSoFar = 0L
            try {
                while (true) {
                    coroutineContext.ensureActive()
                    val n = dis.read(buf)
                    if (n == -1) break
                    bytesReadSoFar += n
                    val out = cipher.update(buf, 0, n)
                    if (out != null) decryptedCount += out.size
                    if (expectedPlainBytes > 0L) {
                        val pct = ((bytesReadSoFar * 100L) / totalLen).toInt().coerceIn(0, 100)
                        if (pct > lastPct + 10) {
                            lastPct = pct
                            onVerifyPct(pct)
                        }
                    }
                }
                // Explicit doFinal() throws AEADBadTagException immediately if tampered or truncated
                val tail = cipher.doFinal()
                if (tail != null) decryptedCount += tail.size
            } finally {
                Arrays.fill(buf, 0)
            }
        }
        return decryptedCount
    }

    private suspend fun decryptVaultFileToStream(
        encFile: File,
        ivBase64: String,
        onPlainBytes: (ByteArray, Int) -> Unit,
    ) {
        val masterKey = getOrCreateMasterKey()
        val isV2 = ivBase64.startsWith(V2_IV_PREFIX) || hasV2Magic(encFile)

        FileInputStream(encFile).use { fis ->
            val dis = DataInputStream(BufferedInputStream(fis, STREAM_BUFFER_SIZE))
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)

            if (isV2) {
                val magic = ByteArray(V2_MAGIC.size)
                dis.readFully(magic)
                if (!Arrays.equals(magic, V2_MAGIC)) throw IOException("Corrupt vault envelope header.")
                val wrappedIvLen = dis.readUnsignedByte()
                val wrappedIv = ByteArray(wrappedIvLen).also { dis.readFully(it) }
                val wrappedDekLen = dis.readUnsignedShort()
                val wrappedDek = ByteArray(wrappedDekLen).also { dis.readFully(it) }
                val fileIv = ByteArray(GCM_IV_BYTES).also { dis.readFully(it) }
                val dekKey = unwrapDek(wrappedDek, wrappedIv, masterKey)
                cipher.init(Cipher.DECRYPT_MODE, dekKey, GCMParameterSpec(GCM_TAG_BITS, fileIv))
            } else {
                // Legacy v1 payload encrypted directly with master key
                val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
                cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            }

            val buf = ByteArray(STREAM_BUFFER_SIZE)
            try {
                while (true) {
                    coroutineContext.ensureActive()
                    val n = dis.read(buf)
                    if (n == -1) break
                    val plain = cipher.update(buf, 0, n)
                    if (plain != null && plain.isNotEmpty()) {
                        onPlainBytes(plain, plain.size)
                    }
                }
                val tail = cipher.doFinal()
                if (tail != null && tail.isNotEmpty()) {
                    onPlainBytes(tail, tail.size)
                }
            } finally {
                Arrays.fill(buf, 0)
            }
        }
    }

    private fun unwrapDek(wrappedDek: ByteArray, wrappedIv: ByteArray, masterKey: SecretKey): SecretKeySpec {
        val unwrap = Cipher.getInstance(AES_GCM_TRANSFORM)
        unwrap.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_BITS, wrappedIv))
        val rawDek = unwrap.doFinal(wrappedDek)
        return SecretKeySpec(rawDek, "AES").also {
            Arrays.fill(rawDek, 0)
        }
    }

    private fun hasV2Magic(file: File): Boolean {
        if (file.length() < V2_MAGIC.size) return false
        return runCatching {
            FileInputStream(file).use { fis ->
                val head = ByteArray(V2_MAGIC.size)
                fis.read(head) == V2_MAGIC.size && Arrays.equals(head, V2_MAGIC)
            }
        }.getOrDefault(false)
    }

    private fun moveFileAtomically(src: File, dst: File) {
        if (dst.exists()) dst.delete()
        if (src.renameTo(dst)) return
        // Safe copy + verify + delete fallback if filesystem refuses cross-dir rename
        FileInputStream(src).use { input ->
            FileOutputStream(dst).use { output ->
                input.copyTo(output, STREAM_BUFFER_SIZE)
                output.flush()
                runCatching { output.fd.sync() }
            }
        }
        if (dst.length() != src.length()) {
            dst.delete()
            throw IOException("File move verification failed.")
        }
        src.delete()
    }

    private fun sanitizeDisplayName(raw: String): String {
        val stripped = File(raw).name.trim().replace(Regex("[\\r\\n\\t/\\\\]"), "_")
        return stripped.ifBlank { "vault_item" }.take(120)
    }

    internal fun resolveUniqueDisplayName(desired: String, existingNames: Set<String>): String {
        if (existingNames.isEmpty() || desired !in existingNames) return desired
        val dot = desired.lastIndexOf('.')
        val stem = if (dot > 0) desired.substring(0, dot) else desired
        val ext = if (dot > 0) desired.substring(dot) else ""
        var counter = 2
        while (counter < 10_000) {
            val candidate = "$stem ($counter)$ext"
            if (candidate !in existingNames) return candidate
            counter++
        }
        return "${stem}_${System.currentTimeMillis()}$ext"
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
        private const val LOG_TAG = "KazisVault"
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
        private const val STORAGE_SAFETY_MARGIN_BYTES = 8L * 1024L * 1024L
        private const val MIN_FREE_SPACE_BYTES = 4L * 1024L * 1024L
        private const val THUMB_MAX_PX = 256
        private val V2_MAGIC = byteArrayOf('K'.code.toByte(), 'V'.code.toByte(), 'T'.code.toByte(), '2'.code.toByte())
        private const val V2_IV_PREFIX = "V2:"
    }
}
