package com.example.media

import com.example.model.DetectedMedia
import com.example.model.DetectionSource
import com.example.model.MediaFormatOption
import com.example.model.MediaKind
import com.example.util.UrlAndFormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Optional client for a user-supplied, self-hosted yt-dlp backend server.
 * KazisTube NEVER connects to any hardcoded third-party extraction service
 * or requires any paid API key.
 *
 * See /backend/server.py and /backend/README.md for deployment instructions.
 */
class SelfHostedExtractorClient(
    baseClient: OkHttpClient = OkHttpClient(),
) {
    private val client: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun checkHealth(baseUrl: String): Result<String> = withContext(Dispatchers.IO) {
        val clean = baseUrl.trim().trimEnd('/')
        if (!UrlAndFormatUtils.isSafeWebUrl(clean)) {
            return@withContext Result.failure(IllegalArgumentException("Enter a valid http:// or https:// backend URL."))
        }
        runCatching {
            val req = Request.Builder().url("$clean/health").get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Backend returned HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(body) }.getOrNull()
                val version = json?.optString("yt_dlp_version").orEmpty()
                if (version.isNotBlank()) "Connected (yt-dlp $version)" else "Connected"
            }
        }
    }

    suspend fun extract(baseUrl: String, targetPageUrl: String): Result<List<DetectedMedia>> =
        withContext(Dispatchers.IO) {
            val clean = baseUrl.trim().trimEnd('/')
            if (!UrlAndFormatUtils.isSafeWebUrl(clean)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid self-hosted backend URL."))
            }
            if (!UrlAndFormatUtils.isSafeWebUrl(targetPageUrl)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid webpage URL."))
            }

            runCatching {
                val payload = JSONObject().put("url", targetPageUrl).toString()
                val req = Request.Builder()
                    .url("$clean/extract")
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()

                client.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val msg = runCatching { JSONObject(raw).optString("detail") }
                            .getOrDefault("").ifBlank { "Extractor returned HTTP ${resp.code}" }
                        throw IOException(msg)
                    }
                    parseExtractResponse(raw, targetPageUrl)
                }
            }
        }

    internal fun parseExtractResponse(rawJson: String, pageUrl: String): List<DetectedMedia> {
        val root = JSONObject(rawJson)
        val title = root.optString("title").ifBlank { UrlAndFormatUtils.inferTitleFromUrl(pageUrl) }
        val thumbnail = root.optString("thumbnail")
        val duration = root.optDouble("duration").takeIf { !it.isNaN() && it > 0 }
        val formatsArray = root.optJSONArray("formats") ?: return emptyList()

        val formats = mutableListOf<MediaFormatOption>()
        for (i in 0 until formatsArray.length()) {
            val f = formatsArray.optJSONObject(i) ?: continue
            val url = f.optString("url")
            if (!UrlAndFormatUtils.isSafeWebUrl(url)) continue
            val ext = f.optString("ext", "mp4").uppercase()
            val height = f.optInt("height", 0)
            val isAudioOnly = f.optBoolean("is_audio_only", false)
            val resolution = when {
                isAudioOnly -> f.optString("format_note").ifBlank { "Audio" }
                height > 0 -> "${height}p"
                else -> f.optString("format_note").ifBlank { "Auto" }
            }
            val size = f.optLong("filesize", -1L).takeIf { it > 0 } ?: -1L
            val bitrate = f.optDouble("tbr", -1.0).takeIf { !it.isNaN() && it > 0 }
                ?.let { (it * 1000).toLong() } ?: -1L
            val isHls = ext.equals("M3U8", true) || url.contains(".m3u8", true)
            val mime = f.optString("mime_type").ifBlank {
                UrlAndFormatUtils.mimeTypeForExtension(ext.lowercase())
            }
            formats.add(
                MediaFormatOption(
                    id = f.optString("format_id", "ext_$i"),
                    url = url,
                    container = if (isHls) "TS" else ext,
                    resolutionLabel = resolution,
                    mimeType = mime,
                    fileSizeBytes = size,
                    bitrateBps = bitrate,
                    isAudioOnly = isAudioOnly,
                    isHls = isHls,
                    requiresMuxing = f.optBoolean("requires_muxing", false),
                    supportsResume = !isHls,
                    codecs = f.optString("codecs"),
                    note = f.optString("format_note"),
                )
            )
        }

        if (formats.isEmpty()) return emptyList()
        return listOf(
            DetectedMedia(
                id = "ytdlp_${UrlAndFormatUtils.normalizeDedupeKey(pageUrl).hashCode()}",
                title = title,
                sourcePageUrl = pageUrl,
                primaryUrl = formats.first().url,
                thumbnailUrl = thumbnail,
                kind = if (formats.all { it.isAudioOnly }) MediaKind.AUDIO else MediaKind.VIDEO,
                source = DetectionSource.SELF_HOSTED_YTDLP,
                durationSeconds = duration,
                formats = formats,
                note = "Extracted via your self-hosted yt-dlp backend",
            )
        )
    }
}
