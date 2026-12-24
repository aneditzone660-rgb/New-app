package com.example.adult

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.URI
import java.util.UUID

data class AdultDirectorySite(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val category: String = "General",
    val addedAtMs: Long = System.currentTimeMillis(),
)

data class AdultHistoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val visitedAtMs: Long = System.currentTimeMillis(),
)

data class AdultBookmarkEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val category: String = "General",
    val addedAtMs: Long = System.currentTimeMillis(),
)

data class AdultIsolatedDownloadEntry(
    val fileName: String,
    val sizeBytes: Long,
    val modifiedAtMs: Long,
)

/**
 * Fully isolated, AES-256-GCM encrypted local store for Adult Mode.
 *
 * Isolation guarantees:
 * - Stored strictly under `filesDir/adult_isolated/` with `.nomedia` markers.
 * - Never writes to normal Room databases (`kazistube.db` / `kazistube_workspace.db`).
 * - Never indexed in Android MediaStore, Gallery, or public Downloads.
 * - Validates every URL to strict HTTPS and rejects dangerous schemes, local IPs,
 *   and known phishing/malware patterns.
 */
class AdultIsolatedStore(
    private val security: AdultModeSecurityManager,
) {
    private val rootDir: File get() = ensureSubDir(security.isolatedRootDir)
    val isolatedDownloadsDir: File get() = ensureSubDir(File(rootDir, "downloads"))
    val isolatedCacheDir: File get() = ensureSubDir(File(rootDir, "cache"))
    val isolatedTempDir: File get() = ensureSubDir(File(rootDir, "temp"))

    private val directoryFile: File get() = safeChild("directory.enc")
    private val bookmarksFile: File get() = safeChild("bookmarks.enc")
    private val historyFile: File get() = safeChild("history.enc")

    private fun ensureSubDir(dir: File): File {
        if (!dir.exists()) dir.mkdirs()
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        return dir
    }

    private fun safeChild(name: String): File {
        val base = rootDir.canonicalFile
        val target = File(base, name).canonicalFile
        if (!target.path.startsWith(base.path + File.separator)) {
            throw SecurityException("Invalid isolated storage path.")
        }
        return target
    }

    fun getDirectorySites(): List<AdultDirectorySite> {
        if (!security.isSessionValid()) return emptyList()
        return readEncryptedJsonArray(directoryFile).mapNotNull { obj ->
            val url = obj.optString("url")
            if (!isSafeDirectoryUrl(url)) return@mapNotNull null
            AdultDirectorySite(
                id = obj.optString("id", UUID.randomUUID().toString()),
                title = obj.optString("title", url),
                url = url,
                category = obj.optString("category", "General"),
                addedAtMs = obj.optLong("addedAt", 0L),
            )
        }
    }

    fun addDirectorySite(title: String, rawUrl: String, category: String = "General"): Result<AdultDirectorySite> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val normalized = normalizeHttpsUrl(rawUrl)
            ?: return Result.failure(IllegalArgumentException("Enter a valid public https:// URL. Local, insecure, and unsafe schemes are blocked."))
        if (isBlockedUnsafeHost(normalized)) {
            return Result.failure(SecurityException("This website was blocked by safety checks."))
        }
        val cleanTitle = title.trim().ifBlank { runCatching { URI(normalized).host.orEmpty() }.getOrDefault(normalized) }.take(80)
        val entry = AdultDirectorySite(title = cleanTitle, url = normalized, category = category.trim().ifBlank { "General" }.take(32))
        val updated = (getDirectorySites().filterNot { it.url.equals(normalized, ignoreCase = true) } + entry)
        return writeDirectory(updated).map { entry }
    }

    fun updateDirectorySite(
        id: String,
        title: String,
        rawUrl: String,
        category: String = "General",
    ): Result<AdultDirectorySite> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val normalized = normalizeHttpsUrl(rawUrl)
            ?: return Result.failure(IllegalArgumentException("Enter a valid public https:// URL. Local, insecure, and unsafe schemes are blocked."))
        if (isBlockedUnsafeHost(normalized)) {
            return Result.failure(SecurityException("This website was blocked by safety checks."))
        }
        val current = getDirectorySites()
        val existing = current.find { it.id == id }
            ?: return Result.failure(IllegalArgumentException("Directory entry not found."))
        val cleanTitle = title.trim().ifBlank { runCatching { URI(normalized).host.orEmpty() }.getOrDefault(normalized) }.take(80)
        val cleanCategory = category.trim().ifBlank { "General" }.take(32)
        val updatedEntry = existing.copy(
            title = cleanTitle,
            url = normalized,
            category = cleanCategory,
        )
        val updatedList = current
            .filterNot { it.id != id && it.url.equals(normalized, ignoreCase = true) }
            .map { if (it.id == id) updatedEntry else it }
        return writeDirectory(updatedList).map {
            security.touchSessionActivity()
            updatedEntry
        }
    }

    fun removeDirectorySite(id: String): Result<Unit> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val updated = getDirectorySites().filterNot { it.id == id }
        return writeDirectory(updated)
    }

    fun getHistory(): List<AdultHistoryEntry> {
        if (!security.isSessionValid()) return emptyList()
        return readEncryptedJsonArray(historyFile).mapNotNull { obj ->
            val url = obj.optString("url")
            if (!isSafeDirectoryUrl(url)) return@mapNotNull null
            AdultHistoryEntry(
                id = obj.optString("id", UUID.randomUUID().toString()),
                title = obj.optString("title", url),
                url = url,
                visitedAtMs = obj.optLong("visitedAt", 0L),
            )
        }.sortedByDescending { it.visitedAtMs }
    }

    fun recordHistory(title: String, url: String) {
        if (!security.isSessionValid()) return
        if (!isSafeDirectoryUrl(url)) return
        val existing = getHistory().filterNot { it.url.equals(url, ignoreCase = true) }
        val updated = (listOf(AdultHistoryEntry(title = title.ifBlank { url }.take(100), url = url)) + existing).take(100)
        runCatching { writeHistory(updated) }
    }

    fun clearHistory(): Result<Unit> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        return runCatching {
            if (historyFile.exists()) historyFile.delete()
            Unit
        }
    }

    fun getBookmarks(): List<AdultBookmarkEntry> {
        if (!security.isSessionValid()) return emptyList()
        return readEncryptedJsonArray(bookmarksFile).mapNotNull { obj ->
            val url = obj.optString("url")
            if (!isSafeDirectoryUrl(url)) return@mapNotNull null
            AdultBookmarkEntry(
                id = obj.optString("id", UUID.randomUUID().toString()),
                title = obj.optString("title", url),
                url = url,
                category = obj.optString("category", "General"),
                addedAtMs = obj.optLong("addedAt", 0L),
            )
        }.sortedByDescending { it.addedAtMs }
    }

    fun toggleBookmark(title: String, rawUrl: String, category: String = "General"): Result<Boolean> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val normalized = normalizeHttpsUrl(rawUrl)
            ?: return Result.failure(IllegalArgumentException("Only safe public HTTPS URLs can be bookmarked."))
        if (isBlockedUnsafeHost(normalized)) {
            return Result.failure(SecurityException("This website was blocked by safety checks."))
        }
        val current = getBookmarks()
        val existing = current.find { it.url.equals(normalized, ignoreCase = true) }
        return if (existing != null) {
            writeBookmarks(current.filterNot { it.id == existing.id }).map { false }
        } else {
            val cleanTitle = title.trim().ifBlank { runCatching { URI(normalized).host.orEmpty() }.getOrDefault(normalized) }.take(80)
            val entry = AdultBookmarkEntry(title = cleanTitle, url = normalized, category = category.trim().ifBlank { "General" }.take(32))
            writeBookmarks(listOf(entry) + current).map { true }
        }
    }

    fun removeBookmark(id: String): Result<Unit> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        return writeBookmarks(getBookmarks().filterNot { it.id == id })
    }

    fun getIsolatedDownloads(): List<AdultIsolatedDownloadEntry> {
        if (!security.isSessionValid()) return emptyList()
        return isolatedDownloadsDir.listFiles()
            ?.filter { it.isFile && it.name != ".nomedia" }
            ?.sortedByDescending { it.lastModified() }
            ?.map { AdultIsolatedDownloadEntry(it.name, it.length(), it.lastModified()) }
            .orEmpty()
    }

    fun deleteIsolatedDownload(fileName: String): Result<Unit> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val safeName = File(fileName).name
        if (safeName.isBlank() || safeName == ".nomedia") {
            return Result.failure(IllegalArgumentException("Invalid file name."))
        }
        val base = isolatedDownloadsDir.canonicalFile
        val target = File(base, safeName).canonicalFile
        if (!target.path.startsWith(base.path + File.separator)) {
            return Result.failure(SecurityException("Invalid isolated download path."))
        }
        return runCatching {
            if (target.exists()) target.delete()
            Unit
        }
    }

    fun clearIsolatedDownloads(): Result<Unit> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        return runCatching {
            isolatedDownloadsDir.listFiles()?.forEach { child ->
                if (child.name != ".nomedia") child.deleteRecursively()
            }
            Unit
        }
    }

    fun clearTempAndCache() {
        runCatching {
            listOf(isolatedCacheDir, isolatedTempDir).forEach { dir ->
                dir.listFiles()?.forEach { child ->
                    if (child.name != ".nomedia") child.deleteRecursively()
                }
            }
        }
    }

    fun getIsolatedStorageBytes(): Long {
        if (!security.isSessionValid()) return 0L
        return runCatching {
            rootDir.walkTopDown().filter { it.isFile && it.name != ".nomedia" }.sumOf { it.length() }
        }.getOrDefault(0L)
    }

    private fun writeDirectory(items: List<AdultDirectorySite>): Result<Unit> {
        val arr = JSONArray().apply {
            items.forEach {
                put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("url", it.url)
                        .put("category", it.category)
                        .put("addedAt", it.addedAtMs)
                )
            }
        }
        return writeEncryptedJsonArray(directoryFile, arr)
    }

    private fun writeHistory(items: List<AdultHistoryEntry>): Result<Unit> {
        val arr = JSONArray().apply {
            items.forEach {
                put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("url", it.url)
                        .put("visitedAt", it.visitedAtMs)
                )
            }
        }
        return writeEncryptedJsonArray(historyFile, arr)
    }

    private fun writeBookmarks(items: List<AdultBookmarkEntry>): Result<Unit> {
        val arr = JSONArray().apply {
            items.forEach {
                put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("url", it.url)
                        .put("category", it.category)
                        .put("addedAt", it.addedAtMs)
                )
            }
        }
        return writeEncryptedJsonArray(bookmarksFile, arr)
    }

    private fun readEncryptedJsonArray(file: File): List<JSONObject> {
        if (!file.exists() || file.length() == 0L) return emptyList()
        return runCatching {
            val plain = String(security.decryptBytes(file.readBytes()), Charsets.UTF_8)
            val arr = JSONArray(plain)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeEncryptedJsonArray(file: File, arr: JSONArray): Result<Unit> {
        return runCatching {
            val enc = security.encryptBytes(arr.toString().toByteArray(Charsets.UTF_8))
            file.writeBytes(enc)
        }
    }

    companion object {
        val CATEGORIES = listOf("General", "Wellness", "Education", "Streaming", "Forums", "Custom")

        private val BLOCKED_KEYWORDS = listOf(
            "phishing", "malware", "ransomware", "cp-", "csam", "childporn", "underage", "nonconsensual",
        )

        fun extractMonogram(title: String, url: String): String {
            val cleanedTitle = title.trim().filter { it.isLetterOrDigit() || it == ' ' }
            if (cleanedTitle.isNotBlank()) {
                val words = cleanedTitle.split(Regex("\\s+")).filter { it.isNotBlank() }
                if (words.size >= 2) return "${words[0].first()}${words[1].first()}".uppercase()
                return cleanedTitle.take(2).uppercase()
            }
            val host = runCatching { URI(url).host.orEmpty() }.getOrDefault("").removePrefix("www.")
            return host.take(2).uppercase().ifBlank { "18" }
        }

        fun normalizeHttpsUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val candidate = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            val host = uri.host?.lowercase()?.takeIf { it.contains('.') } ?: return null
            if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) return null
            // Reject raw private/loopback IPv4 literals
            if (host.matches(Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$"))) {
                val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return null
                if (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress) {
                    return null
                }
            }
            return uri.toASCIIString()
        }

        fun isSafeDirectoryUrl(url: String): Boolean {
            return normalizeHttpsUrl(url) != null && !isBlockedUnsafeHost(url)
        }

        fun isBlockedUnsafeHost(url: String): Boolean {
            val lower = url.lowercase()
            return BLOCKED_KEYWORDS.any { lower.contains(it) }
        }
    }
}
