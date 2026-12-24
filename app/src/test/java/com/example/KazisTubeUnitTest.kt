package com.example

import android.webkit.WebViewClient
import com.example.data.db.SearchEngine
import com.example.media.ManifestParsers
import com.example.media.MediaIntegrityValidator
import com.example.util.NetworkConnectivityHelper
import com.example.util.UrlAndFormatUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KazisTubeUnitTest {

    @Test
    fun safeWebUrl_allowsHttpAndHttps_blocksUnsafeSchemes() {
        assertTrue(UrlAndFormatUtils.isSafeWebUrl("https://example.com/video.mp4"))
        assertTrue(UrlAndFormatUtils.isSafeWebUrl("http://127.0.0.1:8080/health"))
        assertFalse(UrlAndFormatUtils.isSafeWebUrl("javascript:alert(1)"))
        assertFalse(UrlAndFormatUtils.isSafeWebUrl("file:///etc/passwd"))
        assertFalse(UrlAndFormatUtils.isSafeWebUrl("content://media/external/video/1"))
        assertFalse(UrlAndFormatUtils.isSafeWebUrl(""))
    }

    @Test
    fun candidateMediaDetection_ignoresImagesAndAds() {
        assertTrue(UrlAndFormatUtils.isCandidateMediaUrl("https://cdn.example.com/clip.mp4?token=abc"))
        assertTrue(UrlAndFormatUtils.isCandidateMediaUrl("https://cdn.example.com/master.m3u8"))
        assertTrue(UrlAndFormatUtils.isCandidateMediaUrl("https://cdn.example.com/audio.mp3"))
        assertFalse(UrlAndFormatUtils.isCandidateMediaUrl("https://cdn.example.com/poster.jpg"))
        assertFalse(UrlAndFormatUtils.isCandidateMediaUrl("https://cdn.example.com/app.js"))
        assertFalse(UrlAndFormatUtils.isCandidateMediaUrl("https://google-analytics.com/collect.mp4"))
    }

    @Test
    fun resolveInputToUrl_handlesSearchQueriesAndDomains() {
        assertEquals(
            "https://vimeo.com",
            UrlAndFormatUtils.resolveInputToUrl("vimeo.com", SearchEngine.GOOGLE),
        )
        assertEquals(
            "https://www.google.com/search?q=kotlin%20compose",
            UrlAndFormatUtils.resolveInputToUrl("kotlin compose", SearchEngine.GOOGLE),
        )
    }

    @Test
    fun sanitizeFileName_removesIllegalCharactersAndAddsExtension() {
        val result = UrlAndFormatUtils.sanitizeFileName("My: Video / Test? *2026*", "mp4")
        assertFalse(result.contains(':'))
        assertFalse(result.contains('/'))
        assertFalse(result.contains('?'))
        assertTrue(result.endsWith(".mp4"))
    }

    @Test
    fun formatHelpers_returnExpectedStrings() {
        assertEquals("1.5 MB", UrlAndFormatUtils.formatBytes((1.5 * 1024 * 1024).toLong()))
        assertEquals("2m 5s", UrlAndFormatUtils.formatEta(125))
        assertEquals("1:05:09", UrlAndFormatUtils.formatDuration(3909.0))
    }

    @Test
    fun hlsMasterParser_extractsSortedVariantsAndDetectsEncryption() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS="avc1.4d401e,mp4a.40.2"
            low/prog_index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
            high/prog_index.m3u8
        """.trimIndent()
        val parsed = ManifestParsers.parseHlsPlaylist(master, "https://cdn.example.com/vod/master.m3u8")
        assertTrue(parsed.isMaster)
        assertFalse(parsed.isEncrypted)
        assertEquals(2, parsed.formats.size)
        assertEquals("1080p", parsed.formats.first().resolutionLabel)
        assertEquals("https://cdn.example.com/vod/high/prog_index.m3u8", parsed.formats.first().url)

        val encrypted = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="https://cdn.example.com/key.bin"
            #EXTINF:4.0,
            seg1.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val encParsed = ManifestParsers.parseHlsMediaPlaylist(encrypted, "https://cdn.example.com/vod/list.m3u8")
        assertTrue(encParsed.isEncrypted)
        assertFalse(encParsed.isLive)
        assertEquals(1, encParsed.segmentUrls.size)
    }

    @Test
    fun dashParser_flagsContentProtectionDrm() {
        val mpd = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <ContentProtection schemeIdUri="urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"/>
                  <Representation id="1" width="1280" height="720" bandwidth="2500000" codecs="avc1.4d401f"/>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val parsed = ManifestParsers.parseDashManifest(mpd, "https://cdn.example.com/stream.mpd")
        assertTrue(parsed.isDrmProtected)
        assertTrue(parsed.formats.all { it.isDrmProtected })
    }

    @Test
    fun htmlMediaParser_findsOgVideoAndVideoSource() {
        val html = """
            <html>
              <head>
                <title>Sample Clip</title>
                <meta property="og:image" content="/thumb.jpg"/>
                <meta property="og:video" content="/videos/sample.mp4"/>
              </head>
              <body>
                <video poster="/thumb.jpg">
                  <source src="https://media.example.com/hd.webm" type="video/webm"/>
                </video>
              </body>
            </html>
        """.trimIndent()
        val hits = ManifestParsers.parseHtmlMedia(html, "https://example.com/watch")
        assertEquals(2, hits.size)
        assertEquals("https://example.com/videos/sample.mp4", hits[0].url)
        assertEquals("https://media.example.com/hd.webm", hits[1].url)
    }

    @Test
    fun formatResolutionLabel_neverInventsBogusLabels() {
        assertEquals("4K", NetworkConnectivityHelper.formatResolutionLabel(3840, 2160, "mp4"))
        assertEquals("1080p", NetworkConnectivityHelper.formatResolutionLabel(1920, 1080, "mp4"))
        assertEquals("720p", NetworkConnectivityHelper.formatResolutionLabel(1280, 720, "webm"))
        // Non-standard widthxheight must NOT become "1024p"
        assertEquals("1024×576", NetworkConnectivityHelper.formatResolutionLabel(1024, 576, "mp4"))
        assertEquals("MP4", NetworkConnectivityHelper.formatResolutionLabel(0, 0, "mp4"))
    }

    @Test
    fun describeHttpDownloadError_distinguishesAuthForbiddenNotFoundExpiredRateLimit() {
        assertTrue(NetworkConnectivityHelper.describeHttpDownloadError(401).contains("401"))
        assertTrue(NetworkConnectivityHelper.describeHttpDownloadError(403).contains("403"))
        assertTrue(NetworkConnectivityHelper.describeHttpDownloadError(404).contains("404"))
        assertTrue(NetworkConnectivityHelper.describeHttpDownloadError(410).contains("410"))
        assertTrue(NetworkConnectivityHelper.describeHttpDownloadError(416).contains("416"))
        val rl = NetworkConnectivityHelper.describeHttpDownloadError(429, retryAfterSec = 45)
        assertTrue(rl.contains("429") && rl.contains("45s"))
    }

    @Test
    fun describeWebViewError_separatesOfflineFromDnsTimeoutAndSsl() {
        val offline = NetworkConnectivityHelper.describeWebViewError(
            WebViewClient.ERROR_HOST_LOOKUP, "ERR_NAME_NOT_RESOLVED", isOnline = false
        )
        assertEquals("No Internet Connection", offline.first)

        val dns = NetworkConnectivityHelper.describeWebViewError(
            WebViewClient.ERROR_HOST_LOOKUP, "ERR_NAME_NOT_RESOLVED", isOnline = true
        )
        assertEquals("Site Address Not Found", dns.first)

        val timeout = NetworkConnectivityHelper.describeWebViewError(
            WebViewClient.ERROR_TIMEOUT, "ERR_CONNECTION_TIMED_OUT", isOnline = true
        )
        assertEquals("Connection Timed Out", timeout.first)

        val ssl = NetworkConnectivityHelper.describeWebViewError(
            WebViewClient.ERROR_FAILED_SSL_HANDSHAKE, "SSL error", isOnline = true
        )
        assertEquals("Secure Connection Failed", ssl.first)
    }

    @Test
    fun adFiltering_blocksPrerollAdNetworksAndTrackingVideos() {
        assertTrue(UrlAndFormatUtils.isAdOrTrackingUrl("https://imasdk.googleapis.com/js/sdkloader/ima3.js"))
        assertTrue(UrlAndFormatUtils.isAdOrTrackingUrl("https://cdn.example.com/ads/preroll_clip.mp4"))
        assertTrue(UrlAndFormatUtils.isAdOrTrackingUrl("https://cdn.example.com/video.mp4?ad_type=vast"))
        assertFalse(UrlAndFormatUtils.isCandidateMediaUrl("https://cdn.example.com/ads/preroll_clip.mp4"))
        assertFalse(UrlAndFormatUtils.isAdOrTrackingUrl("https://archive.org/download/sample/movie_720p.mp4"))
    }

    @Test
    fun describeWebViewError_classifiesAddressUnreachableAndNetworkChanged() {
        val unreachable = NetworkConnectivityHelper.describeWebViewError(
            WebViewClient.ERROR_CONNECT, "net::ERR_ADDRESS_UNREACHABLE", isOnline = true
        )
        assertEquals("Server Address Unreachable", unreachable.first)

        val changed = NetworkConnectivityHelper.describeWebViewError(
            WebViewClient.ERROR_IO, "net::ERR_NETWORK_CHANGED", isOnline = true
        )
        assertEquals("Network Changed", changed.first)

        val disconnected = NetworkConnectivityHelper.describeWebViewError(
            WebViewClient.ERROR_IO, "net::ERR_INTERNET_DISCONNECTED", isOnline = true
        )
        assertEquals("No Internet Connection", disconnected.first)
    }

    @Test
    fun hlsMediaPlaylist_parsesExtXMapInitSegmentForFmp4() {
        val fmp4Playlist = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:6.0,
            seg_001.m4s
            #EXTINF:6.0,
            seg_002.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val parsed = ManifestParsers.parseHlsMediaPlaylist(fmp4Playlist, "https://cdn.example.com/stream/index.m3u8")
        assertEquals("https://cdn.example.com/stream/init.mp4", parsed.initSegmentUrl)
        assertEquals(2, parsed.segmentUrls.size)
        assertFalse(parsed.isLive)
    }

    @Test
    fun mediaIntegrityValidator_detectsContainersAndRejectsHtmlErrorPages() {
        val mp4Header = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
        )
        val mp4 = MediaIntegrityValidator.detectContainerFromHeader(mp4Header)
        assertEquals("MP4", mp4?.formatLabel)
        assertEquals("video/mp4", mp4?.mimeType)

        val webmHeader = byteArrayOf(
            0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(),
            0x01, 0x00, 0x00, 0x00, 'w'.code.toByte(), 'e'.code.toByte(), 'b'.code.toByte(), 'm'.code.toByte(),
        )
        val webm = MediaIntegrityValidator.detectContainerFromHeader(webmHeader)
        assertEquals("WebM", webm?.formatLabel)
        assertEquals("video/webm", webm?.mimeType)

        val mp3Header = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 0x04, 0x00)
        val mp3 = MediaIntegrityValidator.detectContainerFromHeader(mp3Header)
        assertEquals("MP3", mp3?.formatLabel)
        assertFalse(mp3?.isVideoContainer == true)

        val htmlError = "<!DOCTYPE html><html><body>403 Forbidden</body></html>".toByteArray()
        assertTrue(MediaIntegrityValidator.looksLikeTextErrorPayload(htmlError))
        assertEquals(null, MediaIntegrityValidator.detectContainerFromHeader(htmlError))
        assertFalse(MediaIntegrityValidator.isValidHlsSegmentHeader(htmlError, htmlError.size))

        val tsSegment = ByteArray(188) { 0x00 }.apply { this[0] = 0x47 }
        assertTrue(MediaIntegrityValidator.isValidHlsSegmentHeader(tsSegment, tsSegment.size))
    }

    @Test
    fun hlsMediaPlaylist_parsesByteRangesAndInitMapRange() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-TARGETDURATION:6
            #EXT-X-MAP:URI="stream.mp4",BYTERANGE="720@0"
            #EXTINF:6.0,
            #EXT-X-BYTERANGE:1000@720
            stream.mp4
            #EXTINF:6.0,
            #EXT-X-BYTERANGE:1500
            stream.mp4
            #EXT-X-ENDLIST
        """.trimIndent()
        val parsed = ManifestParsers.parseHlsMediaPlaylist(
            playlist,
            "https://edge.cdn.example.com/v2/hls/720p/index.m3u8",
        )
        assertEquals("https://edge.cdn.example.com/v2/hls/720p/stream.mp4", parsed.initSegmentUrl)
        assertEquals("bytes=0-719", parsed.initSegmentRangeHeader)
        assertEquals(2, parsed.segments.size)
        assertEquals("bytes=720-1719", parsed.segments[0].httpRangeHeader)
        assertEquals("bytes=1720-3219", parsed.segments[1].httpRangeHeader)
    }

    @Test
    fun hlsResolveUrl_usesRedirectedPlaylistFinalUrl() {
        val redirectedPlaylist = "https://cdn-node-42.example.net/media/abc/1080p/playlist.m3u8?token=xyz"
        assertEquals(
            "https://cdn-node-42.example.net/media/abc/1080p/seg_0001.ts",
            ManifestParsers.resolveUrl(redirectedPlaylist, "seg_0001.ts"),
        )
        assertEquals(
            "https://cdn-node-42.example.net/media/shared/init.mp4",
            ManifestParsers.resolveUrl(redirectedPlaylist, "../../shared/init.mp4"),
        )
    }
}

