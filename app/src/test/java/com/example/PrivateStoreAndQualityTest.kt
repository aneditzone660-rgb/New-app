package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.KazisWorkspaceDatabase
import com.example.data.db.VaultCategory
import com.example.data.db.VaultItemEntity
import com.example.media.ManifestParsers
import com.example.media.MediaExtractorEngine
import com.example.model.DetectedMedia
import com.example.model.DetectionSource
import com.example.model.MediaFormatOption
import com.example.model.MediaKind
import com.example.vault.VaultCryptoManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

@RunWith(RobolectricTestRunner::class)
class PrivateStoreAndQualityTest {

    @Test
    fun vaultCategories_classifyAllSupportedMediaAndDocuments() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = VaultCryptoManager(context)

        assertEquals(VaultCategory.PHOTO, vault.categorizeMime("image/jpeg", "jpg"))
        assertEquals(VaultCategory.PHOTO, vault.categorizeMime("image/png", "png"))
        assertEquals(VaultCategory.PHOTO, vault.categorizeMime("application/octet-stream", "heic"))
        assertEquals(VaultCategory.VIDEO, vault.categorizeMime("video/mp4", "mp4"))
        assertEquals(VaultCategory.VIDEO, vault.categorizeMime("application/octet-stream", "mkv"))
        assertEquals(VaultCategory.AUDIO, vault.categorizeMime("audio/mpeg", "mp3"))
        assertEquals(VaultCategory.AUDIO, vault.categorizeMime("application/octet-stream", "flac"))
        assertEquals(VaultCategory.DOCUMENT, vault.categorizeMime("application/pdf", "pdf"))
        assertEquals(VaultCategory.DOCUMENT, vault.categorizeMime("text/plain", "txt"))
        assertEquals(VaultCategory.DOCUMENT, vault.categorizeMime("application/octet-stream", "docx"))
        assertEquals(VaultCategory.DOCUMENT, vault.categorizeMime("application/zip", "zip"))
        assertEquals(VaultCategory.OTHER, vault.categorizeMime("application/octet-stream", "custombin"))
    }

    @Test
    fun vaultDirectories_liveInAppPrivateStorageWithNomediaMarkers() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = VaultCryptoManager(context)

        assertTrue(vault.vaultDir.absolutePath.startsWith(context.filesDir.absolutePath))
        assertTrue(File(vault.vaultDir, ".nomedia").exists())
        assertTrue(File(vault.vaultDir, ".thumbs/.nomedia").exists())
    }

    @Test
    fun vaultDatabase_persistsMultipleMediaTypesAcrossReopen() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbFile = context.getDatabasePath("test_vault_persist.db")
        if (dbFile.exists()) dbFile.delete()

        val db1 = Room.databaseBuilder(context, KazisWorkspaceDatabase::class.java, "test_vault_persist.db")
            .allowMainThreadQueries()
            .build()
        val dao1 = db1.workspaceDao()

        val samples = listOf(
            VaultItemEntity(displayName = "photo_1.jpg", encryptedFileName = "a.kvlt", mimeType = "image/jpeg", category = VaultCategory.PHOTO.name, sizeBytes = 1024, originalExtension = "jpg", ivBase64 = "iv1"),
            VaultItemEntity(displayName = "photo_2.png", encryptedFileName = "b.kvlt", mimeType = "image/png", category = VaultCategory.PHOTO.name, sizeBytes = 2048, originalExtension = "png", ivBase64 = "iv2"),
            VaultItemEntity(displayName = "clip.mp4", encryptedFileName = "c.kvlt", mimeType = "video/mp4", category = VaultCategory.VIDEO.name, sizeBytes = 50_000, originalExtension = "mp4", ivBase64 = "iv3"),
            VaultItemEntity(displayName = "song.mp3", encryptedFileName = "d.kvlt", mimeType = "audio/mpeg", category = VaultCategory.AUDIO.name, sizeBytes = 12_000, originalExtension = "mp3", ivBase64 = "iv4"),
            VaultItemEntity(displayName = "report.pdf", encryptedFileName = "e.kvlt", mimeType = "application/pdf", category = VaultCategory.DOCUMENT.name, sizeBytes = 8_000, originalExtension = "pdf", ivBase64 = "iv5"),
        )
        samples.forEach { assertTrue(dao1.insertVaultItem(it) > 0L) }
        assertEquals(5, dao1.observeVaultItems().first().size)
        db1.close()

        // Reopen database (simulates app restart)
        val db2 = Room.databaseBuilder(context, KazisWorkspaceDatabase::class.java, "test_vault_persist.db")
            .allowMainThreadQueries()
            .build()
        val persisted = db2.workspaceDao().observeVaultItems().first()
        assertEquals(5, persisted.size)
        assertEquals(2, persisted.count { it.categoryEnum == VaultCategory.PHOTO })
        assertEquals(1, persisted.count { it.categoryEnum == VaultCategory.VIDEO })
        assertEquals(1, persisted.count { it.categoryEnum == VaultCategory.AUDIO })
        assertEquals(1, persisted.count { it.categoryEnum == VaultCategory.DOCUMENT })
        db2.close()
        dbFile.delete()
    }

    @Test
    fun aesGcmFullEofVerification_acceptsValidAndDetectsTampering() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempDir = File(context.cacheDir, "gcm_test").apply { mkdirs() }
        val encFile = File(tempDir, "payload.kvlt")
        val payload = ByteArray(128 * 1024) { (it % 251).toByte() }

        val keyGen = KeyGenerator.getInstance("AES").apply { init(256) }
        val key = keyGen.generateKey()

        val encCipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val iv = encCipher.iv
        CipherOutputStream(FileOutputStream(encFile), encCipher).use { it.write(payload) }

        // Valid full EOF read succeeds and matches original payload
        val decCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        }
        val readBack = CipherInputStream(FileInputStream(encFile), decCipher).use { it.readBytes() }
        assertTrue(payload.contentEquals(readBack))

        // Flip one byte near the end and confirm EOF GCM verification rejects tampering
        val tampered = encFile.readBytes()
        tampered[tampered.size - 5] = (tampered[tampered.size - 5].toInt() xor 0xFF).toByte()
        encFile.writeBytes(tampered)

        val badCipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        }
        var failedWithAuthError = false
        try {
            CipherInputStream(FileInputStream(encFile), badCipher).use { cis ->
                val buf = ByteArray(4096)
                while (cis.read(buf) != -1) { /* drain to EOF */ }
            }
        } catch (e: Exception) {
            failedWithAuthError = e is AEADBadTagException || e.cause is AEADBadTagException || e is java.io.IOException
        }
        assertTrue("Full EOF read must detect tampered AES-GCM ciphertext", failedWithAuthError)
        tempDir.deleteRecursively()
    }

    @Test
    fun hlsMasterParser_surfacesAllRealQualitiesAudioGroupAndEstimatedSize() {
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",LANGUAGE="en",NAME="English",DEFAULT=YES,URI="audio/en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=300000,RESOLUTION=256x144,AUDIO="aud"
            144p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=426x240,AUDIO="aud"
            240p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=900000,RESOLUTION=640x360,AUDIO="aud"
            360p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1500000,RESOLUTION=854x480,AUDIO="aud"
            480p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720,AUDIO="aud"
            720p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5500000,RESOLUTION=1920x1080,AUDIO="aud"
            1080p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=14000000,RESOLUTION=3840x2160,AUDIO="aud"
            4k/index.m3u8
        """.trimIndent()

        val parsed = ManifestParsers.parseHlsPlaylist(
            manifestText = master,
            playlistUrl = "https://cdn.example.com/movie/master.m3u8",
            durationSeconds = 60.0,
        )
        assertTrue(parsed.isMaster)
        assertFalse(parsed.isEncrypted)

        val videoLabels = parsed.formats.filter { !it.isAudioOnly }.map { it.resolutionLabel }
        assertEquals(listOf("4K", "1080p", "720p", "480p", "360p", "240p", "144p"), videoLabels)

        val hd = parsed.formats.first { it.resolutionLabel == "1080p" }
        assertEquals("https://cdn.example.com/movie/audio/en.m3u8", hd.audioStreamUrl)
        assertTrue(hd.requiresMuxing)
        assertTrue(hd.isEstimatedSize)
        assertTrue(hd.fileSizeBytes > 0L)
        assertTrue(parsed.formats.any { it.isAudioOnly && it.resolutionLabel.contains("en") })
    }

    @Test
    fun hlsMasterParser_handlesPortrait1080x1920As1080p() {
        val portrait = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=4000000,RESOLUTION=1080x1920
            vertical/hd.m3u8
        """.trimIndent()
        val parsed = ManifestParsers.parseHlsPlaylist(portrait, "https://cdn.example.com/reel/master.m3u8")
        assertEquals("1080p", parsed.formats.first().resolutionLabel)
    }

    @Test
    fun dashParser_scopesBaseUrlsAndPairsDirectMp4AudioVideo() {
        val mpd = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011">
              <BaseURL>https://cdn.example.com/vod/</BaseURL>
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <Representation id="v1" width="1280" height="720" bandwidth="2500000">
                    <BaseURL>video_720p.mp4</BaseURL>
                  </Representation>
                  <Representation id="v2" width="1920" height="1080" bandwidth="5000000">
                    <BaseURL>video_1080p.mp4</BaseURL>
                  </Representation>
                </AdaptationSet>
                <AdaptationSet mimeType="audio/mp4">
                  <Representation id="a1" bandwidth="128000">
                    <BaseURL>audio_en.m4a</BaseURL>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val parsed = ManifestParsers.parseDashManifest(mpd, "https://cdn.example.com/vod/manifest.mpd")
        assertFalse(parsed.isDrmProtected)
        val hd = parsed.formats.first { it.resolutionLabel == "1080p" }
        assertEquals("https://cdn.example.com/vod/video_1080p.mp4", hd.url)
        assertEquals("https://cdn.example.com/vod/audio_en.m4a", hd.audioStreamUrl)
        assertFalse(hd.isDash)
        assertTrue(hd.requiresMuxing)
        val sd = parsed.formats.first { it.resolutionLabel == "720p" }
        assertEquals("https://cdn.example.com/vod/video_720p.mp4", sd.url)
    }

    @Test
    fun explicitResolutionDetection_andDirectQualityGrouping_neverFakeQualities() {
        assertEquals("360p", ManifestParsers.detectExplicitResolutionFromText("https://cdn.example.com/clip_360p.mp4"))
        assertEquals("480p", ManifestParsers.detectExplicitResolutionFromText("https://cdn.example.com/480p/clip.mp4"))
        assertEquals("720p", ManifestParsers.detectExplicitResolutionFromText("https://cdn.example.com/clip-720p.mp4?t=1"))
        assertEquals("1080p", ManifestParsers.detectExplicitResolutionFromText("1080p HD"))
        assertEquals("4K", ManifestParsers.detectExplicitResolutionFromText("https://cdn.example.com/movie_2160p.mp4"))
        assertNull(ManifestParsers.detectExplicitResolutionFromText("https://cdn.example.com/movie.mp4"))

        val engine = MediaExtractorEngine()
        val page = "https://example.com/watch"
        val items = listOf("360p", "1080p", "480p", "720p").map { q ->
            val u = "https://cdn.example.com/videos/sample_${q}.mp4"
            DetectedMedia(
                id = u,
                title = "Sample Video",
                sourcePageUrl = page,
                primaryUrl = u,
                kind = MediaKind.VIDEO,
                source = DetectionSource.MANUAL_SCAN,
                formats = listOf(
                    MediaFormatOption(
                        id = "fmt_$q",
                        url = u,
                        container = "MP4",
                        resolutionLabel = q,
                        mimeType = "video/mp4",
                    )
                ),
            )
        }
        val grouped = engine.groupQualityVariants(items)
        assertEquals(1, grouped.size)
        assertNotNull(grouped.first().formats)
        assertEquals(
            listOf("1080p", "720p", "480p", "360p"),
            grouped.first().formats.map { it.resolutionLabel },
        )
    }
}
