package com.example.media

import com.example.model.MediaFormatOption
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
) {
    val httpRangeHeader: String?
        get() = if (rangeStart != null && rangeLength != null && rangeLength > 0L) {
            "bytes=$rangeStart-${rangeStart + rangeLength - 1L}"
        } else null
}

data class HlsMediaPlaylist(
    val segmentUrls: List<String>,
    val isEncrypted: Boolean,
    val isLive: Boolean,
    val totalDurationSeconds: Double,
    val initSegmentUrl: String? = null,
    val initSegmentRangeHeader: String? = null,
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

    /**
     * Resolves a relative playlist or media reference against its base URL safely.
     */
    fun resolveUrl(baseUrl: String, reference: String): String {
        val trimmed = reference.trim()
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            return trimmed
        }
        val base = baseUrl.toHttpUrlOrNull() ?: return trimmed
        return base.resolve(trimmed)?.toString() ?: trimmed
    }

    /**
     * Parses an HLS .m3u8 playlist (either master playlist with variants or single media playlist).
     */
    fun parseHlsPlaylist(manifestText: String, playlistUrl: String): ParsedHlsMaster {
        val lines = manifestText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.none { it.startsWith("#EXTM3U") }) {
            return ParsedHlsMaster(emptyList(), isEncrypted = false, isMaster = false)
        }

        val hasEncryption = lines.any { line ->
            line.startsWith("#EXT-X-KEY:") && !line.contains("METHOD=NONE", ignoreCase = true)
        }
        val isMaster = lines.any { it.startsWith("#EXT-X-STREAM-INF:") }

        if (!isMaster) {
            val media = parseHlsMediaPlaylist(manifestText, playlistUrl)
            val estSize = if (media.segmentUrls.isNotEmpty() && !media.isLive) -1L else -1L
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
                        fileSizeBytes = estSize,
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

        val formats = mutableListOf<MediaFormatOption>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val attrs = line.removePrefix("#EXT-X-STREAM-INF:")
                val bandwidth = Regex("BANDWIDTH=(\\d+)").find(attrs)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
                val resolution = Regex("RESOLUTION=(\\d+)x(\\d+)").find(attrs)?.let { match ->
                    "${match.groupValues[2]}p"
                } ?: "Auto"
                val codecs = Regex("CODECS=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1).orEmpty()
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
                    formats.add(
                        MediaFormatOption(
                            id = "hls_${resolution}_${bandwidth}_${resolved.hashCode()}",
                            url = resolved,
                            container = if (isAudioOnly) "M4A" else "TS",
                            resolutionLabel = if (isAudioOnly) "Audio" else resolution,
                            mimeType = if (isAudioOnly) "audio/mp4" else "video/mp2t",
                            bitrateBps = bandwidth,
                            isAudioOnly = isAudioOnly,
                            isHls = true,
                            supportsResume = false,
                            isDrmProtected = hasEncryption,
                            codecs = codecs,
                            note = buildString {
                                if (hasEncryption) append("Encrypted stream • unsupported")
                                else {
                                    if (bandwidth > 0) append("${bandwidth / 1000} kbps • ")
                                    append("HLS segments")
                                }
                            },
                        )
                    )
                }
            }
            i++
        }

        // Deduplicate by resolution + bitrate and sort highest quality first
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
     * Parses a media-level HLS playlist to extract ordered .ts/.m4s segment URLs.
     */
    fun parseHlsMediaPlaylist(manifestText: String, playlistUrl: String): HlsMediaPlaylist {
        val lines = manifestText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val segments = mutableListOf<HlsSegment>()
        var isEncrypted = false
        var hasEndList = false
        var duration = 0.0
        var initSegmentUrl: String? = null
        var initSegmentRangeHeader: String? = null

        var pendingRangeLength: Long? = null
        var pendingRangeStart: Long? = null
        var lastRangeEndByUrl = mutableMapOf<String, Long>()

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-KEY:") && !line.contains("METHOD=NONE", ignoreCase = true) -> {
                    isEncrypted = true
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)?.let { ref ->
                        initSegmentUrl = resolveUrl(playlistUrl, ref)
                    }
                    Regex("BYTERANGE=\"(\\d+)(?:@(\\d+))?\"").find(line)?.let { m ->
                        val len = m.groupValues[1].toLongOrNull()
                        val offset = m.groupValues.getOrNull(2)?.toLongOrNull() ?: 0L
                        if (len != null && len > 0L) {
                            initSegmentRangeHeader = "bytes=$offset-${offset + len - 1L}"
                        }
                    }
                }
                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    val spec = line.removePrefix("#EXT-X-BYTERANGE:").trim()
                    val len = spec.substringBefore('@').toLongOrNull()
                    val offset = if (spec.contains('@')) spec.substringAfter('@').toLongOrNull() else null
                    pendingRangeLength = len
                    pendingRangeStart = offset
                }
                line == "#EXT-X-ENDLIST" -> {
                    hasEndList = true
                }
                line.startsWith("#EXTINF:") -> {
                    val value = line.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull()
                    if (value != null && value > 0) duration += value
                }
                !line.startsWith("#") -> {
                    val resolved = resolveUrl(playlistUrl, line)
                    val len = pendingRangeLength
                    val start = if (len != null) {
                        val explicit = pendingRangeStart
                        val computed = explicit ?: (lastRangeEndByUrl[resolved] ?: 0L)
                        lastRangeEndByUrl[resolved] = computed + len
                        computed
                    } else null
                    segments.add(HlsSegment(url = resolved, rangeStart = start, rangeLength = len))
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
            initSegmentUrl = initSegmentUrl,
            initSegmentRangeHeader = initSegmentRangeHeader,
            segments = segments,
        )
    }

    /**
     * Parses an MPEG-DASH (.mpd) XML manifest to surface real track metadata and DRM flags.
     */
    fun parseDashManifest(xmlText: String, manifestUrl: String): ParsedDashManifest {
        val formats = mutableListOf<MediaFormatOption>()
        var drmDetected = false

        runCatching {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
            val parser = factory.newPullParser().apply { setInput(StringReader(xmlText)) }

            var currentMime = ""
            var currentBaseUrl = manifestUrl
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    val name = parser.name?.lowercase(Locale.ROOT).orEmpty()
                    when (name) {
                        "contentprotection" -> drmDetected = true
                        "baseurl" -> {
                            val text = runCatching { parser.nextText() }.getOrDefault("").trim()
                            if (text.isNotEmpty()) {
                                currentBaseUrl = resolveUrl(manifestUrl, text)
                            }
                        }
                        "adaptationset" -> {
                            currentMime = parser.getAttributeValue(null, "mimeType").orEmpty()
                        }
                        "representation" -> {
                            val mime = parser.getAttributeValue(null, "mimeType")
                                ?.takeIf { it.isNotBlank() } ?: currentMime
                            val width = parser.getAttributeValue(null, "width")?.toIntOrNull()
                            val height = parser.getAttributeValue(null, "height")?.toIntOrNull()
                            val bandwidth = parser.getAttributeValue(null, "bandwidth")?.toLongOrNull() ?: -1L
                            val codecs = parser.getAttributeValue(null, "codecs").orEmpty()
                            val isAudio = mime.startsWith("audio", ignoreCase = true)
                            val label = when {
                                isAudio -> "Audio"
                                height != null && height > 0 -> "${height}p"
                                width != null && width > 0 -> "${width}w"
                                else -> "DASH"
                            }
                            val container = when {
                                mime.contains("webm", true) -> "WebM"
                                isAudio -> "M4A"
                                else -> "MP4"
                            }
                            formats.add(
                                MediaFormatOption(
                                    id = "dash_${label}_${bandwidth}_${mime.hashCode()}",
                                    url = currentBaseUrl,
                                    container = container,
                                    resolutionLabel = label,
                                    mimeType = mime.ifBlank { "video/mp4" },
                                    bitrateBps = bandwidth,
                                    isAudioOnly = isAudio,
                                    isDash = true,
                                    requiresMuxing = true,
                                    isDrmProtected = drmDetected,
                                    codecs = codecs,
                                    note = if (drmDetected) {
                                        "DRM ContentProtection detected — blocked"
                                    } else {
                                        "DASH adaptive track (requires muxing via optional backend)"
                                    },
                                )
                            )
                        }
                    }
                }
                event = parser.next()
            }
        }

        val sorted = formats
            .map { if (drmDetected) it.copy(isDrmProtected = true, note = "DRM ContentProtection detected — blocked") else it }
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
                hits[key] = HtmlMediaHit(
                    url = resolved,
                    title = title.ifBlank { UrlAndFormatUtils.inferTitleFromUrl(resolved, pageTitle) },
                    thumbnailUrl = ogImage,
                    mimeType = mime,
                    resolutionLabel = res,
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
            val label = Regex("(?:label|data-quality)=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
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

    private fun parseHeight(label: String): Int {
        return Regex("(\\d+)").find(label)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }
}
