package com.kazistube.adultmode.data

import com.kazistube.adultmode.security.AdultModeSecurityManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import java.util.UUID

/**
 * Completely isolated, AES-256-GCM encrypted repository for all Adult Mode data domains:
 * - Website directory & custom categories (`directory.enc`, `categories.enc`)
 * - Bookmarks (`bookmarks.enc`)
 * - Browsing history (`history.enc`)
 * - Module browser settings (`settings.enc`)
 * - Isolated downloads (`downloads/` with `.nomedia` — never indexed by Gallery/MediaStore)
 * - Ephemeral cache/temp (`cache/`, `temp/` with `.nomedia`)
 *
 * Zero records are written to normal KazisTube Room databases or MediaStore.
 */
class AdultIsolatedStore(
    private val security: AdultModeSecurityManager,
) {
    private val rootDir: File get() = ensureSubDir(security.isolatedRootDir)
    val isolatedDownloadsDir: File get() = ensureSubDir(File(rootDir, "downloads"))
    val isolatedCacheDir: File get() = ensureSubDir(File(rootDir, "cache"))
    val isolatedTempDir: File get() = ensureSubDir(File(rootDir, "temp"))

    private val directoryFile: File get() = safeChild("directory.enc")
    private val directorySeededFile: File get() = safeChild("directory_seeded.flag")
    private val categoriesFile: File get() = safeChild("categories.enc")
    private val bookmarksFile: File get() = safeChild("bookmarks.enc")
    private val historyFile: File get() = safeChild("history.enc")
    private val settingsFile: File get() = safeChild("settings.enc")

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

    private fun safeDownloadFile(fileName: String): File {
        val safeName = File(fileName).name
            .replace(Regex("[^a-zA-Z0-9._ -]"), "_")
            .trim()
            .take(120)
        if (safeName.isBlank() || safeName == ".nomedia" || safeName == "." || safeName == "..") {
            throw SecurityException("Invalid download file name.")
        }
        val base = isolatedDownloadsDir.canonicalFile
        val target = File(base, safeName).canonicalFile
        if (!target.path.startsWith(base.path + File.separator)) {
            throw SecurityException("Invalid isolated download path.")
        }
        return target
    }

    // ---- Categories ----
    fun getCategories(): List<String> {
        if (!security.isSessionValid()) return emptyList()
        val stored = readEncryptedJsonArray(categoriesFile).mapNotNull { it.optString("name").trim().takeIf(String::isNotBlank) }
        return (DEFAULT_CATEGORIES + stored).distinct()
    }

    fun addCategory(name: String): Result<String> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val clean = name.trim().take(32)
        if (clean.length < 2) return Result.failure(IllegalArgumentException("Category name must be at least 2 characters."))
        val current = getCategories()
        if (current.any { it.equals(clean, ignoreCase = true) }) {
            return Result.failure(IllegalArgumentException("Category already exists."))
        }
        val customOnly = (current.filterNot { d -> DEFAULT_CATEGORIES.any { it.equals(d, ignoreCase = true) } } + clean)
        val arr = JSONArray().apply { customOnly.forEach { put(JSONObject().put("name", it)) } }
        return writeEncryptedJsonArray(categoriesFile, arr).map { clean }
    }

    fun removeCategory(name: String): Result<Unit> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        if (DEFAULT_CATEGORIES.any { it.equals(name, ignoreCase = true) }) {
            return Result.failure(IllegalArgumentException("Built-in categories cannot be removed."))
        }
        val customOnly = getCategories()
            .filterNot { d -> DEFAULT_CATEGORIES.any { it.equals(d, ignoreCase = true) } }
            .filterNot { it.equals(name, ignoreCase = true) }
        val arr = JSONArray().apply { customOnly.forEach { put(JSONObject().put("name", it)) } }
        return writeEncryptedJsonArray(categoriesFile, arr)
    }

    // ---- Website Directory ----
    fun getDirectorySites(): List<AdultDirectorySite> {
        if (!security.isSessionValid()) return emptyList()
        return readEncryptedJsonArray(directoryFile).mapNotNull { obj ->
            val url = obj.optString("url")
            if (!isSafeDirectoryUrl(url)) return@mapNotNull null
            val rawLogo = obj.optString("logoUrl", "")
            val safeLogo = if (rawLogo.isNotBlank() && isSafeDirectoryUrl(rawLogo)) rawLogo else ""
            AdultDirectorySite(
                id = obj.optString("id", UUID.randomUUID().toString()),
                title = obj.optString("title", url),
                url = url,
                logoUrl = safeLogo,
                description = obj.optString("description", ""),
                category = obj.optString("category", "General"),
                enabled = obj.optBoolean("enabled", true),
                isFavorite = obj.optBoolean("isFavorite", false),
                addedAtMs = obj.optLong("addedAt", 0L),
            )
        }
    }

    fun addDirectorySite(
        title: String,
        rawUrl: String,
        category: String = "General",
        description: String = "",
        logoUrl: String = "",
        enabled: Boolean = true,
    ): Result<AdultDirectorySite> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val normalized = normalizeHttpsUrl(rawUrl)
            ?: return Result.failure(IllegalArgumentException("Enter a valid public https:// URL. Local, insecure, and unsafe schemes are blocked."))
        if (isBlockedUnsafeHost(normalized)) {
            return Result.failure(SecurityException("This website was blocked by safety checks."))
        }
        val safeLogo = validateOptionalLogoUrl(logoUrl)
            ?: return Result.failure(IllegalArgumentException("Logo URL must be blank or a valid public https:// URL."))
        val cleanTitle = title.trim().ifBlank { runCatching { URI(normalized).host.orEmpty() }.getOrDefault(normalized) }.take(80)
        val entry = AdultDirectorySite(
            title = cleanTitle,
            url = normalized,
            logoUrl = safeLogo,
            description = description.trim().take(200),
            category = category.trim().ifBlank { "General" }.take(32),
            enabled = enabled,
        )
        val updated = getDirectorySites().filterNot { it.url.equals(normalized, ignoreCase = true) } + entry
        return writeDirectory(updated).map {
            security.touchSessionActivity()
            entry
        }
    }

    fun updateDirectorySite(
        id: String,
        title: String,
        rawUrl: String,
        category: String = "General",
        description: String = "",
        logoUrl: String = "",
        enabled: Boolean = true,
    ): Result<AdultDirectorySite> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val normalized = normalizeHttpsUrl(rawUrl)
            ?: return Result.failure(IllegalArgumentException("Enter a valid public https:// URL. Local, insecure, and unsafe schemes are blocked."))
        if (isBlockedUnsafeHost(normalized)) {
            return Result.failure(SecurityException("This website was blocked by safety checks."))
        }
        val safeLogo = validateOptionalLogoUrl(logoUrl)
            ?: return Result.failure(IllegalArgumentException("Logo URL must be blank or a valid public https:// URL."))
        val current = getDirectorySites()
        val existing = current.find { it.id == id }
            ?: return Result.failure(IllegalArgumentException("Directory entry not found."))
        val cleanTitle = title.trim().ifBlank { runCatching { URI(normalized).host.orEmpty() }.getOrDefault(normalized) }.take(80)
        val updatedEntry = existing.copy(
            title = cleanTitle,
            url = normalized,
            logoUrl = safeLogo,
            description = description.trim().take(200),
            category = category.trim().ifBlank { "General" }.take(32),
            enabled = enabled,
        )
        val updatedList = current
            .filterNot { it.id != id && it.url.equals(normalized, ignoreCase = true) }
            .map { if (it.id == id) updatedEntry else it }
        return writeDirectory(updatedList).map {
            security.touchSessionActivity()
            updatedEntry
        }
    }

    fun setDirectorySiteEnabled(id: String, enabled: Boolean): Result<Unit> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val current = getDirectorySites()
        if (current.none { it.id == id }) return Result.failure(IllegalArgumentException("Directory entry not found."))
        return writeDirectory(current.map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    fun toggleDirectorySiteFavorite(id: String): Result<Boolean> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val current = getDirectorySites()
        val existing = current.find { it.id == id }
            ?: return Result.failure(IllegalArgumentException("Directory entry not found."))
        val nextFav = !existing.isFavorite
        return writeDirectory(current.map { if (it.id == id) it.copy(isFavorite = nextFav) else it }).map { nextFav }
    }

    fun removeDirectorySite(id: String): Result<Unit> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        return writeDirectory(getDirectorySites().filterNot { it.id == id })
    }

    /**
     * Seeds starter HTTPS shortcuts ONCE per fresh Adult Mode directory so user deletions
     * persist across app restarts and never automatically reappear.
     */
    fun seedDefaultShortcutsIfNeeded(): Boolean {
        if (!security.isSessionValid()) return false
        if (directorySeededFile.exists()) return false
        val existing = getDirectorySites()
        val seededList = if (existing.isEmpty()) {
            buildStarterShortcuts()
        } else {
            val existingUrls = existing.map { it.url.lowercase() }.toSet()
            existing + buildStarterShortcuts().filterNot { it.url.lowercase() in existingUrls }
        }
        val written = writeDirectory(seededList).isSuccess
        if (written) {
            runCatching { directorySeededFile.writeText("1", Charsets.UTF_8) }
        }
        return written
    }

    /**
     * Adds back any missing starter shortcuts without removing user-added shortcuts.
     */
    fun restoreDefaultShortcuts(): Result<Int> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val current = getDirectorySites()
        val existingUrls = current.map { it.url.lowercase() }.toSet()
        val missing = buildStarterShortcuts().filterNot { it.url.lowercase() in existingUrls }
        return writeDirectory(current + missing).map {
            runCatching { directorySeededFile.writeText("1", Charsets.UTF_8) }
            security.touchSessionActivity()
            missing.size
        }
    }

    private fun buildStarterShortcuts(): List<AdultDirectorySite> {
        val now = System.currentTimeMillis()
        return DEFAULT_SHORTCUT_TEMPLATES.mapIndexedNotNull { idx, tpl ->
            if (!isSafeDirectoryUrl(tpl.url)) return@mapIndexedNotNull null
            AdultDirectorySite(
                id = "starter_${tpl.key}",
                title = tpl.title,
                url = tpl.url,
                logoUrl = "",
                description = tpl.description,
                category = tpl.category,
                enabled = true,
                addedAtMs = now + idx,
            )
        }
    }

    // ---- Bookmarks ----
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

    fun clearBookmarks(): Result<Unit> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        return runCatching {
            if (bookmarksFile.exists()) bookmarksFile.delete()
            Unit
        }
    }

    // ---- Browsing History ----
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
        val updated = (listOf(AdultHistoryEntry(title = title.ifBlank { url }.take(100), url = url)) + existing).take(150)
        runCatching { writeHistory(updated) }
    }

    fun deleteHistoryEntry(id: String): Result<Unit> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        return writeHistory(getHistory().filterNot { it.id == id })
    }

    fun clearHistory(): Result<Unit> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        return runCatching {
            if (historyFile.exists()) historyFile.delete()
            Unit
        }
    }

    // ---- Module Settings ----
    fun getSettings(): AdultModeSettings {
        if (!security.isSessionValid()) return AdultModeSettings()
        if (!settingsFile.exists() || settingsFile.length() == 0L) return AdultModeSettings()
        return runCatching {
            val o = JSONObject(String(security.decryptBytes(settingsFile.readBytes()), Charsets.UTF_8))
            val searchBase = o.optString("searchBase", "https://duckduckgo.com/?q=")
            val safeSearchBase = if (normalizeHttpsUrl(searchBase.replace("{q}", "test").ifBlank { "" }) != null) {
                searchBase
            } else {
                "https://duckduckgo.com/?q="
            }
            AdultModeSettings(
                blockThirdPartyCookies = o.optBoolean("block3p", true),
                javaScriptEnabled = o.optBoolean("js", true),
                ownerManagementMode = o.optBoolean("ownerMode", false),
                searchEngineBaseUrl = safeSearchBase,
                safeBrowsingEnabled = o.optBoolean("safeBrowse", true),
            )
        }.getOrDefault(AdultModeSettings())
    }

    fun saveSettings(settings: AdultModeSettings): Result<Unit> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        return runCatching {
            val json = JSONObject()
                .put("block3p", settings.blockThirdPartyCookies)
                .put("js", settings.javaScriptEnabled)
                .put("ownerMode", settings.ownerManagementMode)
                .put("searchBase", settings.searchEngineBaseUrl)
                .put("safeBrowse", settings.safeBrowsingEnabled)
                .toString()
            settingsFile.writeBytes(security.encryptBytes(json.toByteArray(Charsets.UTF_8)))
        }
    }

    // ---- Isolated Downloads ----
    fun getIsolatedDownloads(): List<AdultIsolatedDownloadEntry> {
        if (!security.isSessionValid()) return emptyList()
        return isolatedDownloadsDir.listFiles()
            ?.filter { it.isFile && it.name != ".nomedia" }
            ?.sortedByDescending { it.lastModified() }
            ?.map { AdultIsolatedDownloadEntry(it.name, it.length(), it.lastModified(), guessMimeType(it.name)) }
            .orEmpty()
    }

    fun createIsolatedDownloadTarget(suggestedName: String): File {
        if (!security.isSessionValid()) throw SecurityException("Authentication required.")
        var target = safeDownloadFile(suggestedName)
        if (target.exists()) {
            val dot = target.name.lastIndexOf('.')
            val base = if (dot > 0) target.name.substring(0, dot) else target.name
            val ext = if (dot > 0) target.name.substring(dot) else ""
            target = safeDownloadFile("${base}_${System.currentTimeMillis()}$ext")
        }
        return target
    }

    fun exportIsolatedDownload(fileName: String, out: OutputStream): Result<Long> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        return runCatching {
            val target = safeDownloadFile(fileName)
            if (!target.exists()) error("File not found.")
            target.inputStream().use { input ->
                out.use { output -> input.copyTo(output, bufferSize = 32 * 1024) }
            }
        }
    }

    fun deleteIsolatedDownload(fileName: String): Result<Unit> {
        if (!security.isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        return runCatching {
            val target = safeDownloadFile(fileName)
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

    fun resolveInputToSafeHttpsUrl(rawInput: String, searchBaseUrl: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        val looksLikeUrl = trimmed.startsWith("https://", true) ||
            trimmed.startsWith("http://", true) ||
            (!trimmed.contains(' ') && trimmed.contains('.') && trimmed.length >= 4)
        return if (looksLikeUrl) {
            val normalized = normalizeHttpsUrl(trimmed) ?: return null
            if (isBlockedUnsafeHost(normalized)) null else normalized
        } else {
            val encoded = runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrElse { return null }
            val base = searchBaseUrl.ifBlank { "https://duckduckgo.com/?q=" }
            normalizeHttpsUrl("$base$encoded")
        }
    }

    private fun writeDirectory(items: List<AdultDirectorySite>): Result<Unit> {
        val arr = JSONArray().apply {
            items.forEach {
                put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("url", it.url)
                        .put("logoUrl", it.logoUrl)
                        .put("description", it.description)
                        .put("category", it.category)
                        .put("enabled", it.enabled)
                        .put("isFavorite", it.isFavorite)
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
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeBytes(enc)
            if (!tmp.renameTo(file)) {
                file.writeBytes(enc)
                tmp.delete()
            }
        }
    }

    private fun validateOptionalLogoUrl(raw: String): String? {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        val normalized = normalizeHttpsUrl(clean) ?: return null
        return if (isBlockedUnsafeHost(normalized)) null else normalized
    }

    private fun guessMimeType(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "pdf" -> "application/pdf"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        else -> "application/octet-stream"
    }

    companion object {
        val DEFAULT_CATEGORIES = listOf("Streaming", "Education", "Wellness", "Forums", "General", "Custom")

        data class StarterShortcutTemplate(
            val key: String,
            val title: String,
            val url: String,
            val category: String,
            val description: String,
        )

        /**
         * Safe, verified, official HTTPS starter shortcuts organized by category.
         * Does not bundle explicit/NSFW tube sites; users can privately add any
         * official HTTPS website to their encrypted directory at any time.
         */
        val DEFAULT_SHORTCUT_TEMPLATES: List<StarterShortcutTemplate> = listOf(
            // Streaming & Media
            StarterShortcutTemplate(
                key = "archive",
                title = "Internet Archive",
                url = "https://archive.org",
                category = "Streaming",
                description = "Digital library of films, audio, books & archives",
            ),
            StarterShortcutTemplate(
                key = "vimeo",
                title = "Vimeo",
                url = "https://vimeo.com",
                category = "Streaming",
                description = "Independent filmmakers, documentaries & video",
            ),
            StarterShortcutTemplate(
                key = "twitch",
                title = "Twitch",
                url = "https://www.twitch.tv",
                category = "Streaming",
                description = "Live streaming channels & creator communities",
            ),
            StarterShortcutTemplate(
                key = "newgrounds",
                title = "Newgrounds",
                url = "https://www.newgrounds.com",
                category = "Streaming",
                description = "Independent animation, art, audio & games",
            ),
            // Education
            StarterShortcutTemplate(
                key = "plannedparenthood",
                title = "Planned Parenthood",
                url = "https://www.plannedparenthood.org",
                category = "Education",
                description = "Sexual health & relationship education",
            ),
            StarterShortcutTemplate(
                key = "kinsey",
                title = "Kinsey Institute",
                url = "https://kinseyinstitute.org",
                category = "Education",
                description = "Academic research on sexuality & relationships",
            ),
            StarterShortcutTemplate(
                key = "scarleteen",
                title = "Scarleteen",
                url = "https://www.scarleteen.com",
                category = "Education",
                description = "Inclusive sex & relationship education guides",
            ),
            StarterShortcutTemplate(
                key = "nhs_sexual_health",
                title = "NHS Sexual Health",
                url = "https://www.nhs.uk/live-well/sexual-health/",
                category = "Education",
                description = "Public sexual health guidance & FAQs",
            ),
            // Wellness
            StarterShortcutTemplate(
                key = "who_sexual_health",
                title = "WHO Sexual Health",
                url = "https://www.who.int/health-topics/sexual-health",
                category = "Wellness",
                description = "World Health Organization wellness resources",
            ),
            StarterShortcutTemplate(
                key = "cdc_sexual_health",
                title = "CDC Sexual Health",
                url = "https://www.cdc.gov/sexual-health/",
                category = "Wellness",
                description = "Testing, prevention & reproductive health info",
            ),
            StarterShortcutTemplate(
                key = "bedsider",
                title = "Bedsider",
                url = "https://www.bedsider.org",
                category = "Wellness",
                description = "Evidence-based birth control & wellness guide",
            ),
            // Forums & Communities
            StarterShortcutTemplate(
                key = "reddit",
                title = "Reddit",
                url = "https://www.reddit.com",
                category = "Forums",
                description = "Topic forums and community discussions",
            ),
            StarterShortcutTemplate(
                key = "x",
                title = "X",
                url = "https://x.com",
                category = "Forums",
                description = "Real-time posts & public conversations",
            ),
            StarterShortcutTemplate(
                key = "bluesky",
                title = "Bluesky",
                url = "https://bsky.app",
                category = "Forums",
                description = "Open social feed & topic communities",
            ),
            // General
            StarterShortcutTemplate(
                key = "duckduckgo",
                title = "DuckDuckGo",
                url = "https://duckduckgo.com",
                category = "General",
                description = "Privacy-focused web search engine",
            ),
            StarterShortcutTemplate(
                key = "wikipedia",
                title = "Wikipedia",
                url = "https://www.wikipedia.org",
                category = "General",
                description = "Open multilingual reference encyclopedia",
            ),
        )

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

        fun formatBytes(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val kb = bytes / 1024.0
            val mb = kb / 1024.0
            val gb = mb / 1024.0
            return when {
                gb >= 1.0 -> String.format(java.util.Locale.US, "%.2f GB", gb)
                mb >= 1.0 -> String.format(java.util.Locale.US, "%.1f MB", mb)
                kb >= 1.0 -> String.format(java.util.Locale.US, "%.1f KB", kb)
                else -> "$bytes B"
            }
        }
    }
}
