package com.example.media

import com.example.model.DetectedMedia
import com.example.model.DetectionSource
import com.example.model.ExtractionResult
import com.example.model.MediaFormatOption
import com.example.model.MediaKind
import com.example.util.UrlAndFormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

    /**
     * Probes headers for a media URL to verify Content-Type, file size, and real Range resume support.
     */
    suspend fun probeMediaUrl(url: String, referer: String? = null): MediaProbeInfo? =
        withContext(Dispatchers.IO) {
            if (!UrlAndFormatUtils.isSafeWebUrl(url)) return@withContext null
            runCatching {
                val headReq = Request.Builder()
                    .url(url)
                    .head()
                    .apply {
                        header("User-Agent", USER_AGENT)
                        if (!referer.isNullOrBlank() && UrlAndFormatUtils.isSafeWebUrl(referer)) {
                            header("Referer", referer)
                        }
                    }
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
                }

                // Fallback: single-byte Range GET when servers reject HEAD
                val getReq = Request.Builder()
                    .url(url)
                    .get()
                    .header("User-Agent", USER_AGENT)
                    .header("Range", "bytes=0-0")
                    .apply {
                        if (!referer.isNullOrBlank() && UrlAndFormatUtils.isSafeWebUrl(referer)) {
                            header("Referer", referer)
                        }
                    }
                    .build()

                okHttpClient.newCall(getReq).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) return@withContext null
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
     * Expands a single raw media URL (direct MP4/WebM/MP3, HLS .m3u8, or DASH .mpd) into a
     * verified [DetectedMedia] record with only genuinely available formats.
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
    ): DetectedMedia? = withContext(Dispatchers.IO) {
        if (!UrlAndFormatUtils.isSafeWebUrl(mediaUrl) || UrlAndFormatUtils.isIgnoredAssetUrl(mediaUrl)) {
            return@withContext null
        }

        val resolvedTitle = UrlAndFormatUtils.inferTitleFromUrl(mediaUrl, titleHint)
        val normalizedId = "media_${UrlAndFormatUtils.normalizeDedupeKey(mediaUrl).hashCode()}"

        // 1. HLS Playlist (.m3u8)
        if (UrlAndFormatUtils.isHlsUrl(mediaUrl)) {
            val text = fetchText(mediaUrl, sourcePageUrl, maxBytes = 512_000)
            if (text != null && text.contains("#EXTM3U")) {
                val parsed = ManifestParsers.parseHlsPlaylist(text, mediaUrl)
                if (parsed.formats.isNotEmpty()) {
                    return@withContext DetectedMedia(
                        id = normalizedId,
                        title = resolvedTitle,
                        sourcePageUrl = sourcePageUrl,
                        primaryUrl = mediaUrl,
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
            val text = fetchText(mediaUrl, sourcePageUrl, maxBytes = 512_000)
            if (text != null && text.contains("<MPD", ignoreCase = true)) {
                val parsed = ManifestParsers.parseDashManifest(text, mediaUrl)
                return@withContext DetectedMedia(
                    id = normalizedId,
                    title = resolvedTitle,
                    sourcePageUrl = sourcePageUrl,
                    primaryUrl = mediaUrl,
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
        val ext = UrlAndFormatUtils.extractExtension(probe?.finalUrl ?: mediaUrl)
            .ifBlank { extensionFromMime(probe?.contentType.orEmpty()) }
            .ifBlank { if (UrlAndFormatUtils.isAudioUrl(mediaUrl)) "mp3" else "mp4" }

        val isAudio = ext in setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac") ||
            probe?.contentType?.startsWith("audio/", ignoreCase = true) == true
        val resLabel = when {
            isAudio -> "Audio"
            heightHint > 0 -> "${heightHint}p"
            widthHint > 0 -> "${widthHint}w"
            else -> ext.uppercase(Locale.ROOT)
        }
        val mime = probe?.contentType?.takeIf { it.startsWith("video/") || it.startsWith("audio/") }
            ?: UrlAndFormatUtils.mimeTypeForExtension(ext)

        // Filter out suspiciously tiny non-media responses (e.g., 1KB HTML error page)
        if (probe != null && probe.contentType.startsWith("text/html", ignoreCase = true)) {
            return@withContext null
        }

        val format = MediaFormatOption(
            id = "direct_${ext}_${mediaUrl.hashCode()}",
            url = probe?.finalUrl ?: mediaUrl,
            container = ext.uppercase(Locale.ROOT),
            resolutionLabel = resLabel,
            mimeType = mime,
            fileSizeBytes = probe?.contentLength ?: -1L,
            isAudioOnly = isAudio,
            supportsResume = probe?.supportsResume ?: false,
            note = when {
                probe?.supportsResume == true -> "Direct download • Pause/Resume supported"
                probe != null -> "Direct download • Server does not advertise resume"
                else -> "Direct media link detected"
            },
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

    /**
     * Full analysis pipeline for a pasted URL or manual page scan.
     */
    suspend fun analyzeUrl(
        targetUrl: String,
        backendUrl: String,
        domCandidates: List<DetectedMedia> = emptyList(),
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

        // Case A: Direct media or manifest link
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

        // Case B: Optional self-hosted yt-dlp backend (if user configured one)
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

        // Case C: Local HTML inspection for direct/embedded video tags & JSON-LD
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
                    )?.let { inspected ->
                        merged[key] = inspected
                    }
                }
            }
        }

        val isSpa = isProtectedSpaPlatform(targetUrl)
        val resultList = merged.values.toList()
        ExtractionResult(
            pageUrl = targetUrl,
            candidates = resultList,
            statusMessage = when {
                resultList.isNotEmpty() -> "Found ${resultList.size} media candidate(s)."
                isSpa && cleanBackend.isEmpty() ->
                    "This site uses dynamic or protected streams that WebView cannot expose directly. Configure your optional self-hosted yt-dlp backend in Settings to analyze supported public links."
                isSpa ->
                    "No downloadable formats returned. Check that your self-hosted backend is running and supports this URL."
                else ->
                    "No downloadable media found. Try playing the video first, then tap Detect again."
            },
            isUnsupportedPlatform = isSpa && resultList.isEmpty(),
            needsBackendHint = isSpa && cleanBackend.isEmpty(),
        )
    }

    suspend fun fetchText(url: String, referer: String? = null, maxBytes: Int = 512_000): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .header("User-Agent", USER_AGENT)
                    .apply {
                        if (!referer.isNullOrBlank() && UrlAndFormatUtils.isSafeWebUrl(referer)) {
                            header("Referer", referer)
                        }
                    }
                    .build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val source = resp.body?.source() ?: return@withContext null
                    source.request(maxBytes.toLong())
                    val buffer = source.buffer
                    val readLen = minOf(buffer.size, maxBytes.toLong())
                    buffer.snapshot(readLen.toInt()).utf8()
                }
            }.getOrNull()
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

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36 KazisTube/1.0"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
