package com.example.media

import com.example.model.MediaFormatOption
import com.example.util.NetworkConnectivityHelper
import com.example.util.UrlAndFormatUtils
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.util.Locale

data class HlsSegment(
    val url: String,
    val rangeStart: Long? = null,
    val rangeLength: Long? = null,
    val initSegmentUrl: String? = null,
    val initSegmentRangeStart: Long? = null,
    val initSegmentRangeLength: Long? = null,
) {
    val httpRangeHeader: String?
        get() = if (rangeStart != null && rangeLength != null && rangeLength > 0L) {
            "bytes=$rangeStart-${rangeStart + rangeLength - 1L}"
        } else null

    val initSegmentRangeHeader: String?
        get() = if (initSegmentRangeStart != null && initSegmentRangeLength != null && initSegmentRangeLength > 0L) {
            "bytes=$initSegmentRangeStart-${initSegmentRangeStart + initSegmentRangeLength - 1L}"
        } else null
}

data class HlsMediaPlaylist(
    val segmentUrls: List<String>,
    val isEncrypted: Boolean,
    val isLive: Boolean,
    val totalDurationSeconds: Double,
    val initSegmentUrl: String? = null,
    val initSegmentRangeHeader: String? = null,
    val initSegmentRangeStart: Long? = null,
    val initSegmentRangeLength: Long? = null,
    val segments: List<HlsSegment> = segmentUrls.map { HlsSegment(it) },
)

data class ParsedHlsMaster(
    val formats: List<MediaFormatOption>,
    val isEncrypted: Boolean,
    val isMaster: Boolean,
)

data class ParsedDashManifest(
    val formats: List<MediaFormatOption>,
    val isDrmProtected: Boolean,
)

data class HtmlMediaHit(
    val url: String,
    val title: String,
    val thumbnailUrl: String,
    val mimeType: String,
    val resolutionLabel: String,
)

object ManifestParsers {

    private val RESOLUTION_TOKEN_REGEX = Regex(
        "(?:^|[\\s_\\-/\\[(])(144|240|360|480|720|1080|1440|2160|4320)p(?:$|[\\s_\\-/\\].&?=])",
        RegexOption.IGNORE_CASE,
    )
    private val UHD_4K_TOKEN_REGEX = Regex(
        "(?:^|[\\s_\\-/\\[(])(4k|uhd)(?:$|[\\s_\\-/\\].&?=])",
        RegexOption.IGNORE_CASE,
    )

    internal fun stripBom(text: String): String =
        if (text.startsWith('\uFEFF')) text.substring(1) else text

    /**
     * Resolves a relative playlist or media reference against its base URL safely.
     */
    fun resolveUrl(baseUrl: String, reference: String): String {
        val trimmed = reference.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            return trimmed
        }
        val base = baseUrl.trim().toHttpUrlOrNull() ?: return trimmed
        if (trimmed.startsWith("//")) {
            return "${base.scheme}:$trimmed".toHttpUrlOrNull()?.toString() ?: "${base.scheme}:$trimmed"
        }
        return base.resolve(trimmed)?.toString() ?: trimmed
    }

    /**
     * Extracts an explicit, genuine resolution token (e.g., "720p", "1080p", "4K")
     * declared in an HTML quality attribute or URL path/filename. Never invents resolutions.
     */
    fun detectExplicitResolutionFromText(text: String): String? {
        if (text.isBlank()) return null
        val normalized = text.substringBefore('#')
        RESOLUTION_TOKEN_REGEX.find(normalized)?.groupValues?.get(1)?.toIntOrNull()?.let { h ->
            return when (h) {
                2160 -> "4K"
                4320 -> "8K"
                else -> "${h}p"
            }
        }
        if (UHD_4K_TOKEN_REGEX.containsMatchIn(normalized)) return "4K"
        return null
    }

    /**
     * Strips trailing resolution suffixes so sibling MP4 variants (clip_360p.mp4, clip_720p.mp4,
     * clip_1080p.mp4) can be grouped under a single video card with genuine quality options.
     */
    fun normalizedQualityGroupKey(url: String, pageUrl: String): String {
        val cleanPath = url.substringBefore('?').substringBefore('#')
        val host = UrlAndFormatUtils.extractHost(url).lowercase(Locale.ROOT)
        val fileStem = cleanPath.substringAfterLast('/').substringBeforeLast('.')
        val strippedStem = fileStem
            .replace(Regex("[_\\-. ]?(144|240|360|480|720|1080|1440|2160|4320)p$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[_\\-. ]?(4k|uhd|hd|sd|low|med|medium|high)$", RegexOption.IGNORE_CASE), "")
            .trim()
            .lowercase(Locale.ROOT)
        val dir = cleanPath.substringBeforeLast('/').lowercase(Locale.ROOT)
            .replace(Regex("/(144|240|360|480|720|1080|1440|2160)p$", RegexOption.IGNORE_CASE), "")
        val pageKey = UrlAndFormatUtils.normalizeDedupeKey(pageUrl)
        return "$pageKey|$host|$dir/$strippedStem"
    }

    /**
     * Parses an HLS .m3u8 playlist (master playlist with video/audio variants or single media playlist).
     */
    fun parseHlsPlaylist(
        manifestText: String,
        playlistUrl: String,
        durationSeconds: Double? = null,
    ): ParsedHlsMaster {
        val cleanManifest = stripBom(manifestText)
        val lines = cleanManifest.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.none { it.startsWith("#EXTM3U") }) {
            return ParsedHlsMaster(emptyList(), isEncrypted = false, isMaster = false)
        }

        val hasEncryption = lines.any { line ->
            line.startsWith("#EXT-X-KEY:") && !line.contains("METHOD=NONE", ignoreCase = true)
        }
        val isMaster = lines.any { it.startsWith("#EXT-X-STREAM-INF:") }

        if (!isMaster) {
            val media = parseHlsMediaPlaylist(manifestText, playlistUrl)
            return ParsedHlsMaster(
                isEncrypted = hasEncryption || media.isEncrypted,
                isMaster = false,
                formats = listOf(
                    MediaFormatOption(
                        id = "hls_default_${playlistUrl.hashCode()}",
                        url = playlistUrl,
                        container = "TS",
                        resolutionLabel = if (media.isLive) "Live HLS" else "HLS Video",
                        mimeType = "video/mp2t",
                        fileSizeBytes = -1L,
                        isHls = true,
                        supportsResume = false,
                        isDrmProtected = hasEncryption || media.isEncrypted,
                        note = when {
                            hasEncryption || media.isEncrypted -> "Encrypted HLS stream — cannot download"
                            media.isLive -> "Live stream — finite VOD download only"
                            else -> "${media.segmentUrls.size} segments • saved as .ts"
                        },
                    )
                ),
            )
        }

        // Parse separate audio renditions (#EXT-X-MEDIA:TYPE=AUDIO)
        val audioGroupUrls = mutableMapOf<String, String>()
        val standaloneAudioFormats = mutableListOf<MediaFormatOption>()
        for (line in lines) {
            if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO", ignoreCase = true)) {
                val attrs = line.removePrefix("#EXT-X-MEDIA:")
                val groupId = Regex("GROUP-ID=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1).orEmpty()
                val uri = Regex("URI=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1).orEmpty()
                val name = Regex("NAME=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1).orEmpty()
                val lang = Regex("LANGUAGE=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1).orEmpty()
                val isDefault = Regex("DEFAULT=YES", RegexOption.IGNORE_CASE).containsMatchIn(attrs)
                if (uri.isNotBlank()) {
                    val resolvedAudio = resolveUrl(playlistUrl, uri)
                    if (groupId.isNotBlank() && (isDefault || !audioGroupUrls.containsKey(groupId))) {
                        audioGroupUrls[groupId] = resolvedAudio
                    }
                    standaloneAudioFormats.add(
                        MediaFormatOption(
                            id = "hls_audio_${groupId}_${resolvedAudio.hashCode()}",
                            url = resolvedAudio,
                            container = "M4A",
                            resolutionLabel = buildString {
                                append("Audio")
                                if (lang.isNotBlank()) append(" ($lang)")
                                else if (name.isNotBlank()) append(" ($name)")
                            },
                            mimeType = "audio/mp4",
                            isAudioOnly = true,
                            isHls = true,
                            isDrmProtected = hasEncryption,
                            note = if (hasEncryption) "Encrypted audio track" else "HLS audio track",
                        )
                    )
                }
            }
        }

        val formats = mutableListOf<MediaFormatOption>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = line.removePrefix("#EXT-X-STREAM-INF:")
                val bandwidth = Regex("BANDWIDTH=(\\d+)").find(attrs)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
                val avgBandwidth = Regex("AVERAGE-BANDWIDTH=(\\d+)").find(attrs)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
                val effectiveBitrate = if (avgBandwidth > 0L) avgBandwidth else bandwidth
                val resMatch = Regex("RESOLUTION=(\\d+)x(\\d+)").find(attrs)
                val resolution = if (resMatch != null) {
                    val w = resMatch.groupValues[1].toIntOrNull() ?: 0
                    val h = resMatch.groupValues[2].toIntOrNull() ?: 0
                    NetworkConnectivityHelper.formatResolutionLabel(w, h, "mp4")
                } else {
                    "Auto"
                }
                val codecs = Regex("CODECS=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1).orEmpty()
                val audioGroup = Regex("AUDIO=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1).orEmpty()
                val linkedAudioUrl = if (audioGroup.isNotBlank()) audioGroupUrls[audioGroup].orEmpty() else ""

                val nextUrlLine = lines.drop(i + 1).firstOrNull { !it.startsWith("#") }
                if (nextUrlLine != null) {
                    val resolved = resolveUrl(playlistUrl, nextUrlLine)
                    val isAudioOnly = codecs.isNotBlank() &&
                        !codecs.contains("avc", true) &&
                        !codecs.contains("hvc", true) &&
                        !codecs.contains("hev", true) &&
                        !codecs.contains("vp", true) &&
                        !codecs.contains("av01", true) &&
                        (codecs.contains("mp4a", true) || codecs.contains("opus", true))
                    val estimatedBytes = if (durationSeconds != null && durationSeconds > 0.0 && effectiveBitrate > 0L) {
                        ((effectiveBitrate / 8.0) * durationSeconds).toLong()
                    } else -1L
                    val hasSeparateAudio = !isAudioOnly && linkedAudioUrl.isNotBlank()

                    formats.add(
                        MediaFormatOption(
                            id = "hls_${resolution}_${effectiveBitrate}_${resolved.hashCode()}",
                            url = resolved,
                            container = if (isAudioOnly) "M4A" else "TS",
                            resolutionLabel = if (isAudioOnly) "Audio" else resolution,
                            mimeType = if (isAudioOnly) "audio/mp4" else "video/mp2t",
                            fileSizeBytes = estimatedBytes,
                            bitrateBps = effectiveBitrate,
                            isAudioOnly = isAudioOnly,
                            isHls = true,
                            requiresMuxing = hasSeparateAudio,
                            supportsResume = false,
                            isDrmProtected = hasEncryption,
                            codecs = codecs,
                            audioStreamUrl = if (hasSeparateAudio) linkedAudioUrl else "",
                            isEstimatedSize = estimatedBytes > 0L,
                            note = buildString {
                                when {
                                    hasEncryption -> append("Encrypted stream • unsupported")
                                    hasSeparateAudio -> append("Separate audio track in playlist • ")
                                }
                                if (!hasEncryption) {
                                    if (effectiveBitrate > 0) append("${effectiveBitrate / 1000} kbps • ")
                                    append("HLS segments")
                                }
                            },
                        )
                    )
                }
            }
            i++
        }

        formats.addAll(standaloneAudioFormats)

        // Deduplicate by resolution + bitrate + audio flag and sort highest quality first
        val distinct = formats
            .distinctBy { "${it.resolutionLabel}_${it.bitrateBps}_${it.isAudioOnly}" }
            .sortedWith(
                compareBy<MediaFormatOption> { it.isAudioOnly }
                    .thenByDescending { parseHeight(it.resolutionLabel) }
                    .thenByDescending { it.bitrateBps }
            )
        return ParsedHlsMaster(distinct, isEncrypted = hasEncryption, isMaster = true)
    }

    /**
     * Parses a media-level HLS playlist to extract ordered .ts/.m4s segment URLs and byte ranges.
     */
    fun parseHlsMediaPlaylist(manifestText: String, playlistUrl: String): HlsMediaPlaylist {
        val cleanManifest = stripBom(manifestText)
        val lines = cleanManifest.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val segments = mutableListOf<HlsSegment>()
        var isEncrypted = false
        var hasEndList = false
        var duration = 0.0
        var firstInitSegmentUrl: String? = null
        var firstInitSegmentRangeStart: Long? = null
        var firstInitSegmentRangeLength: Long? = null
        var firstInitSegmentRangeHeader: String? = null

        var currentInitUrl: String? = null
        var currentInitRangeStart: Long? = null
        var currentInitRangeLength: Long? = null

        var pendingRangeLength: Long? = null
        var pendingRangeStart: Long? = null
        val lastRangeEndByUrl = mutableMapOf<String, Long>()

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-KEY:") && !line.contains("METHOD=NONE", ignoreCase = true) -> {
                    isEncrypted = true
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val uriRef = Regex("URI\\s*=\\s*[\"']([^\"']+)[\"']").find(line)?.groupValues?.get(1)
                    if (!uriRef.isNullOrBlank()) {
                        currentInitUrl = resolveUrl(playlistUrl, uriRef)
                        currentInitRangeStart = null
                        currentInitRangeLength = null
                    }
                    Regex("BYTERANGE\\s*=\\s*[\"']?(\\d+)(?:@(\\d+))?[\"']?").find(line)?.let { m ->
                        val len = m.groupValues[1].toLongOrNull()
                        val offset = m.groupValues.getOrNull(2)?.toLongOrNull() ?: 0L
                        if (len != null && len > 0L && offset >= 0L) {
                            currentInitRangeStart = offset
                            currentInitRangeLength = len
                        }
                    }
                    if (firstInitSegmentUrl == null && currentInitUrl != null) {
                        firstInitSegmentUrl = currentInitUrl
                        firstInitSegmentRangeStart = currentInitRangeStart
                        firstInitSegmentRangeLength = currentInitRangeLength
                        if (currentInitRangeStart != null && currentInitRangeLength != null) {
                            firstInitSegmentRangeHeader =
                                "bytes=$currentInitRangeStart-${currentInitRangeStart + currentInitRangeLength - 1L}"
                        }
                    }
                }
                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    val spec = line.removePrefix("#EXT-X-BYTERANGE:").trim()
                    val len = spec.substringBefore('@').trim().toLongOrNull()
                    val offset = if (spec.contains('@')) spec.substringAfter('@').trim().toLongOrNull() else null
                    if (len != null && len > 0L && (offset == null || offset >= 0L)) {
                        pendingRangeLength = len
                        pendingRangeStart = offset
                    } else {
                        pendingRangeLength = null
                        pendingRangeStart = null
                    }
                }
                line == "#EXT-X-ENDLIST" -> {
                    hasEndList = true
                }
                line.startsWith("#EXTINF:") -> {
                    val value = line.removePrefix("#EXTINF:").substringBefore(',').trim().toDoubleOrNull()
                    if (value != null && value > 0) duration += value
                }
                !line.startsWith("#") -> {
                    val resolved = resolveUrl(playlistUrl, line)
                    if (resolved.isNotBlank()) {
                        val len = pendingRangeLength
                        val start = if (len != null && len > 0L) {
                            val explicit = pendingRangeStart
                            val computed = explicit ?: (lastRangeEndByUrl[resolved] ?: 0L)
                            lastRangeEndByUrl[resolved] = computed + len
                            computed
                        } else null
                        segments.add(
                            HlsSegment(
                                url = resolved,
                                rangeStart = start,
                                rangeLength = len,
                                initSegmentUrl = currentInitUrl,
                                initSegmentRangeStart = currentInitRangeStart,
                                initSegmentRangeLength = currentInitRangeLength,
                            )
                        )
                    }
                    pendingRangeLength = null
                    pendingRangeStart = null
                }
            }
        }

        return HlsMediaPlaylist(
            segmentUrls = segments.map { it.url },
            isEncrypted = isEncrypted,
            isLive = !hasEndList && segments.isNotEmpty(),
            totalDurationSeconds = duration,
            initSegmentUrl = firstInitSegmentUrl,
            initSegmentRangeHeader = firstInitSegmentRangeHeader,
            initSegmentRangeStart = firstInitSegmentRangeStart,
            initSegmentRangeLength = firstInitSegmentRangeLength,
            segments = segments,
        )
    }

    /**
     * Parses an MPEG-DASH (.mpd) XML manifest with properly scoped BaseURLs per
     * Period/AdaptationSet/Representation, pairs compatible MP4 video+audio direct URLs
     * for on-device MediaMuxer merging, and strictly blocks DRM ContentProtection.
     */
    fun parseDashManifest(xmlText: String, manifestUrl: String): ParsedDashManifest {
        val rawReps = mutableListOf<MediaFormatOption>()
        var drmDetected = false

        val cleanXml = stripBom(xmlText).trimStart()
        runCatching {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
            val parser = factory.newPullParser().apply { setInput(StringReader(cleanXml)) }

            var mpdBaseUrl = manifestUrl
            var periodBaseUrl = manifestUrl
            var adaptationBaseUrl = manifestUrl
            var repBaseUrl = manifestUrl
            var currentMime = ""
            var currentScope = "mpd"
            var inRep = false
            var pendingRep: MediaFormatOption? = null
            var hasSegmentTemplate = false

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name?.lowercase(Locale.ROOT).orEmpty()
                        when (name) {
                            "contentprotection" -> drmDetected = true
                            "segmenttemplate", "segmentlist" -> hasSegmentTemplate = true
                            "period" -> {
                                periodBaseUrl = mpdBaseUrl
                                adaptationBaseUrl = periodBaseUrl
                                currentScope = "period"
                            }
                            "adaptationset" -> {
                                currentMime = parser.getAttributeValue(null, "mimeType").orEmpty()
                                adaptationBaseUrl = periodBaseUrl
                                currentScope = "adaptation"
                            }
                            "representation" -> {
                                inRep = true
                                repBaseUrl = adaptationBaseUrl
                                currentScope = "rep"
                                val mime = parser.getAttributeValue(null, "mimeType")
                                    ?.takeIf { it.isNotBlank() } ?: currentMime
                                val width = parser.getAttributeValue(null, "width")?.toIntOrNull() ?: 0
                                val height = parser.getAttributeValue(null, "height")?.toIntOrNull() ?: 0
                                val bandwidth = parser.getAttributeValue(null, "bandwidth")?.toLongOrNull() ?: -1L
                                val codecs = parser.getAttributeValue(null, "codecs").orEmpty()
                                val isAudio = mime.startsWith("audio", ignoreCase = true)
                                val label = if (isAudio) {
                                    "Audio"
                                } else {
                                    NetworkConnectivityHelper.formatResolutionLabel(width, height, "DASH")
                                }
                                val container = when {
                                    mime.contains("webm", true) -> "WebM"
                                    isAudio -> "M4A"
                                    else -> "MP4"
                                }
                                pendingRep = MediaFormatOption(
                                    id = "dash_${label}_${bandwidth}_${mime.hashCode()}",
                                    url = repBaseUrl,
                                    container = container,
                                    resolutionLabel = label,
                                    mimeType = mime.ifBlank { if (isAudio) "audio/mp4" else "video/mp4" },
                                    bitrateBps = bandwidth,
                                    isAudioOnly = isAudio,
                                    isDash = true,
                                    requiresMuxing = !isAudio,
                                    isDrmProtected = drmDetected,
                                    codecs = codecs,
                                )
                            }
                            "baseurl" -> {
                                val text = runCatching { parser.nextText() }.getOrDefault("").trim()
                                if (text.isNotEmpty()) {
                                    when (currentScope) {
                                        "rep" -> {
                                            val resolved = resolveUrl(adaptationBaseUrl, text)
                                            repBaseUrl = resolved
                                            pendingRep = pendingRep?.copy(url = resolved)
                                        }
                                        "adaptation" -> adaptationBaseUrl = resolveUrl(periodBaseUrl, text)
                                        "period" -> {
                                            periodBaseUrl = resolveUrl(mpdBaseUrl, text)
                                            adaptationBaseUrl = periodBaseUrl
                                        }
                                        else -> {
                                            mpdBaseUrl = resolveUrl(manifestUrl, text)
                                            periodBaseUrl = mpdBaseUrl
                                            adaptationBaseUrl = mpdBaseUrl
                                        }
                                    }
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val name = parser.name?.lowercase(Locale.ROOT).orEmpty()
                        when (name) {
                            "representation" -> {
                                pendingRep?.let { rawReps.add(it) }
                                pendingRep = null
                                inRep = false
                                currentScope = "adaptation"
                            }
                            "adaptationset" -> {
                                currentMime = ""
                                currentScope = "period"
                            }
                            "period" -> currentScope = "mpd"
                        }
                    }
                }
                event = parser.next()
            }

            // Pair best direct MP4/M4A audio representation with video-only MP4 representations
            // so Android's built-in MediaMuxer can merge them locally (0 extra APK size).
            if (!drmDetected && !hasSegmentTemplate) {
                val bestAudio = rawReps
                    .filter { it.isAudioOnly && it.url != manifestUrl && it.mimeType.contains("mp4", true) }
                    .maxByOrNull { it.bitrateBps }
                if (bestAudio != null) {
                    for (idx in rawReps.indices) {
                        val rep = rawReps[idx]
                        if (!rep.isAudioOnly && rep.url != manifestUrl && rep.mimeType.contains("mp4", true)) {
                            rawReps[idx] = rep.copy(
                                audioStreamUrl = bestAudio.url,
                                isDash = false, // Direct BaseURL MP4 + M4A pair supported by MediaStreamMerger
                                requiresMuxing = true,
                                note = "MP4 video + M4A audio (merged on-device)",
                            )
                        }
                    }
                }
            }
        }

        val sorted = rawReps
            .map { opt ->
                when {
                    drmDetected -> opt.copy(
                        isDrmProtected = true,
                        note = "DRM ContentProtection detected — blocked",
                    )
                    opt.audioStreamUrl.isNotBlank() -> opt
                    opt.isAudioOnly -> opt.copy(note = opt.note.ifBlank { "DASH audio track" })
                    else -> opt.copy(
                        note = opt.note.ifBlank { "DASH adaptive track (requires muxing via optional backend)" },
                    )
                }
            }
            .distinctBy { "${it.resolutionLabel}_${it.bitrateBps}_${it.isAudioOnly}" }
            .sortedWith(
                compareBy<MediaFormatOption> { it.isAudioOnly }
                    .thenByDescending { parseHeight(it.resolutionLabel) }
                    .thenByDescending { it.bitrateBps }
            )

        return ParsedDashManifest(sorted, isDrmProtected = drmDetected)
    }

    /**
     * Extracts accessible direct media references from fetched HTML (og:video, <video>, JSON-LD).
     */
    fun parseHtmlMedia(html: String, pageUrl: String): List<HtmlMediaHit> {
        val hits = LinkedHashMap<String, HtmlMediaHit>()
        val pageTitle = Regex("<title[^>]*>([^<]+)</title>", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.trim()
            .orEmpty()
        val ogImage = Regex(
            "<meta[^>]+(?:property|name)=[\"']og:image[\"'][^>]+content=[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE,
        ).find(html)?.groupValues?.get(1)?.let { resolveUrl(pageUrl, it) }.orEmpty()

        fun addCandidate(rawUrl: String, title: String, mime: String = "", res: String = "") {
            val resolved = resolveUrl(pageUrl, rawUrl.replace("&amp;", "&"))
            if (!UrlAndFormatUtils.isSafeWebUrl(resolved) || UrlAndFormatUtils.isIgnoredAssetUrl(resolved)) return
            val key = UrlAndFormatUtils.normalizeDedupeKey(resolved)
            if (!hits.containsKey(key)) {
                val inferredRes = res.ifBlank { detectExplicitResolutionFromText(resolved).orEmpty() }
                hits[key] = HtmlMediaHit(
                    url = resolved,
                    title = title.ifBlank { UrlAndFormatUtils.inferTitleFromUrl(resolved, pageTitle) },
                    thumbnailUrl = ogImage,
                    mimeType = mime,
                    resolutionLabel = inferredRes,
                )
            }
        }

        // OpenGraph / Twitter meta video tags
        val metaVideoRegex = Regex(
            "<meta[^>]+(?:property|name)=[\"'](?:og:video(?::secure_url|:url)?|twitter:player:stream)[\"'][^>]+content=[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE,
        )
        metaVideoRegex.findAll(html).forEach { match ->
            val candidate = match.groupValues[1]
            if (UrlAndFormatUtils.isCandidateMediaUrl(resolveUrl(pageUrl, candidate))) {
                addCandidate(candidate, pageTitle)
            }
        }

        // <video src="...">, <source src="...">, <audio src="...">
        val tagSrcRegex = Regex(
            "<(?:video|source|audio)[^>]+src=[\"']([^\"']+)[\"'][^>]*>",
            RegexOption.IGNORE_CASE,
        )
        tagSrcRegex.findAll(html).forEach { match ->
            val tag = match.value
            val src = match.groupValues[1]
            val mime = Regex("type=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                .find(tag)?.groupValues?.get(1).orEmpty()
            val label = Regex("(?:label|data-quality|data-res|data-resolution)=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                .find(tag)?.groupValues?.get(1).orEmpty()
            addCandidate(src, pageTitle, mime, label)
        }

        // JSON-LD VideoObject contentUrl
        val ldJsonRegex = Regex(
            "<script[^>]+type=[\"']application/ld\\+json[\"'][^>]*>(.*?)</script>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        ldJsonRegex.findAll(html).forEach { match ->
            val raw = match.groupValues[1].trim()
            runCatching {
                when {
                    raw.startsWith("{") -> parseJsonLdObject(JSONObject(raw), pageUrl, ::addCandidate)
                    raw.startsWith("[") -> {
                        val arr = JSONArray(raw)
                        for (idx in 0 until arr.length()) {
                            arr.optJSONObject(idx)?.let { parseJsonLdObject(it, pageUrl, ::addCandidate) }
                        }
                    }
                }
            }
        }

        // Direct .mp4 / .webm / .m3u8 URLs embedded in script strings
        val rawMediaRegex = Regex(
            "https?:\\\\?/\\\\?/[^\"'\\s<>]+\\.(?:mp4|webm|m3u8|mpd|mp3|m4a)(?:\\?[^\"'\\s<>]*)?",
            RegexOption.IGNORE_CASE,
        )
        rawMediaRegex.findAll(html).take(25).forEach { match ->
            val unescaped = match.value.replace("\\/", "/")
            if (UrlAndFormatUtils.isCandidateMediaUrl(unescaped)) {
                addCandidate(unescaped, pageTitle)
            }
        }

        return hits.values.toList()
    }

    private fun parseJsonLdObject(
        obj: JSONObject,
        pageUrl: String,
        onHit: (url: String, title: String, mime: String, res: String) -> Unit,
    ) {
        val type = obj.optString("@type")
        if (type.contains("VideoObject", ignoreCase = true) || type.contains("AudioObject", ignoreCase = true)) {
            val contentUrl = obj.optString("contentUrl")
            val name = obj.optString("name")
            if (contentUrl.isNotBlank() && UrlAndFormatUtils.isCandidateMediaUrl(resolveUrl(pageUrl, contentUrl))) {
                onHit(contentUrl, name, obj.optString("encodingFormat"), "")
            }
        }
        val graph = obj.optJSONArray("@graph") ?: return
        for (i in 0 until graph.length()) {
            graph.optJSONObject(i)?.let { parseJsonLdObject(it, pageUrl, onHit) }
        }
    }

    internal fun parseHeight(label: String): Int {
        val lower = label.lowercase(Locale.ROOT)
        return when {
            lower == "8k" -> 4320
            lower == "4k" -> 2160
            else -> Regex("(\\d+)").find(label)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        }
    }
}
