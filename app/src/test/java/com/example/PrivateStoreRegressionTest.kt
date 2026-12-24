package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.KazisTubeDatabase
import com.example.data.db.KazisWorkspaceDatabase
import com.example.data.db.VaultCategory
import com.example.data.repository.KazisRepository
import com.example.vault.VaultCryptoManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest
import java.util.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrivateStoreRegressionTest {

    private lateinit var context: Context
    private lateinit var sourceDir: File
    private lateinit var vaultCrypto: VaultCryptoManager
    private lateinit var mainDb: KazisTubeDatabase
    private lateinit var workspaceDb: KazisWorkspaceDatabase
    private lateinit var repository: KazisRepository
    private lateinit var workspaceDbFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        sourceDir = File(context.cacheDir, "vault_regression_src_${System.nanoTime()}").apply { mkdirs() }
        vaultCrypto = VaultCryptoManager(context)
        vaultCrypto.wipeTempViewCache()
        vaultCrypto.vaultDir.listFiles()?.forEach {
            if (it.isFile && it.name != ".nomedia") it.delete()
        }

        mainDb = Room.inMemoryDatabaseBuilder(context, KazisTubeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        workspaceDbFile = File(context.cacheDir, "vault_regression_ws_${System.nanoTime()}.db")
        workspaceDb = Room.databaseBuilder(context, KazisWorkspaceDatabase::class.java, workspaceDbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        repository = KazisRepository(mainDb, workspaceDb)
    }

    @After
    fun tearDown() {
        runCatching { mainDb.close() }
        runCatching { workspaceDb.close() }
        runCatching { workspaceDbFile.delete() }
        runCatching { File("${workspaceDbFile.absolutePath}-wal").delete() }
        runCatching { File("${workspaceDbFile.absolutePath}-shm").delete() }
        runCatching { sourceDir.deleteRecursively() }
        vaultCrypto.wipeTempViewCache()
        vaultCrypto.vaultDir.listFiles()?.forEach {
            if (it.isFile && it.name != ".nomedia") it.delete()
        }
    }

    private fun createSampleFile(name: String, sizeBytes: Int, seed: Long): File {
        val file = File(sourceDir, name)
        val rng = Random(seed)
        val data = ByteArray(sizeBytes)
        rng.nextBytes(data)
        // Put recognizable header bytes for format realism
        when {
            name.endsWith(".jpg") && data.size >= 4 -> {
                data[0] = 0xFF.toByte(); data[1] = 0xD8.toByte(); data[2] = 0xFF.toByte(); data[3] = 0xE0.toByte()
            }
            name.endsWith(".png") && data.size >= 8 -> {
                val pngSig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
                pngSig.copyInto(data)
            }
            name.endsWith(".mp4") && data.size >= 8 -> {
                byteArrayOf(0x00, 0x00, 0x00, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()).copyInto(data)
            }
            name.endsWith(".mp3") && data.size >= 3 -> {
                byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte()).copyInto(data)
            }
            name.endsWith(".pdf") && data.size >= 5 -> {
                "%PDF-".toByteArray(Charsets.US_ASCII).copyInto(data)
            }
        }
        file.writeBytes(data)
        return file
    }

    private fun sha256(file: File): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest()
    }

    private suspend fun importVerifyRoundTrip(
        fileName: String,
        sizeBytes: Int,
        expectedCategory: VaultCategory,
        seed: Long,
    ) {
        val src = createSampleFile(fileName, sizeBytes, seed)
        val originalHash = sha256(src)
        val progressEvents = mutableListOf<Int>()

        val importResult = vaultCrypto.encryptAndImportFile(
            sourceUri = Uri.fromFile(src),
            onProgress = { pct, _ -> progressEvents.add(pct) },
        )
        assertTrue("Expected import success for $fileName, got ${importResult.exceptionOrNull()}", importResult.isSuccess)
        val entity = importResult.getOrThrow()

        // Must never emit 100% inside VaultCryptoManager (100% reserved for post-DB verification)
        assertTrue("Progress must stay <= 95 before DB commit for $fileName, was $progressEvents", progressEvents.all { it <= 95 })
        assertTrue("Progress must be monotonically non-decreasing for $fileName", progressEvents.zipWithNext().all { (a, b) -> a <= b })
        assertEquals(expectedCategory, entity.categoryEnum)
        assertEquals(src.length(), entity.sizeBytes)
        assertTrue("Expected KVT2 iv prefix", entity.ivBase64.startsWith("V2:"))

        // Transactional insert + readback
        val persisted = repository.insertAndVerifyVaultItem(entity)
        assertNotNull("Transactional DB readback failed for $fileName", persisted)
        assertTrue("Encrypted file missing for $fileName", vaultCrypto.isEncryptedFilePresent(persisted!!))

        // Encrypted file on disk must not match plaintext header bytes
        val encryptedFile = File(vaultCrypto.vaultDir, persisted.encryptedFileName)
        val magic = ByteArray(4)
        encryptedFile.inputStream().use { it.read(magic) }
        assertEquals("KVT2", String(magic, Charsets.US_ASCII))

        // Decrypt and compare byte-for-byte SHA-256
        val previewRes = vaultCrypto.decryptToTempPreview(persisted)
        assertTrue("Preview decrypt failed for $fileName: ${previewRes.exceptionOrNull()}", previewRes.isSuccess)
        val previewFile = previewRes.getOrThrow()
        assertEquals(src.length(), previewFile.length())
        assertArrayEquals("Decrypted bytes mismatch for $fileName", originalHash, sha256(previewFile))

        // Clean preview temp cache
        previewFile.delete()
        vaultCrypto.wipeTempViewCache()
    }

    @Test
    fun roundTrip_jpg_png_mp4_mp3_pdf_and_largeVideo() = runBlocking {
        importVerifyRoundTrip("sample.jpg", 128 * 1024, VaultCategory.PHOTO, 101L)
        importVerifyRoundTrip("sample.png", 96 * 1024, VaultCategory.PHOTO, 102L)
        importVerifyRoundTrip("clip.mp4", 512 * 1024, VaultCategory.VIDEO, 103L)
        importVerifyRoundTrip("track.mp3", 256 * 1024, VaultCategory.AUDIO, 104L)
        importVerifyRoundTrip("doc.pdf", 180 * 1024, VaultCategory.DOCUMENT, 105L)
        // Large multi-chunk video payload (4 MB = 64 x 64 KB streaming chunks)
        importVerifyRoundTrip("large_video.mp4", 4 * 1024 * 1024, VaultCategory.VIDEO, 106L)

        val stored = repository.vaultItems.first()
        assertEquals(6, stored.size)
        // Normal DBs must remain completely untouched
        assertTrue(mainDb.downloadDao().observeAll().first().isEmpty())
        assertTrue(mainDb.historyDao().observeRecent().first().isEmpty())
        assertTrue(mainDb.bookmarkDao().observeAll().first().isEmpty())
    }

    @Test
    fun batchImport_multipleFilesTogether_and_persistenceAcrossDbRestart() = runBlocking {
        val batch = listOf(
            createSampleFile("a.jpg", 40_000, 1L),
            createSampleFile("b.png", 50_000, 2L),
            createSampleFile("c.mp4", 120_000, 3L),
            createSampleFile("d.mp3", 60_000, 4L),
            createSampleFile("e.pdf", 80_000, 5L),
        )
        val hashes = batch.associate { it.name to sha256(it) }
        val existingNames = mutableSetOf<String>()
        for (file in batch) {
            val res = vaultCrypto.encryptAndImportFile(Uri.fromFile(file), existingNames)
            assertTrue(res.isSuccess)
            val entity = res.getOrThrow()
            existingNames.add(entity.displayName)
            assertNotNull(repository.insertAndVerifyVaultItem(entity))
        }

        // Simulate app restart by closing and reopening workspace database file
        workspaceDb.close()
        val reopenedDb = Room.databaseBuilder(context, KazisWorkspaceDatabase::class.java, workspaceDbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        try {
            val reopenedRepo = KazisRepository(mainDb, reopenedDb)
            val itemsAfterRestart = reopenedRepo.vaultItems.first()
            assertEquals(5, itemsAfterRestart.size)
            for (item in itemsAfterRestart) {
                assertTrue(vaultCrypto.isEncryptedFilePresent(item))
                val decrypted = vaultCrypto.decryptToTempPreview(item).getOrThrow()
                assertArrayEquals(hashes[item.displayName], sha256(decrypted))
                decrypted.delete()
            }
        } finally {
            reopenedDb.close()
            // Reassign so @After closes cleanly
            workspaceDb = Room.databaseBuilder(context, KazisWorkspaceDatabase::class.java, workspaceDbFile.absolutePath)
                .allowMainThreadQueries()
                .build()
        }
    }

    @Test
    fun isolationMarkers_nomediaPresentInVaultTmpAndThumbs() {
        assertTrue(File(vaultCrypto.vaultDir, ".nomedia").exists())
        assertTrue(File(vaultCrypto.vaultDir, ".tmp/.nomedia").exists())
        assertTrue(File(vaultCrypto.vaultDir, ".thumbs/.nomedia").exists())
    }

    @Test
    fun deletingPrivateCopy_preservesOriginalSourceFile() = runBlocking {
        val original = createSampleFile("keep_me.jpg", 64_000, 77L)
        val originalBytes = original.readBytes()
        val imported = vaultCrypto.encryptAndImportFile(Uri.fromFile(original)).getOrThrow()
        val persisted = repository.insertAndVerifyVaultItem(imported)!!

        vaultCrypto.deleteEncryptedFile(persisted)
        repository.deleteVaultItem(persisted.id)

        assertFalse(vaultCrypto.isEncryptedFilePresent(persisted))
        assertTrue(repository.vaultItems.first().isEmpty())
        assertTrue("Original file must still exist", original.exists())
        assertArrayEquals("Original file contents must be untouched", originalBytes, original.readBytes())
    }

    @Test
    fun duplicateFilenames_areSafelyDeduplicated() = runBlocking {
        val src = createSampleFile("photo.jpg", 32_000, 88L)
        val names = mutableSetOf<String>()
        val first = vaultCrypto.encryptAndImportFile(Uri.fromFile(src), names).getOrThrow()
        names.add(first.displayName)
        val second = vaultCrypto.encryptAndImportFile(Uri.fromFile(src), names).getOrThrow()
        names.add(second.displayName)
        val third = vaultCrypto.encryptAndImportFile(Uri.fromFile(src), names).getOrThrow()

        assertEquals("photo.jpg", first.displayName)
        assertEquals("photo (2).jpg", second.displayName)
        assertEquals("photo (3).jpg", third.displayName)
    }

    @Test
    fun tamperedCiphertext_failsGcmIntegrityAndLeavesNoTempPreview() = runBlocking {
        val src = createSampleFile("secret.pdf", 96_000, 99L)
        val imported = vaultCrypto.encryptAndImportFile(Uri.fromFile(src)).getOrThrow()
        val persisted = repository.insertAndVerifyVaultItem(imported)!!

        val encFile = File(vaultCrypto.vaultDir, persisted.encryptedFileName)
        val bytes = encFile.readBytes()
        // Flip a byte inside the encrypted payload near the middle
        val tamperIndex = bytes.size / 2
        bytes[tamperIndex] = (bytes[tamperIndex].toInt() xor 0xFF).toByte()
        encFile.writeBytes(bytes)

        val previewDir = File(context.cacheDir, "vault_view_tmp")
        previewDir.listFiles()?.forEach { it.delete() }

        val res = vaultCrypto.decryptToTempPreview(persisted)
        assertTrue("Tampered file MUST fail decryption", res.isFailure)
        val remainingTempFiles = previewDir.listFiles()?.filter { it.isFile }.orEmpty()
        assertTrue("No decrypted temp file may remain after tamper failure", remainingTempFiles.isEmpty())
    }

    @Test
    fun corruptEnvelopeHeader_failsDecryptionCleanly() = runBlocking {
        val src = createSampleFile("bad_header.mp4", 48_000, 123L)
        val imported = vaultCrypto.encryptAndImportFile(Uri.fromFile(src)).getOrThrow()
        val persisted = repository.insertAndVerifyVaultItem(imported)!!

        val encFile = File(vaultCrypto.vaultDir, persisted.encryptedFileName)
        val bytes = encFile.readBytes()
        bytes[0] = 'X'.code.toByte()
        encFile.writeBytes(bytes)

        val res = vaultCrypto.decryptToTempPreview(persisted)
        assertTrue("Corrupt KVT2 magic MUST fail decryption", res.isFailure)
    }

    @Test
    fun missingSourceUri_failsCleanlyWithNoOrphanFilesOrDbEntries() = runBlocking {
        val missing = File(sourceDir, "does_not_exist.jpg")
        val res = vaultCrypto.encryptAndImportFile(Uri.fromFile(missing))
        assertTrue(res.isFailure)

        val tmpFiles = File(vaultCrypto.vaultDir, ".tmp").listFiles()?.filter { it.name != ".nomedia" }.orEmpty()
        val vaultFiles = vaultCrypto.vaultDir.listFiles()?.filter { it.isFile && it.name != ".nomedia" }.orEmpty()
        assertTrue("No .part files should remain", tmpFiles.isEmpty())
        assertTrue("No orphan .kvlt files should remain", vaultFiles.isEmpty())
        assertTrue(repository.vaultItems.first().isEmpty())
    }

    @Test
    fun cancelledImport_leavesNoPartialFiles() = runBlocking {
        val large = createSampleFile("cancel_me.mp4", 2 * 1024 * 1024, 555L)
        val deferred = async(start = CoroutineStart.UNDISPATCHED) {
            vaultCrypto.encryptAndImportFile(Uri.fromFile(large))
        }
        deferred.cancel(CancellationException("user cancelled"))
        val res = runCatching { deferred.await() }
        assertTrue(res.isFailure || res.getOrNull()?.isFailure == true)

        vaultCrypto.wipeTempViewCache()
        val tmpFiles = File(vaultCrypto.vaultDir, ".tmp").listFiles()?.filter { it.name != ".nomedia" }.orEmpty()
        assertTrue("No .part files should remain after cancellation", tmpFiles.isEmpty())
        assertTrue(repository.vaultItems.first().isEmpty())
    }

    @Test
    fun wipeTempViewCache_preservesRealEncryptedFilesAndNomedia() = runBlocking {
        val src = createSampleFile("stay_safe.png", 32_000, 321L)
        val imported = vaultCrypto.encryptAndImportFile(Uri.fromFile(src)).getOrThrow()
        val persisted = repository.insertAndVerifyVaultItem(imported)!!

        val stalePart = File(vaultCrypto.vaultDir, ".tmp/stale.kvlt.part").apply { writeText("partial") }
        val stalePreview = File(context.cacheDir, "vault_view_tmp/preview_old.png").apply {
            parentFile?.mkdirs()
            writeText("temp")
        }

        vaultCrypto.wipeTempViewCache()

        assertFalse(stalePart.exists())
        assertFalse(stalePreview.exists())
        assertTrue(File(vaultCrypto.vaultDir, ".nomedia").exists())
        assertTrue(File(vaultCrypto.vaultDir, ".tmp/.nomedia").exists())
        assertTrue(vaultCrypto.isEncryptedFilePresent(persisted))
    }
}
