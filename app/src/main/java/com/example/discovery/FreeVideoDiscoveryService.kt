package com.example.discovery

import android.net.Uri
import com.example.media.MediaExtractorEngine
import com.example.util.UrlAndFormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Multi-source legitimate free video discovery service.
 *
 * Out-of-the-box (ZERO API key required):
 * - Internet Archive (public domain & Creative Commons films/videos)
 * - Wikimedia Commons (openly licensed videos)
 *
 * Optional free-tier API providers (only queried when the user adds a key in Settings):
 * - Pexels Videos API
 * - Pixabay Videos API
 * - YouTube Data API v3 (opened in official browser/embed, never claims direct download)
 */
class FreeVideoDiscoveryService(
    private val okHttpClient: OkHttpClient = MediaExtractorEngine.defaultHttpClient(),
) {
    private data class CacheEntry(val timestampMs: Long, val result: DiscoveryPageResult)
    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val cacheTtlMs = 5 * 60 * 1000L

    suspend fun searchVideos(
        query: String,
        category: DiscoveryCategory,
        page: Int,
        pexelsKey: String = "",
        pixabayKey: String = "",
        youtubeKey: String = "",
        forceRefresh: Boolean = false,
    ): DiscoveryPageResult = withContext(Dispatchers.IO) {
        val effectiveQuery = query.trim().ifBlank { category.searchTerms }
        val cacheKey = "${effectiveQuery.lowercase()}|$page|${pexelsKey.isNotBlank()}|${pixabayKey.isNotBlank()}|${youtubeKey.isNotBlank()}"
        if (!forceRefresh) {
            cache[cacheKey]?.takeIf { System.currentTimeMillis() - it.timestampMs < cacheTtlMs }?.let {
                return@withContext it.result
            }
        }

        val combined = mutableListOf<DiscoveredVideo>()
        val activeSources = mutableListOf<String>()
        var lastError: String? = null

        coroutineScope {
            val archiveJob = async { runCatching { fetchInternetArchive(effectiveQuery, page) } }
            val wikiJob = async { runCatching { fetchWikimediaCommons(effectiveQuery, page) } }
            val pexelsJob = if (pexelsKey.isNotBlank()) {
                async { runCatching { fetchPexels(effectiveQuery, page, pexelsKey.trim()) } }
            } else null
            val pixabayJob = if (pixabayKey.isNotBlank()) {
                async { runCatching { fetchPixabay(effectiveQuery, page, pixabayKey.trim()) } }
            } else null
            val youtubeJob = if (youtubeKey.isNotBlank()) {
                async { runCatching { fetchYouTube(effectiveQuery, youtubeKey.trim()) } }
            } else null

            archiveJob.await().onSuccess {
                if (it.isNotEmpty()) {
                    combined.addAll(it)
                    activeSources.add("Internet Archive")
                }
            }.onFailure { lastError = it.message }

            wikiJob.await().onSuccess {
                if (it.isNotEmpty()) {
                    combined.addAll(it)
                    activeSources.add("Wikimedia")
                }
            }.onFailure { if (lastError == null) lastError = it.message }

            pexelsJob?.await()?.onSuccess {
                if (it.isNotEmpty()) {
                    combined.addAll(it)
                    activeSources.add("Pexels")
                }
            }
            pixabayJob?.await()?.onSuccess {
                if (it.isNotEmpty()) {
                    combined.addAll(it)
                    activeSources.add("Pixabay")
                }
            }
            youtubeJob?.await()?.onSuccess {
                if (it.isNotEmpty()) {
                    combined.addAll(it)
                    activeSources.add("YouTube")
                }
            }
        }

        val deduped = combined.distinctBy { it.id }
        val result = DiscoveryPageResult(
            videos = deduped,
            hasMore = deduped.size >= 8,
            page = page,
            activeSources = activeSources,
            error = if (deduped.isEmpty()) lastError ?: "No free videos found for this query." else null,
        )
        if (deduped.isNotEmpty()) {
            cache[cacheKey] = CacheEntry(System.currentTimeMillis(), result)
        }
        result
    }

    /**
     * Resolves a direct downloadable MP4 URL for an Internet Archive item when permitted.
     */
    suspend fun resolveInternetArchiveMp4(identifier: String): String? = withContext(Dispatchers.IO) {
        val url = "https://archive.org/metadata/${Uri.encode(identifier)}"
        val raw = getString(url) ?: return@withContext null
        runCatching {
            val files = JSONObject(raw).optJSONArray("files") ?: return@withContext null
            for (i in 0 until files.length()) {
                val f = files.optJSONObject(i) ?: continue
                val name = f.optString("name")
                val format = f.optString("format")
                if (name.endsWith(".mp4", ignoreCase = true) || format.contains("MPEG4", ignoreCase = true)) {
                    return@withContext "https://archive.org/download/${Uri.encode(identifier)}/${Uri.encode(name)}"
                }
            }
            null
        }.getOrNull()
    }

    private fun fetchInternetArchive(query: String, page: Int): List<DiscoveredVideo> {
        val encoded = Uri.encode("($query) AND mediatype:movies")
        val url = "https://archive.org/advancedsearch.php?q=$encoded&fl[]=identifier&fl[]=title&fl[]=description&fl[]=creator&fl[]=licenseurl&rows=10&page=$page&output=json"
        val body = getString(url) ?: return emptyList()
        val docs = JSONObject(body).optJSONObject("response")?.optJSONArray("docs") ?: return emptyList()
        val list = mutableListOf<DiscoveredVideo>()
        for (i in 0 until docs.length()) {
            val obj = docs.optJSONObject(i) ?: continue
            val id = obj.optString("identifier").takeIf { it.isNotBlank() } ?: continue
            val title = obj.optString("title").ifBlank { id }
            val desc = obj.optString("description").take(180)
            val creator = obj.optString("creator").ifBlank { "Internet Archive contributor" }
            val license = obj.optString("licenseurl").ifBlank { "Public Domain / Archive.org Terms" }
            list.add(
                DiscoveredVideo(
                    id = "ia_$id",
                    title = title,
                    description = desc,
                    source = DiscoverySource.INTERNET_ARCHIVE,
                    thumbnailUrl = "https://archive.org/services/img/${Uri.encode(id)}",
                    watchUrl = "https://archive.org/details/${Uri.encode(id)}",
                    directMediaUrl = "", // Resolved lazily on click/download via metadata endpoint
                    author = creator,
                    licenseInfo = license,
                    isDirectlyDownloadable = true,
                )
            )
        }
        return list
    }

    private fun fetchWikimediaCommons(query: String, page: Int): List<DiscoveredVideo> {
        val offset = (page - 1).coerceAtLeast(0) * 10
        val encoded = Uri.encode("$query filetype:video")
        val url = "https://commons.wikimedia.org/w/api.php?action=query&format=json&generator=search&gsrnamespace=6&gsrsearch=$encoded&gsrlimit=10&gsroffset=$offset&prop=imageinfo&iiprop=url|size|mime|extmetadata&iiurlwidth=480"
        val body = getString(url) ?: return emptyList()
        val pages = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
        val list = mutableListOf<DiscoveredVideo>()
        val keys = pages.keys()
        while (keys.hasNext()) {
            val p = pages.optJSONObject(keys.next()) ?: continue
            val title = p.optString("title").removePrefix("File:").substringBeforeLast('.')
            val info = p.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            val mediaUrl = info.optString("url")
            val mime = info.optString("mime")
            if (!UrlAndFormatUtils.isSafeWebUrl(mediaUrl) || !mime.startsWith("video/")) continue
            val thumb = info.optString("thumburl").ifBlank { "" }
            val extMeta = info.optJSONObject("extmetadata")
            val license = extMeta?.optJSONObject("LicenseShortName")?.optString("value")
                .orEmpty().ifBlank { "Creative Commons / Wikimedia" }
            val desc = extMeta?.optJSONObject("ImageDescription")?.optString("value")
                .orEmpty().replace(Regex("<[^>]+>"), "").trim().take(180)
            list.add(
                DiscoveredVideo(
                    id = "wm_${p.optString("pageid")}",
                    title = title,
                    description = desc,
                    source = DiscoverySource.WIKIMEDIA,
                    thumbnailUrl = thumb,
                    watchUrl = info.optString("descriptionurl").ifBlank { mediaUrl },
                    directMediaUrl = mediaUrl,
                    durationSeconds = info.optDouble("duration", 0.0).takeIf { !it.isNaN() } ?: 0.0,
                    width = info.optInt("width", 0),
                    height = info.optInt("height", 0),
                    author = "Wikimedia Commons",
                    licenseInfo = license,
                    isDirectlyDownloadable = true,
                )
            )
        }
        return list
    }

    private fun fetchPexels(query: String, page: Int, apiKey: String): List<DiscoveredVideo> {
        val url = "https://api.pexels.com/videos/search?query=${Uri.encode(query)}&per_page=8&page=$page"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", apiKey)
            .header("User-Agent", MediaExtractorEngine.USER_AGENT)
            .build()
        val body = okHttpClient.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
            ?: return emptyList()
        val videos = JSONObject(body).optJSONArray("videos") ?: return emptyList()
        val list = mutableListOf<DiscoveredVideo>()
        for (i in 0 until videos.length()) {
            val v = videos.optJSONObject(i) ?: continue
            val files = v.optJSONArray("video_files")
            var bestUrl = ""
            var w = v.optInt("width", 0)
            var h = v.optInt("height", 0)
            if (files != null && files.length() > 0) {
                val chosen = (0 until files.length()).mapNotNull { files.optJSONObject(it) }
                    .firstOrNull { it.optString("quality") == "hd" } ?: files.optJSONObject(0)
                if (chosen != null) {
                    bestUrl = chosen.optString("link")
                    w = chosen.optInt("width", w)
                    h = chosen.optInt("height", h)
                }
            }
            val author = v.optJSONObject("user")?.optString("name").orEmpty().ifBlank { "Pexels Creator" }
            list.add(
                DiscoveredVideo(
                    id = "px_${v.optString("id")}",
                    title = "Pexels Video by $author",
                    description = "Free stock video via Pexels",
                    source = DiscoverySource.PEXELS,
                    thumbnailUrl = v.optString("image"),
                    watchUrl = v.optString("url"),
                    directMediaUrl = bestUrl,
                    durationSeconds = v.optDouble("duration", 0.0),
                    width = w,
                    height = h,
                    author = author,
                    licenseInfo = "Pexels License (Free)",
                    isDirectlyDownloadable = bestUrl.isNotBlank(),
                )
            )
        }
        return list
    }

    private fun fetchPixabay(query: String, page: Int, apiKey: String): List<DiscoveredVideo> {
        val url = "https://pixabay.com/api/videos/?key=${Uri.encode(apiKey)}&q=${Uri.encode(query)}&per_page=8&page=$page"
        val body = getString(url) ?: return emptyList()
        val hits = JSONObject(body).optJSONArray("hits") ?: return emptyList()
        val list = mutableListOf<DiscoveredVideo>()
        for (i in 0 until hits.length()) {
            val h = hits.optJSONObject(i) ?: continue
            val med = h.optJSONObject("videos")?.optJSONObject("medium")
                ?: h.optJSONObject("videos")?.optJSONObject("small")
            val mp4 = med?.optString("url").orEmpty()
            val tags = h.optString("tags").ifBlank { "Pixabay Video" }
            list.add(
                DiscoveredVideo(
                    id = "pb_${h.optString("id")}",
                    title = tags.replaceFirstChar { it.uppercase() },
                    description = "By ${h.optString("user", "Pixabay Creator")}",
                    source = DiscoverySource.PIXABAY,
                    thumbnailUrl = med?.optString("thumbnail").orEmpty(),
                    watchUrl = h.optString("pageURL"),
                    directMediaUrl = mp4,
                    durationSeconds = h.optDouble("duration", 0.0),
                    width = med?.optInt("width", 0) ?: 0,
                    height = med?.optInt("height", 0) ?: 0,
                    author = h.optString("user", "Pixabay Creator"),
                    licenseInfo = "Pixabay Content License",
                    isDirectlyDownloadable = mp4.isNotBlank(),
                )
            )
        }
        return list
    }

    private fun fetchYouTube(query: String, apiKey: String): List<DiscoveredVideo> {
        val url = "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&maxResults=8&q=${Uri.encode(query)}&key=${Uri.encode(apiKey)}"
        val body = getString(url) ?: return emptyList()
        val items = JSONObject(body).optJSONArray("items") ?: return emptyList()
        val list = mutableListOf<DiscoveredVideo>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val videoId = item.optJSONObject("id")?.optString("videoId").orEmpty()
            if (videoId.isBlank()) continue
            val snippet = item.optJSONObject("snippet") ?: continue
            val thumb = snippet.optJSONObject("thumbnails")?.optJSONObject("medium")?.optString("url").orEmpty()
            list.add(
                DiscoveredVideo(
                    id = "yt_$videoId",
                    title = snippet.optString("title"),
                    description = snippet.optString("description").take(160),
                    source = DiscoverySource.YOUTUBE,
                    thumbnailUrl = thumb,
                    watchUrl = "https://m.youtube.com/watch?v=$videoId",
                    directMediaUrl = "", // YouTube uses official player/browser; never falsely claim direct download
                    author = snippet.optString("channelTitle"),
                    licenseInfo = "YouTube Terms (Watch in Browser)",
                    isDirectlyDownloadable = false,
                )
            )
        }
        return list
    }

    private fun getString(url: String): String? {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", MediaExtractorEngine.USER_AGENT)
                .header("Accept", "application/json")
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }
}
