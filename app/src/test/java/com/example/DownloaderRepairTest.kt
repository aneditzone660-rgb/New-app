package com.example

import com.example.media.ManifestParsers
import com.example.media.MediaExtractorEngine
import com.example.media.MediaIntegrityValidator
import com.example.media.WebViewCookieJar
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DownloaderRepairTest {

    @Test
    fun resolveUrl_handlesRelativeRedirectedAndProtocolRelativePaths() {
        val finalPlaylistUrl = "https://cdn-eu-3.example.net/v4/token123/720p/media.m3u8?exp=999"
        assertEquals(
            "https://cdn-eu-3.example.net/v4/token123/720p/seg_01.ts",
            ManifestParsers.resolveUrl(finalPlaylistUrl, "seg_01.ts"),
        )
        assertEquals(
            "https://cdn-eu-3.example.net/v4/shared/init.mp4",
            ManifestParsers.resolveUrl(finalPlaylistUrl, "../../shared/init.mp4"),
        )
        assertEquals(
            "https://alt-cdn.example.net/chunks/seg_02.ts",
            ManifestParsers.resolveUrl(finalPlaylistUrl, "//alt-cdn.example.net/chunks/seg_02.ts"),
        )
        assertEquals(
            "https://other.example.org/clip.m4s",
            ManifestParsers.resolveUrl(finalPlaylistUrl, "https://other.example.org/clip.m4s"),
        )
    }

    @Test
    fun hlsParsers_stripLeadingUtf8Bom() {
        val bomMaster = "\uFEFF#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=1280x720\n720/list.m3u8\n"
        val master = ManifestParsers.parseHlsPlaylist(bomMaster, "https://cdn.example.com/master.m3u8")
        assertTrue(master.isMaster)
        assertEquals(1, master.formats.size)
        assertEquals("https://cdn.example.com/720/list.m3u8", master.formats.first().url)

        val bomMedia = "\uFEFF#EXTM3U\n#EXTINF:4.0,\nseg0.ts\n#EXT-X-ENDLIST\n"
        val media = ManifestParsers.parseHlsMediaPlaylist(bomMedia, "https://cdn.example.com/720/list.m3u8")
        assertEquals(1, media.segments.size)
        assertFalse(media.isLive)
    }

    @Test
    fun hlsMediaPlaylist_handlesPerSegmentExtXMapAndSingleQuotedAttributes() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-MAP:URI = 'init_a.mp4', BYTERANGE = '500@0'
            #EXTINF:6.0,
            seg_a1.m4s
            #EXT-X-DISCONTINUITY
            #EXT-X-MAP:URI="init_b.mp4",BYTERANGE="600@100"
            #EXTINF:6.0,
            seg_b1.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val parsed = ManifestParsers.parseHlsMediaPlaylist(playlist, "https://cdn.example.com/vod/index.m3u8")
        assertEquals("https://cdn.example.com/vod/init_a.mp4", parsed.initSegmentUrl)
        assertEquals("bytes=0-499", parsed.initSegmentRangeHeader)
        assertEquals(2, parsed.segments.size)
        assertEquals("https://cdn.example.com/vod/init_a.mp4", parsed.segments[0].initSegmentUrl)
        assertEquals("bytes=0-499", parsed.segments[0].initSegmentRangeHeader)
        assertEquals("https://cdn.example.com/vod/init_b.mp4", parsed.segments[1].initSegmentUrl)
        assertEquals("bytes=100-699", parsed.segments[1].initSegmentRangeHeader)
    }

    @Test
    fun hlsMediaPlaylist_computesInheritedByteRangesAndIgnoresMalformedRanges() {
        val playlist = """
            #EXTM3U
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:1000@50
            big.mp4
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:500
            big.mp4
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:0@1550
            big.mp4
            #EXT-X-ENDLIST
        """.trimIndent()
        val parsed = ManifestParsers.parseHlsMediaPlaylist(playlist, "https://cdn.example.com/big/list.m3u8")
        assertEquals("bytes=50-1049", parsed.segments[0].httpRangeHeader)
        assertEquals("bytes=1050-1549", parsed.segments[1].httpRangeHeader)
        assertNull(parsed.segments[2].httpRangeHeader)
    }

    @Test
    fun validateByteRangeResponse_rejectsHttp200AndMismatchedContentRange() {
        assertNull(
            MediaIntegrityValidator.validateByteRangeResponse(
                httpCode = 206,
                contentRangeHeader = "bytes 100-599/5000",
                expectedStart = 100L,
                expectedLength = 500L,
            )
        )
        assertNull(
            MediaIntegrityValidator.validateByteRangeResponse(
                httpCode = 206,
                contentRangeHeader = "bytes 100-599/*",
                expectedStart = 100L,
                expectedLength = null,
            )
        )
        assertNotNull(
            MediaIntegrityValidator.validateByteRangeResponse(
                httpCode = 200,
                contentRangeHeader = null,
                expectedStart = 100L,
                expectedLength = 500L,
            )
        )
        assertNotNull(
            MediaIntegrityValidator.validateByteRangeResponse(
                httpCode = 206,
                contentRangeHeader = null,
                expectedStart = 100L,
                expectedLength = 500L,
            )
        )
        assertNotNull(
            MediaIntegrityValidator.validateByteRangeResponse(
                httpCode = 206,
                contentRangeHeader = "bytes 0-499/5000",
                expectedStart = 100L,
                expectedLength = 500L,
            )
        )
        assertNotNull(
            MediaIntegrityValidator.validateByteRangeResponse(
                httpCode = 206,
                contentRangeHeader = "bytes 100-499/5000",
                expectedStart = 100L,
                expectedLength = 500L,
            )
        )
    }

    @Test
    fun contentTypeAndHeaderValidation_rejectsHtmlJsonXmlAndAcceptsValidSegments() {
        assertTrue(MediaIntegrityValidator.isBlockedMediaContentType("text/html; charset=utf-8"))
        assertTrue(MediaIntegrityValidator.isBlockedMediaContentType("application/json"))
        assertTrue(MediaIntegrityValidator.isBlockedMediaContentType("application/xml"))
        assertTrue(MediaIntegrityValidator.isBlockedMediaContentType("text/plain"))
        assertFalse(MediaIntegrityValidator.isBlockedMediaContentType("video/mp2t"))
        assertFalse(MediaIntegrityValidator.isBlockedMediaContentType("video/mp4"))
        assertFalse(MediaIntegrityValidator.isBlockedMediaContentType(""))

        val bomHtml = "\uFEFF<!DOCTYPE html><html>404</html>".toByteArray()
        assertTrue(MediaIntegrityValidator.looksLikeTextErrorPayload(bomHtml))
        assertFalse(MediaIntegrityValidator.isValidHlsSegmentHeader(bomHtml, bomHtml.size))

        val jsonErr = "{\"error\":\"token expired\"}".toByteArray()
        assertTrue(MediaIntegrityValidator.looksLikeTextErrorPayload(jsonErr))
        assertFalse(MediaIntegrityValidator.isValidHlsSegmentHeader(jsonErr, jsonErr.size))

        val fmp4Prft = byteArrayOf(0x00, 0x00, 0x00, 0x20, 'p'.code.toByte(), 'r'.code.toByte(), 'f'.code.toByte(), 't'.code.toByte())
        assertTrue(MediaIntegrityValidator.isValidHlsSegmentHeader(fmp4Prft, fmp4Prft.size))

        val fmp4Mdat = byteArrayOf(0x00, 0x00, 0x01, 0x00, 'm'.code.toByte(), 'd'.code.toByte(), 'a'.code.toByte(), 't'.code.toByte())
        assertTrue(MediaIntegrityValidator.isValidHlsSegmentHeader(fmp4Mdat, fmp4Mdat.size))
    }

    @Test
    fun validateDownloadedFile_rejectsEmptyTruncatedAndHtmlFiles() {
        val emptyFile = File.createTempFile("kazis_empty_", ".mp4")
        val truncatedFile = File.createTempFile("kazis_trunc_", ".mp4")
        val htmlFile = File.createTempFile("kazis_html_", ".mp4")
        try {
            val emptyRes = MediaIntegrityValidator.validateDownloadedFile(emptyFile, expectedAudioOnly = false)
            assertFalse(emptyRes.isValid)
            assertTrue(emptyRes.errorReason.orEmpty().contains("empty"))

            val mp4Bytes = byteArrayOf(
                0x00, 0x00, 0x00, 0x18,
                'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
                'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            )
            truncatedFile.writeBytes(mp4Bytes)
            val truncRes = MediaIntegrityValidator.validateDownloadedFile(
                truncatedFile,
                expectedAudioOnly = false,
                expectedTotalBytes = 10_000L,
            )
            assertFalse(truncRes.isValid)
            assertTrue(truncRes.errorReason.orEmpty().contains("incomplete"))

            htmlFile.writeText("<!DOCTYPE html><html><body>Forbidden</body></html>")
            val htmlRes = MediaIntegrityValidator.validateDownloadedFile(htmlFile, expectedAudioOnly = false)
            assertFalse(htmlRes.isValid)
            assertTrue(htmlRes.errorReason.orEmpty().contains("HTML"))
        } finally {
            emptyFile.delete()
            truncatedFile.delete()
            htmlFile.delete()
        }
    }

    @Test
    fun fetchTextWithFinalUrl_preservesHttp404And403And410Errors() = runTest {
        val statusClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val path = chain.request().url.encodedPath
                val code = when {
                    path.endsWith("/404.m3u8") -> 404
                    path.endsWith("/403.m3u8") -> 403
                    path.endsWith("/410.m3u8") -> 410
                    else -> 200
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Error")
                    .header("Content-Type", if (code == 200) "application/vnd.apple.mpegurl" else "text/html")
                    .body(
                        (if (code == 200) "#EXTM3U\n#EXTINF:4,\nseg.ts\n#EXT-X-ENDLIST" else "<html>err</html>")
                            .toResponseBody("text/plain".toMediaType())
                    )
                    .build()
            }
            .build()
        val engine = MediaExtractorEngine(statusClient)

        val r404 = engine.fetchTextWithFinalUrl("https://cdn.example.com/404.m3u8", "https://site.example.com/watch")
        assertNotNull(r404)
        assertFalse(r404!!.isSuccessful)
        assertEquals(404, r404.statusCode)
        assertTrue(r404.errorMessage.orEmpty().contains("404"))

        val r403 = engine.fetchTextWithFinalUrl("https://cdn.example.com/403.m3u8", "https://site.example.com/watch")
        assertEquals(403, r403?.statusCode)
        assertTrue(r403?.errorMessage.orEmpty().contains("403"))

        val r410 = engine.fetchTextWithFinalUrl("https://cdn.example.com/410.m3u8", "https://site.example.com/watch")
        assertEquals(410, r410?.statusCode)
        assertTrue(r410?.errorMessage.orEmpty().contains("410"))

        val ok = engine.fetchTextWithFinalUrl("https://cdn.example.com/ok.m3u8", "https://site.example.com/watch")
        assertTrue(ok?.isSuccessful == true)
    }

    @Test
    fun applyPermittedHeaders_usesSourcePageRefererAndOmitsSpuriousOriginByDefault() {
        val engine = MediaExtractorEngine(OkHttpClient.Builder().cookieJar(WebViewCookieJar()).build())
        val builder = Request.Builder().url("https://cdn.example.net/hls/seg_1.ts")
        engine.applyPermittedHeaders(builder, "https://cdn.example.net/hls/seg_1.ts", "https://watch.example.com/v/123")
        val req = builder.build()
        assertEquals("https://watch.example.com/v/123", req.header("Referer"))
        assertNull(req.header("Origin"))

        val withOrigin = Request.Builder().url("https://cdn.example.net/hls/seg_1.ts")
        engine.applyPermittedHeaders(
            withOrigin,
            "https://cdn.example.net/hls/seg_1.ts",
            "https://watch.example.com/v/123",
            includeOrigin = true,
        )
        assertEquals("https://watch.example.com", withOrigin.build().header("Origin"))
    }

    @Test
    fun refreshExpiredUrl_excludesStaleUrlAndMatchesHlsType() = runTest {
        val pageHtml = """
            <html><body>
              <video src="https://cdn.example.com/old_expired.m3u8"></video>
              <video src="https://cdn.example.com/fresh_stream.m3u8"></video>
              <video src="https://cdn.example.com/preview.mp4"></video>
            </body></html>
        """.trimIndent()
        val playlistBody = """
            #EXTM3U
            #EXTINF:6.0,
            seg_01.ts
            #EXT-X-ENDLIST
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val url = chain.request().url.toString()
                val body = when {
                    url.endsWith("/watch") -> pageHtml
                    url.endsWith(".m3u8") -> playlistBody
                    else -> ""
                }
                val contentType = when {
                    url.endsWith("/watch") -> "text/html"
                    url.endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
                    else -> "video/mp4"
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", contentType)
                    .body(body.toResponseBody(contentType.toMediaType()))
                    .build()
            }
            .build()

        val engine = MediaExtractorEngine(client)
        val refreshed = engine.refreshExpiredUrl(
            sourcePageUrl = "https://site.example.com/watch",
            preferredResolution = "HLS Video",
            backendUrl = "",
            excludeUrl = "https://cdn.example.com/old_expired.m3u8",
            expectHls = true,
            expectAudioOnly = false,
        )
        assertEquals("https://cdn.example.com/fresh_stream.m3u8", refreshed)
    }

    @Test
    fun dashParser_stripsBomAndResolvesScopedBaseUrls() {
        val bomMpd = "\uFEFF" + """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011">
              <BaseURL>https://cdn.example.com/dash/</BaseURL>
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <Representation id="v1" width="1280" height="720" bandwidth="2000000" codecs="avc1.4d401f">
                    <BaseURL>video_720.mp4</BaseURL>
                  </Representation>
                </AdaptationSet>
                <AdaptationSet mimeType="audio/mp4">
                  <Representation id="a1" bandwidth="128000" codecs="mp4a.40.2">
                    <BaseURL>audio_128.m4a</BaseURL>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val parsed = ManifestParsers.parseDashManifest(bomMpd, "https://site.example.com/manifest.mpd")
        assertFalse(parsed.isDrmProtected)
        val video = parsed.formats.first { !it.isAudioOnly }
        assertEquals("https://cdn.example.com/dash/video_720.mp4", video.url)
        assertEquals("https://cdn.example.com/dash/audio_128.m4a", video.audioStreamUrl)
        assertTrue(video.requiresMuxing)
    }
}
