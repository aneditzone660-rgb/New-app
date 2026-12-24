package com.example.util

import android.net.Uri
import com.example.data.db.SearchEngine
import java.util.Locale
import kotlin.math.roundToInt

object UrlAndFormatUtils {

    private val VIDEO_EXTENSIONS = setOf("mp4", "webm", "m4v", "mov", "mkv", "3gp", "ogv")
    private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")
    private val STREAM_EXTENSIONS = setOf("m3u8", "mpd")
    private val IGNORED_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "svg", "ico", "bmp", "avif",
        "css", "js", "mjs", "json", "xml", "woff", "woff2", "ttf", "otf",
        "eot", "html", "htm", "php", "txt", "pdf", "zip",
    )

    fun isSafeWebUrl(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val trimmed = raw.trim()
        if (trimmed.length > 4096) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        val host = uri.host
        return (scheme == "http" || scheme == "https") && !host.isNullOrBlank()
    }

    /**
     * Converts user input from address bar into either a valid web URL or search query URL.
     */
    fun resolveInputToUrl(input: String, engine: SearchEngine): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return engine.homeUrl
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            return trimmed
        }
        val looksLikeDomain = !trimmed.contains(" ") &&
            (trimmed.contains(".") || trimmed.startsWith("localhost", true))
        return if (looksLikeDomain) {
            "https://$trimmed"
        } else {
            engine.queryPrefix + Uri.encode(trimmed)
        }
    }

    fun extractHost(url: String): String {
        return runCatching { Uri.parse(url).host.orEmpty().removePrefix("www.") }
            .getOrDefault("")
    }

    fun extractExtension(url: String): String {
        val clean = url.substringBefore('?').substringBefore('#')
        val lastSegment = clean.substringAfterLast('/')
        if (!lastSegment.contains('.')) return ""
        return lastSegment.substringAfterLast('.').lowercase(Locale.ROOT)
    }

    private val AD_HOST_KEYWORDS = listOf(
        "doubleclick.net", "googlesyndication", "googleadservices", "google-analytics.com",
        "googletagmanager.com", "amazon-adsystem", "adservice.google", "imasdk.googleapis.com",
        "exoclick", "trafficjunky", "juicyads", "popads", "popcash", "propellerads",
        "taboola", "outbrain", "mgid.com", "revcontent", "adnxs.com", "pubmatic.com",
        "rubiconproject.com", "criteo.com", "scorecardresearch.com", "moatads.com",
        "advertising.com", "adroll.com", "serving-sys.com", "innovid.com", "teads.tv",
        "smartadserver.com", "openx.net", "spotxchange.com", "springserve.com",
    )

    private val AD_PATH_KEYWORDS = listOf(
        "/ads/", "/ad/", "/advert", "/preroll", "/midroll", "/postroll",
        "/vast/", "/vpaid", "/adserver", "/adunit", "/sponsored",
        "pagead/", "ima3", "/tracking", "/telemetry", "/analytics",
        "/beacon", "/pixel", "promo_loop", "banner_video",
    )

    fun isAdOrTrackingUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        if (AD_HOST_KEYWORDS.any { lower.contains(it) }) return true
        if (AD_PATH_KEYWORDS.any { lower.contains(it) }) return true
        // Common query flags indicating ad creatives
        if (lower.contains("ad_type=") || lower.contains("ad_break=") ||
            lower.contains("vast=") || lower.contains("is_ad=1") ||
            lower.contains("adtag=")
        ) return true
        return false
    }

    fun isIgnoredAssetUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        val ext = extractExtension(lower)
        if (ext in IGNORED_EXTENSIONS) return true
        if (lower.contains("/favicon") ||
            lower.startsWith("data:") ||
            lower.startsWith("blob:")
        ) return true
        return isAdOrTrackingUrl(lower)
    }

    fun isVideoUrl(url: String): Boolean = extractExtension(url) in VIDEO_EXTENSIONS

    fun isAudioUrl(url: String): Boolean = extractExtension(url) in AUDIO_EXTENSIONS

    fun isHlsUrl(url: String): Boolean {
        val ext = extractExtension(url)
        return ext == "m3u8" || url.contains(".m3u8", ignoreCase = true)
    }

    fun isDashUrl(url: String): Boolean {
        val ext = extractExtension(url)
        return ext == "mpd" || url.contains(".mpd", ignoreCase = true)
    }

    fun isCandidateMediaUrl(url: String): Boolean {
        if (!isSafeWebUrl(url) || isIgnoredAssetUrl(url)) return false
        val ext = extractExtension(url)
        return ext in VIDEO_EXTENSIONS || ext in AUDIO_EXTENSIONS || ext in STREAM_EXTENSIONS ||
            url.contains(".m3u8", ignoreCase = true) ||
            url.contains(".mpd", ignoreCase = true) ||
            url.contains("mime=video", ignoreCase = true) ||
            url.contains("mime=audio", ignoreCase = true)
    }

    fun normalizeDedupeKey(url: String): String {
        val uri = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return url.trim()
        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        val path = uri.path.orEmpty()
        return "$scheme://$host$path"
    }

    fun sanitizeFileName(rawTitle: String, extension: String): String {
        val cleaned = rawTitle
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]+"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
            .take(80)
            .ifBlank { "kazistube_media_${System.currentTimeMillis() / 1000}" }
        val ext = extension.trim().trimStart('.').lowercase(Locale.ROOT).ifBlank { "mp4" }
        return if (cleaned.lowercase(Locale.ROOT).endsWith(".$ext")) {
            cleaned
        } else {
            "$cleaned.$ext"
        }
    }

    fun inferTitleFromUrl(url: String, pageTitle: String? = null): String {
        val cleanPage = pageTitle?.trim()?.takeIf {
            it.isNotBlank() && !it.startsWith("http", ignoreCase = true) && it.length > 2
        }
        val cleanPath = url.substringBefore('?').substringBefore('#')
        val segment = cleanPath.substringAfterLast('/').substringBeforeLast('.')
        val decoded = runCatching { Uri.decode(segment) }.getOrDefault(segment)
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
        return when {
            !cleanPage.isNullOrBlank() -> cleanPage
            decoded.length >= 3 && decoded.lowercase(Locale.ROOT) !in setOf("index", "playlist", "master", "video", "media") ->
                decoded.replaceFirstChar { it.uppercase(Locale.ROOT) }
            else -> "${extractHost(url).ifBlank { "Web" }} Video"
        }
    }

    fun mimeTypeForExtension(ext: String): String = when (ext.lowercase(Locale.ROOT).trimStart('.')) {
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "mkv" -> "video/x-matroska"
        "3gp" -> "video/3gpp"
        "ts" -> "video/mp2t"
        "m3u8" -> "application/vnd.apple.mpegurl"
        "mpd" -> "application/dash+xml"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg", "opus" -> "audio/ogg"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        else -> "application/octet-stream"
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 KB/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatEta(seconds: Long): String {
        if (seconds < 0L) return "--"
        if (seconds < 60L) return "${seconds}s"
        val min = seconds / 60L
        val sec = seconds % 60L
        if (min < 60L) return "${min}m ${sec}s"
        val hrs = min / 60L
        return "${hrs}h ${min % 60L}m"
    }

    fun formatDuration(seconds: Double?): String? {
        if (seconds == null || seconds <= 0) return null
        val total = seconds.roundToInt()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    fun extractFirstUrlFromText(text: String): String? {
        val regex = Regex("https?://[^\\s<>\"']+", RegexOption.IGNORE_CASE)
        return regex.find(text)?.value?.trimEnd('.', ',', ')', ']')
    }
}
