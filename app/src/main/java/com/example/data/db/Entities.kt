package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED,
}

enum class SearchEngine(val label: String, val queryPrefix: String, val homeUrl: String) {
    GOOGLE("Google", "https://www.google.com/search?q=", "https://www.google.com"),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=", "https://duckduckgo.com"),
    BING("Bing", "https://www.bing.com/search?q=", "https://www.bing.com"),
}

enum class DownloadLocation(val label: String, val description: String) {
    PUBLIC_DOWNLOADS("Downloads/KazisTube", "Visible in Gallery & File Manager"),
    APP_PRIVATE("App Private Storage", "Stored privately inside KazisTube"),
    SAF_TREE("Custom Folder (SAF)", "User-chosen folder via Storage Access Framework"),
}

enum class VaultCategory(val label: String) {
    PHOTO("Photos"),
    VIDEO("Videos"),
    AUDIO("Audio"),
    DOCUMENT("Documents"),
    OTHER("Files"),
}

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val sourcePageUrl: String,
    val mediaUrl: String,
    val fileName: String,
    val filePath: String = "",
    val contentUri: String = "",
    val formatLabel: String,
    val resolutionLabel: String,
    val mimeType: String,
    val thumbnailUrl: String = "",
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val status: String = DownloadStatus.QUEUED.name,
    val supportsResume: Boolean = false,
    val isHls: Boolean = false,
    val hlsSegmentCount: Int = 0,
    val hlsCompletedSegments: Int = 0,
    val errorMessage: String? = null,
    val downloadLocation: String = DownloadLocation.PUBLIC_DOWNLOADS.name,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    // v2 columns for reliable HTTP 403 recovery & diagnostics
    val lastHttpCode: Int = 0,
    val retryCount: Int = 0,
    val extractionMeta: String = "",
) {
    val statusEnum: DownloadStatus
        get() = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.FAILED)

    val locationEnum: DownloadLocation
        get() = runCatching { DownloadLocation.valueOf(downloadLocation) }
            .getOrDefault(DownloadLocation.PUBLIC_DOWNLOADS)

    val progressFraction: Float
        get() = when {
            statusEnum == DownloadStatus.COMPLETED -> 1f
            isHls && hlsSegmentCount > 0 ->
                (hlsCompletedSegments.toFloat() / hlsSegmentCount.toFloat()).coerceIn(0f, 1f)
            totalBytes > 0 -> (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val faviconUrl: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "history")
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val visitedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val homeUrl: String = "https://www.google.com",
    val searchEngine: String = SearchEngine.GOOGLE.name,
    val themeMode: String = "DARK",
    val wifiOnly: Boolean = false,
    val autoDetectMedia: Boolean = true,
    val desktopModeDefault: Boolean = false,
    val maxConcurrentDownloads: Int = 2,
    val defaultDownloadLocation: String = DownloadLocation.PUBLIC_DOWNLOADS.name,
    val extractorBackendUrl: String = "",
    // v2 settings
    val autoLockTimeoutSec: Int = 60,
    val biometricEnabled: Boolean = false,
    val defaultTreeUri: String = "",
    val gallerySortMode: String = "NEWEST",
    val pexelsApiKeyEnc: String = "",
    val pixabayApiKeyEnc: String = "",
    val youtubeApiKeyEnc: String = "",
    // v3 settings (bilingual UI & optional remote update check URL)
    val appLanguage: String = "EN",
    val adminServerUrl: String = "",
) {
    val searchEngineEnum: SearchEngine
        get() = runCatching { SearchEngine.valueOf(searchEngine) }.getOrDefault(SearchEngine.GOOGLE)

    val defaultLocationEnum: DownloadLocation
        get() = runCatching { DownloadLocation.valueOf(defaultDownloadLocation) }
            .getOrDefault(DownloadLocation.PUBLIC_DOWNLOADS)
}

