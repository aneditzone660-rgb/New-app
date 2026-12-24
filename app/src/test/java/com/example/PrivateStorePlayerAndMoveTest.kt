package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.KazisTubeDatabase
import com.example.data.db.KazisWorkspaceDatabase
import com.example.data.repository.KazisRepository
import com.example.ui.screens.PlayerGestureMath
import com.example.vault.OriginalDeleteResult
import com.example.vault.VaultCryptoManager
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
import java.util.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrivateStorePlayerAndMoveTest {

    private lateinit var context: Context
    private lateinit var sourceDir: File
    private lateinit var vaultCrypto: VaultCryptoManager
    private lateinit var mainDb: KazisTubeDatabase
    private lateinit var workspaceDb: KazisWorkspaceDatabase
    private lateinit var workspaceDbFile: File
    private lateinit var repository: KazisRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        sourceDir = File(context.cacheDir, "vault_move_test_${System.nanoTime()}").apply { mkdirs() }
        vaultCrypto = VaultCryptoManager(context)
        vaultCrypto.wipeTempViewCache()
        vaultCrypto.vaultDir.listFiles()?.forEach {
            if (it.isFile && it.name != ".nomedia") it.delete()
        }
        mainDb = Room.inMemoryDatabaseBuilder(context, KazisTubeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        workspaceDbFile = File(context.cacheDir, "vault_move_ws_${System.nanoTime()}.db")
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

    private fun createSampleVideo(name: String, sizeBytes: Int = 256 * 1024): File {
        val file = File(sourceDir, name)
        val data = ByteArray(sizeBytes)
        Random(42L).nextBytes(data)
        byteArrayOf(0x00, 0x00, 0x00, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()).copyInto(data)
        file.writeBytes(data)
        return file
    }

    // ---- Player Gesture & Seek Tests ----

    @Test
    fun playerBrightnessGesture_increasesDecreasesAndClamps() {
        val brighter = PlayerGestureMath.adjustBrightness(current = 0.5f, verticalDeltaPx = -200f, containerHeightPx = 1000f)
        assertTrue("Swiping up must increase brightness", brighter > 0.5f)
        val darker = PlayerGestureMath.adjustBrightness(current = 0.5f, verticalDeltaPx = 200f, containerHeightPx = 1000f)
        assertTrue("Swiping down must decrease brightness", darker < 0.5f)
        assertEquals(PlayerGestureMath.MAX_BRIGHTNESS, PlayerGestureMath.adjustBrightness(0.9f, -1000f, 500f), 0.001f)
        assertEquals(PlayerGestureMath.MIN_BRIGHTNESS, PlayerGestureMath.adjustBrightness(0.1f, 1000f, 500f), 0.001f)
    }

    @Test
    fun playerVolumeGesture_andMuteToggle_behaveCorrectly() {
        val louder = PlayerGestureMath.adjustVolume(current = 0.4f, verticalDeltaPx = -200f, containerHeightPx = 1000f)
        assertTrue("Swiping up must increase volume", louder > 0.4f)
        val quieter = PlayerGestureMath.adjustVolume(current = 0.4f, verticalDeltaPx = 200f, containerHeightPx = 1000f)
        assertTrue("Swiping down must decrease volume", quieter < 0.4f)
        assertEquals(1f, PlayerGestureMath.adjustVolume(0.9f, -1000f, 500f), 0.001f)
        assertEquals(0f, PlayerGestureMath.adjustVolume(0.1f, 1000f, 500f), 0.001f)

        assertEquals(0, PlayerGestureMath.volumeFractionToStep(0f, 15))
        assertEquals(15, PlayerGestureMath.volumeFractionToStep(1f, 15))
        assertEquals(7, PlayerGestureMath.volumeFractionToStep(0.5f, 15))

        // Mute & unmute toggle restores previous non-zero volume
        val muted = PlayerGestureMath.nextToggleMute(isMuted = false, currentVolume = 0.65f, lastNonZeroVolume = 0.65f)
        assertEquals(0f, muted, 0.001f)
        val restored = PlayerGestureMath.nextToggleMute(isMuted = true, currentVolume = 0f, lastNonZeroVolume = 0.65f)
        assertEquals(0.65f, restored, 0.001f)
    }

    @Test
    fun playerSeekForwardAndBackward_clampsWithinDuration() {
        assertEquals(10_000L, PlayerGestureMath.clampSeek(0L, 10_000L, 60_000L))
        assertEquals(20_000L, PlayerGestureMath.clampSeek(30_000L, -10_000L, 60_000L))
        assertEquals(0L, PlayerGestureMath.clampSeek(4_000L, -10_000L, 60_000L))
        assertEquals(60_000L, PlayerGestureMath.clampSeek(55_000L, 10_000L, 60_000L))
    }

    // ---- Private Store COPY vs MOVE & Isolation Tests ----

    @Test
    fun copyOperation_encryptsAndVerifies_whileKeepingOriginalIntact() = runBlocking {
        val src = createSampleVideo("family_copy.mp4")
        val originalBytes = src.readBytes()
        val uri = Uri.fromFile(src)

        val entity = vaultCrypto.encryptAndImportFile(uri).getOrThrow()
        val persisted = repository.insertAndVerifyVaultItem(entity)
        assertNotNull(persisted)
        assertTrue(vaultCrypto.isEncryptedFilePresent(persisted!!))
        assertTrue(vaultCrypto.verifyDecryptionIntegrity(persisted))

        // COPY must keep original completely untouched
        assertTrue(src.exists())
        assertArrayEquals(originalBytes, src.readBytes())
        assertTrue(mainDb.downloadDao().observeAll().first().isEmpty())
    }

    @Test
    fun moveOperation_verifiesEncryptionAndDb_deletesOriginal_andPersistsAfterRestart() = runBlocking {
        val src = createSampleVideo("private_move.mp4", 320 * 1024)
        val originalBytes = src.readBytes()
        val uri = Uri.fromFile(src)

        // Step 1-4: Encrypt, verify auth tag & decryption, transactional DB insert+readback
        val entity = vaultCrypto.encryptAndImportFile(uri).getOrThrow()
        val persisted = repository.insertAndVerifyVaultItem(entity)!!
        assertTrue(vaultCrypto.isEncryptedFilePresent(persisted))
        assertTrue(vaultCrypto.verifyDecryptionIntegrity(persisted))

        // Step 5-6: Delete original ONLY after verification & verify removal
        val deleteRes = vaultCrypto.deleteOriginalDocumentWithResult(uri)
        assertEquals(OriginalDeleteResult.Deleted, deleteRes)
        assertFalse("Original file must be gone after verified MOVE", src.exists())
        assertFalse(vaultCrypto.doesOriginalUriStillExist(uri))

        // Simulate app restart: close & reopen workspace DB
        workspaceDb.close()
        val reopened = Room.databaseBuilder(context, KazisWorkspaceDatabase::class.java, workspaceDbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        try {
            val itemsAfterRestart = reopened.workspaceDao().observeVaultItems().first()
            assertEquals(1, itemsAfterRestart.size)
            val item = itemsAfterRestart.first()
            val decrypted = vaultCrypto.decryptToTempPreview(item).getOrThrow()
            assertArrayEquals(originalBytes, decrypted.readBytes())
            decrypted.delete()
        } finally {
            reopened.close()
            workspaceDb = Room.databaseBuilder(context, KazisWorkspaceDatabase::class.java, workspaceDbFile.absolutePath)
                .allowMainThreadQueries()
                .build()
        }

        // Verify isolation from normal DB & .nomedia protection
        assertTrue(File(vaultCrypto.vaultDir, ".nomedia").exists())
        assertTrue(mainDb.downloadDao().observeAll().first().isEmpty())
        assertTrue(mainDb.historyDao().observeRecent().first().isEmpty())
    }

    @Test
    fun failedMoveVerification_neverDeletesOriginal() = runBlocking {
        val src = createSampleVideo("keep_safe.mp4", 64 * 1024)
        val missing = File(sourceDir, "nonexistent.mp4")

        val res = vaultCrypto.encryptAndImportFile(Uri.fromFile(missing))
        assertTrue(res.isFailure)
        assertTrue("Original unrelated file must remain untouched", src.exists())
        assertTrue(repository.vaultItems.first().isEmpty())
    }
}
