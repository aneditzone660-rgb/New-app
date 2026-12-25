package com.example.media

import android.net.Uri
import android.webkit.CookieManager
import com.example.model.DetectedMedia
import com.example.model.DetectionSource
import com.example.model.ExtractionResult
import com.example.model.MediaFormatOption
import com.example.model.MediaKind
import com.example.util.NetworkConnectivityHelper
import com.example.util.UrlAndFormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

data class MediaProbeInfo(
    val finalUrl: String,
    val contentType: String,
    val contentLength: Long,
    val supportsResume: Boolean,
    val statusCode: Int,
)

data class FetchedText(
    val finalUrl: String,
    val body: String,
    val statusCode: Int = 200,
    val contentType: String = "",
    val errorMessage: String? = null,
) {
    val isSuccessful: Boolean
        get() = statusCode in 200..299 && errorMessage == null
}

/**
 * Safely bridges authorized WebView session cookies into OkHttp so direct media
 * links served behind session-bound CDNs do not fail unnecessarily with HTTP 403.
 */
class WebViewCookieJar : CookieJar {
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        // Keep session mutations read-only from WebView CookieManager unless already present
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val raw = runCatching { CookieManager.getInstance().getCookie(url.toString()) }.getOrNull()
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(';')
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val name = pair.substring(0, idx).trim()
                val value = pair.substring(idx + 1).trim()
                if (name.isEmpty()) return@mapNotNull null
                runCatching {
                    Cookie.Builder()
                        .name(name)
                        .value(value)
                        .domain(url.host)
                        .path("/")
                        .build()
                }.getOrNull()
            }
    }
}

class MediaExtractorEngine(
    val okHttpClient: OkHttpClient = defaultHttpClient(),
) {
    private val selfHostedClient = SelfHostedExtractorClient(okHttpClient)

    private val spaPlatforms = listOf(
        "youtube.com", "youtu.be",
        "instagram.com",
        "tiktok.com",
        "facebook.com", "fb.watch",
        "twitter.com", "x.com",
    )

    fun isProtectedSpaPlatform(url: String): Boolean {
        val host = UrlAndFormatUtils.extractHost(url).lowercase(Locale.ROOT)
        return spaPlatforms.any { host == it || host.endsWith(".$it") }
    }

    suspend fun testSelfHostedBackend(backendUrl: String): Result<String> =
        selfHostedClient.checkHealth(backendUrl)

    fun buildOriginHeader(pageUrl: String?): String? {
        if (pageUrl.isNullOrBlank() || !UrlAndFormatUtils.isSafeWebUrl(pageUrl)) return null
        val uri = runCatching { Uri.parse(pageUrl) }.getOrNull() ?: return null
        val scheme = uri.scheme ?: return null
        val host = uri.host ?: return null
        return "$scheme://$host"
    }

    fun applyPermittedHeaders(
        builder: Request.Builder,
        mediaUrl: String,
        sourcePageUrl: String?,
        includeOrigin: Boolean = false,
    ) {
        builder.header("User-Agent", USER_AGENT)
        builder.header("Accept", "*/*")
        builder.header("Accept-Language", "en-US,en;q=0.9")
        if (!sourcePageUrl.isNullOrBlank() && UrlAndFormatUtils.isSafeWebUrl(sourcePageUrl)) {
            builder.header("Referer", sourcePageUrl)
            if (includeOrigin && !mediaUrl.equals(sourcePageUrl, ignoreCase = true)) {
                buildOriginHeader(sourcePageUrl)?.let { origin ->
                    builder.header("Origin", origin)
                }
            }
        }
        // Only attach Cookie header manually when OkHttp has no CookieJar configured,
        // avoiding duplicate Cookie headers alongside WebViewCookieJar.
        if (okHttpClient.cookieJar === CookieJar.NO_COOKIES) {
            runCatching {
                val cookie = CookieManager.getInstance().getCookie(mediaUrl)
                if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)
            }
        }
    }

    /**
     * Probes headers for a media URL to verify Content-Type, file size, redirects, and real Range resume support.
     */
    suspend fun probeMediaUrl(url: String, referer: String? = null): MediaProbeInfo? =
        withContext(Dispatchers.IO) {
            if (!UrlAndFormatUtils.isSafeWebUrl(url)) return@withContext null
            runCatching {
                val headReq = Request.Builder()
                    .url(url)
                    .head()
                    .apply { applyPermittedHeaders(this, url, referer) }
                    .build()

                okHttpClient.newCall(headReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val contentType = resp.header("Content-Type").orEmpty().substringBefore(';').trim()
                        val length = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        val acceptRanges = resp.header("Accept-Ranges").orEmpty()
                        return@withContext MediaProbeInfo(
                            finalUrl = resp.request.url.toString(),
                            contentType = contentType,
                            contentLength = length,
                            supportsResume = acceptRanges.equals("bytes", ignoreCase = true),
                            statusCode = resp.code,
                        )
                    }
                    // If explicitly blocked with 401/404/410, surface status without pretending OK
                    if (resp.code in listOf(401, 404, 410)) {
                        return@withContext MediaProbeInfo(
                            finalUrl = resp.request.url.toString(),
                            contentType = "",
                            contentLength = -1L,
                            supportsResume = false,
                            statusCode = resp.code,
                        )
                    }
                }

                // Fallback: single-byte Range GET when servers reject HEAD with 403/405
                val getReq = Request.Builder()
                    .url(url)
                    .get()
                    .header("Range", "bytes=0-0")
                    .apply { applyPermittedHeaders(this, url, referer) }
                    .build()

                okHttpClient.newCall(getReq).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) {
                        return@withContext MediaProbeInfo(
                            finalUrl = resp.request.url.toString(),
                            contentType = "",
                            contentLength = -1L,
                            supportsResume = false,
                            statusCode = resp.code,
                        )
                    }
                    val contentType = resp.header("Content-Type").orEmpty().substringBefore(';').trim()
                    val contentRangeTotal = resp.header("Content-Range")
                        ?.substringAfter('/', "")?.toLongOrNull()
                    val length = contentRangeTotal
                        ?: resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    MediaProbeInfo(
                        finalUrl = resp.request.url.toString(),
                        contentType = contentType,
                        contentLength = length,
                        supportsResume = resp.code == 206 ||
                            resp.header("Accept-Ranges").equals("bytes", ignoreCase = true),
                        statusCode = resp.code,
                    )
                }
            }.getOrNull()
        }

    /**
     * Expands a single raw media URL into a verified [DetectedMedia] record with ONLY
     * genuinely available formats and accurate resolution labels.
     */
    suspend fun inspectMediaCandidate(
        mediaUrl: String,
        sourcePageUrl: String,
        titleHint: String = "",
        thumbnailUrl: String = "",
        source: DetectionSource = DetectionSource.AUTO_NETWORK,
        widthHint: Int = 0,
        heightHint: Int = 0,
        durationHint: Double? = null,
        labelHint: String = "",
    ): DetectedMedia? = withContext(Dispatchers.IO) {
        if (!UrlAndFormatUtils.isSafeWebUrl(mediaUrl) || UrlAndFormatUtils.isIgnoredAssetUrl(mediaUrl)) {
            return@withContext null
        }

        val resolvedTitle = UrlAndFormatUtils.inferTitleFromUrl(mediaUrl, titleHint)
        val normalizedId = "media_${UrlAndFormatUtils.normalizeDedupeKey(mediaUrl).hashCode()}"

        // 1. HLS Playlist (.m3u8)
        if (UrlAndFormatUtils.isHlsUrl(mediaUrl)) {
            val fetched = fetchTextWithFinalUrl(mediaUrl, sourcePageUrl, maxBytes = 512_000)
            if (fetched != null && fetched.isSuccessful && ManifestParsers.stripBom(fetched.body).contains("#EXTM3U")) {
                val parsed = ManifestParsers.parseHlsPlaylist(fetched.body, fetched.finalUrl, durationHint)
                if (parsed.formats.isNotEmpty()) {
                    return@withContext DetectedMedia(
                        id = normalizedId,
                        title = resolvedTitle,
                        sourcePageUrl = sourcePageUrl,
                        primaryUrl = fetched.finalUrl,
                        thumbnailUrl = thumbnailUrl,
                        kind = if (parsed.isEncrypted) MediaKind.DRM_PROTECTED else MediaKind.HLS_STREAM,
                        source = source,
                        durationSeconds = durationHint,
                        formats = parsed.formats,
                        isDrmProtected = parsed.isEncrypted,
                        note = if (parsed.isEncrypted) {
                            "Encrypted HLS stream — KazisTube does not bypass DRM"
                        } else {
                            "${parsed.formats.size} stream option(s) from playlist"
                        },
                    )
                }
            }
            return@withContext DetectedMedia(
                id = normalizedId,
                title = resolvedTitle,
                sourcePageUrl = sourcePageUrl,
                primaryUrl = mediaUrl,
                thumbnailUrl = thumbnailUrl,
                kind = MediaKind.HLS_STREAM,
                source = source,
                durationSeconds = durationHint,
                formats = listOf(
                    MediaFormatOption(
                        id = "hls_raw_${mediaUrl.hashCode()}",
                        url = mediaUrl,
                        container = "TS",
                        resolutionLabel = "HLS Stream",
                        mimeType = "video/mp2t",
                        isHls = true,
                        supportsResume = false,
                        note = "Playlist detected — segments verified on download",
                    )
                ),
            )
        }

        // 2. MPEG-DASH Manifest (.mpd)
        if (UrlAndFormatUtils.isDashUrl(mediaUrl)) {
            val fetched = fetchTextWithFinalUrl(mediaUrl, sourcePageUrl, maxBytes = 512_000)
            if (fetched != null && fetched.isSuccessful && ManifestParsers.stripBom(fetched.body).contains("<MPD", ignoreCase = true)) {
                val parsed = ManifestParsers.parseDashManifest(fetched.body, fetched.finalUrl)
                return@withContext DetectedMedia(
                    id = normalizedId,
                    title = resolvedTitle,
                    sourcePageUrl = sourcePageUrl,
                    primaryUrl = fetched.finalUrl,
                    thumbnailUrl = thumbnailUrl,
                    kind = if (parsed.isDrmProtected) MediaKind.DRM_PROTECTED else MediaKind.DASH_STREAM,
                    source = source,
                    durationSeconds = durationHint,
                    formats = parsed.formats,
                    isDrmProtected = parsed.isDrmProtected,
                    note = if (parsed.isDrmProtected) {
                        "DRM-protected DASH stream cannot be downloaded"
                    } else {
                        "Adaptive DASH tracks require muxing (configure optional backend to merge)"
                    },
                )
            }
        }

        // 3. Direct Video / Audio File
        val probe = probeMediaUrl(mediaUrl, sourcePageUrl)
        if (probe != null && probe.contentType.startsWith("text/html", ignoreCase = true)) {
            return@withContext null
        }

        val finalUrl = probe?.finalUrl ?: mediaUrl
        val ext = UrlAndFormatUtils.extractExtension(finalUrl)
            .ifBlank { extensionFromMime(probe?.contentType.orEmpty()) }
            .ifBlank { if (UrlAndFormatUtils.isAudioUrl(mediaUrl)) "mp3" else "mp4" }

        val isAudio = ext in setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac") ||
            probe?.contentType?.startsWith("audio/", ignoreCase = true) == true
        // Honest resolution label derived strictly from actual dimensions or explicit HTML/URL quality markers
        val resLabel = when {
            isAudio -> "Audio"
            widthHint > 0 || heightHint > 0 ->
                NetworkConnectivityHelper.formatResolutionLabel(widthHint, heightHint, ext)
            else -> ManifestParsers.detectExplicitResolutionFromText(labelHint)
                ?: ManifestParsers.detectExplicitResolutionFromText(finalUrl)
                ?: ext.uppercase(Locale.ROOT)
        }
        val mime = probe?.contentType?.takeIf { it.startsWith("video/") || it.startsWith("audio/") }
            ?: UrlAndFormatUtils.mimeTypeForExtension(ext)

        val noteText = when {
            probe != null && probe.statusCode in listOf(401, 403) ->
                "Server returned HTTP ${probe.statusCode} during probe — link may require browser session or refresh"
            probe?.supportsResume == true -> "Direct download • Pause/Resume supported"
            probe != null -> "Direct download • Server does not advertise resume"
            else -> "Direct media link detected"
        }

        val format = MediaFormatOption(
            id = "direct_${ext}_${mediaUrl.hashCode()}",
            url = finalUrl,
            container = ext.uppercase(Locale.ROOT),
            resolutionLabel = resLabel,
            mimeType = mime,
            fileSizeBytes = probe?.contentLength ?: -1L,
            isAudioOnly = isAudio,
            supportsResume = probe?.supportsResume == true,
            note = noteText,
        )

        DetectedMedia(
            id = normalizedId,
            title = resolvedTitle,
            sourcePageUrl = sourcePageUrl,
            primaryUrl = format.url,
            thumbnailUrl = thumbnailUrl,
            kind = if (isAudio) MediaKind.AUDIO else MediaKind.VIDEO,
            source = source,
            durationSeconds = durationHint,
            formats = listOf(format),
            note = format.note,
        )
    }

    suspend fun analyzeUrl(
        targetUrl: String,
        backendUrl: String,
        domCandidates: List<DetectedMedia> = emptyList(),
        hasBlobStream: Boolean = false,
    ): ExtractionResult = withContext(Dispatchers.IO) {
        if (!UrlAndFormatUtils.isSafeWebUrl(targetUrl)) {
            return@withContext ExtractionResult(
                pageUrl = targetUrl,
                candidates = emptyList(),
                statusMessage = "Invalid URL. Enter an http:// or https:// address.",
                error = "Invalid URL",
            )
        }

        val merged = LinkedHashMap<String, DetectedMedia>()
        domCandidates.forEach { item ->
            merged[UrlAndFormatUtils.normalizeDedupeKey(item.primaryUrl)] = item
        }

        if (UrlAndFormatUtils.isCandidateMediaUrl(targetUrl)) {
            inspectMediaCandidate(
                mediaUrl = targetUrl,
                sourcePageUrl = targetUrl,
                source = DetectionSource.MANUAL_SCAN,
            )?.let { item ->
                merged[UrlAndFormatUtils.normalizeDedupeKey(item.primaryUrl)] = item
            }
            return@withContext ExtractionResult(
                pageUrl = targetUrl,
                candidates = merged.values.toList(),
                statusMessage = if (merged.isNotEmpty()) {
                    "Detected ${merged.size} downloadable media item(s)."
                } else {
                    "Could not verify media at this link."
                },
            )
        }

        val cleanBackend = backendUrl.trim()
        if (cleanBackend.isNotEmpty()) {
            val remote = selfHostedClient.extract(cleanBackend, targetUrl)
            if (remote.isSuccess) {
                val items = remote.getOrNull().orEmpty()
                if (items.isNotEmpty()) {
                    items.forEach { item ->
                        merged[UrlAndFormatUtils.normalizeDedupeKey(item.primaryUrl)] = item
                    }
                    return@withContext ExtractionResult(
                        pageUrl = targetUrl,
                        candidates = merged.values.toList(),
                        statusMessage = "Extracted ${merged.size} item(s) using your self-hosted backend.",
                        usedSelfHostedBackend = true,
                    )
                }
            }
        }

        val html = fetchText(targetUrl, targetUrl, maxBytes = 1_500_000)
        if (!html.isNullOrBlank()) {
            val hits = ManifestParsers.parseHtmlMedia(html, targetUrl).take(12)
            for (hit in hits) {
                val key = UrlAndFormatUtils.normalizeDedupeKey(hit.url)
                if (!merged.containsKey(key)) {
                    inspectMediaCandidate(
                        mediaUrl = hit.url,
                        sourcePageUrl = targetUrl,
                        titleHint = hit.title,
                        thumbnailUrl = hit.thumbnailUrl,
                        source = DetectionSource.MANUAL_SCAN,
                        labelHint = hit.resolutionLabel,
                    )?.let { inspected ->
                        merged[key] = inspected
                    }
                }
            }
        }

        val isSpa = isProtectedSpaPlatform(targetUrl)
        val resultList = groupQualityVariants(merged.values.toList())
        ExtractionResult(
            pageUrl = targetUrl,
            candidates = resultList,
            statusMessage = when {
                resultList.isNotEmpty() -> "Found ${resultList.size} media candidate(s)."
                hasBlobStream && cleanBackend.isEmpty() ->
                    "This player uses a MediaSource/blob stream that WebView cannot export directly. Configure your optional self-hosted yt-dlp backend in Settings for supported public links."
                isSpa && cleanBackend.isEmpty() ->
                    "This site uses dynamic or protected streams that WebView cannot expose directly. Configure your optional self-hosted yt-dlp backend in Settings to analyze supported public links."
                isSpa ->
                    "No downloadable formats returned. Check that your self-hosted backend is running and supports this URL."
                else ->
                    "No downloadable media found. Try playing the video first, then tap Detect again."
            },
            isUnsupportedPlatform = (isSpa || hasBlobStream) && resultList.isEmpty(),
            needsBackendHint = (isSpa || hasBlobStream) && cleanBackend.isEmpty(),
        )
    }

    /**
     * Attempts a single legitimate re-extraction from the original source page when
     * a signed media URL returns HTTP 401/403/404/410.
     */
    suspend fun refreshExpiredUrl(
        sourcePageUrl: String,
        preferredResolution: String,
        backendUrl: String,
        excludeUrl: String = "",
        expectHls: Boolean = false,
        expectAudioOnly: Boolean = false,
    ): String? {
        if (!UrlAndFormatUtils.isSafeWebUrl(sourcePageUrl)) return null
        val result = analyzeUrl(targetUrl = sourcePageUrl, backendUrl = backendUrl)
        val candidates = result.candidates
            .flatMap { it.formats }
            .filter {
                !it.isDrmProtected &&
                    !it.requiresMuxing &&
                    UrlAndFormatUtils.isSafeWebUrl(it.url) &&
                    (excludeUrl.isBlank() || !it.url.equals(excludeUrl, ignoreCase = true)) &&
                    (!expectHls || it.isHls) &&
                    it.isAudioOnly == expectAudioOnly
            }
        if (candidates.isEmpty()) return null
        val matched = candidates.firstOrNull {
            it.resolutionLabel.equals(preferredResolution, ignoreCase = true)
        } ?: candidates.first()
        return matched.url.takeIf { UrlAndFormatUtils.isSafeWebUrl(it) }
    }

    suspend fun fetchText(url: String, referer: String? = null, maxBytes: Int = 512_000): String? =
        fetchTextWithFinalUrl(url, referer, maxBytes)?.takeIf { it.isSuccessful }?.body

    suspend fun fetchTextWithFinalUrl(url: String, referer: String? = null, maxBytes: Int = 512_000): FetchedText? =
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .apply { applyPermittedHeaders(this, url, referer) }
                    .build()
                okHttpClient.newCall(req).execute().use { resp ->
                    val finalUrl = resp.request.url.toString()
                    val contentType = resp.header("Content-Type").orEmpty().substringBefore(';').trim()
                    if (!resp.isSuccessful) {
                        val retryAfter = resp.header("Retry-After")?.toLongOrNull()
                        return@withContext FetchedText(
                            finalUrl = finalUrl,
                            body = "",
                            statusCode = resp.code,
                            contentType = contentType,
                            errorMessage = NetworkConnectivityHelper.describeHttpDownloadError(resp.code, retryAfter),
                        )
                    }
                    val source = resp.body?.source() ?: return@withContext FetchedText(
                        finalUrl = finalUrl,
                        body = "",
                        statusCode = resp.code,
                        contentType = contentType,
                        errorMessage = "Empty response body.",
                    )
                    source.request(maxBytes.toLong())
                    val buffer = source.buffer
                    val readLen = minOf(buffer.size, maxBytes.toLong())
                    FetchedText(
                        finalUrl = finalUrl,
                        body = buffer.snapshot(readLen.toInt()).utf8(),
                        statusCode = resp.code,
                        contentType = contentType,
                    )
                }
            } catch (e: Exception) {
                FetchedText(
                    finalUrl = url,
                    body = "",
                    statusCode = 0,
                    errorMessage = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Network error while fetching manifest.",
                )
            }
        }

    private fun extensionFromMime(mime: String): String = when (mime.lowercase(Locale.ROOT)) {
        "video/mp4" -> "mp4"
        "video/webm" -> "webm"
        "video/quicktime" -> "mov"
        "video/x-matroska" -> "mkv"
        "video/mp2t" -> "ts"
        "audio/mpeg" -> "mp3"
        "audio/mp4", "audio/x-m4a" -> "m4a"
        "audio/aac" -> "aac"
        "audio/ogg", "audio/opus" -> "ogg"
        "audio/wav" -> "wav"
        else -> ""
    }

    /**
     * Groups multiple direct progressive video variants belonging to the same source video
     * (e.g. clip_360p.mp4, clip_480p.mp4, clip_720p.mp4, clip_1080p.mp4) into one card
     * ordered highest quality first, without inventing any qualities not exposed by the source.
     */
    internal fun groupQualityVariants(candidates: List<DetectedMedia>): List<DetectedMedia> {
        if (candidates.size <= 1) return candidates
        val grouped = LinkedHashMap<String, MutableList<DetectedMedia>>()
        for (item in candidates) {
            val isGroupableDirect = item.kind == MediaKind.VIDEO &&
                !item.isDrmProtected &&
                item.formats.isNotEmpty() &&
                item.formats.all { !it.isHls && !it.isDash && !it.isAudioOnly }
            val key = if (isGroupableDirect) {
                ManifestParsers.normalizedQualityGroupKey(item.primaryUrl, item.sourcePageUrl)
            } else {
                "single_${UrlAndFormatUtils.normalizeDedupeKey(item.primaryUrl)}"
            }
            grouped.getOrPut(key) { mutableListOf() }.add(item)
        }
        return grouped.values.map { bucket ->
            if (bucket.size == 1) {
                bucket.first()
            } else {
                val base = bucket.first()
                val mergedFormats = bucket
                    .flatMap { it.formats }
                    .distinctBy { UrlAndFormatUtils.normalizeDedupeKey(it.url) }
                    .sortedWith(
                        compareByDescending<MediaFormatOption> { ManifestParsers.parseHeight(it.resolutionLabel) }
                            .thenByDescending { it.fileSizeBytes }
                            .thenByDescending { it.bitrateBps }
                    )
                base.copy(
                    primaryUrl = mergedFormats.first().url,
                    formats = mergedFormats,
                    note = "${mergedFormats.size} quality option(s) available",
                )
            }
        }
    }

    companion object {
        // Standard modern mobile Chrome User-Agent without bot-triggering custom suffix
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .cookieJar(WebViewCookieJar())
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }
}
