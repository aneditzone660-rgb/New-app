package com.example.data.repository

import com.example.data.db.AppSettingsEntity
import com.example.data.db.BookmarkEntity
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadStatus
import com.example.data.db.HistoryEntity
import com.example.data.db.KazisTubeDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class KazisRepository(private val db: KazisTubeDatabase) {

    val allDownloads: Flow<List<DownloadEntity>> = db.downloadDao().observeAll()
    val activeDownloads: Flow<List<DownloadEntity>> = db.downloadDao().observeActive()
    val downloadHistory: Flow<List<DownloadEntity>> = db.downloadDao().observeHistory()
    val bookmarks: Flow<List<BookmarkEntity>> = db.bookmarkDao().observeAll()
    val history: Flow<List<HistoryEntity>> = db.historyDao().observeRecent()
    val settings: Flow<AppSettingsEntity> = db.settingsDao().observe().map { it ?: AppSettingsEntity() }

    suspend fun getSettings(): AppSettingsEntity = db.settingsDao().get() ?: AppSettingsEntity()

    suspend fun saveSettings(settings: AppSettingsEntity) {
        db.settingsDao().upsert(settings.copy(id = 1))
    }

    suspend fun getDownload(id: Long): DownloadEntity? = db.downloadDao().getById(id)

    suspend fun insertDownload(entity: DownloadEntity): Long = db.downloadDao().insert(entity)

    suspend fun updateDownloadProgress(
        id: Long,
        status: DownloadStatus,
        downloaded: Long,
        total: Long,
        speed: Long,
        eta: Long,
        segTotal: Int = 0,
        segDone: Int = 0,
        supportsResume: Boolean = false,
    ) = db.downloadDao().updateProgress(
        id = id,
        status = status.name,
        downloaded = downloaded,
        total = total,
        speed = speed,
        eta = eta,
        segTotal = segTotal,
        segDone = segDone,
        supportsResume = supportsResume,
    )

    suspend fun updateDownloadStatus(id: Long, status: DownloadStatus, error: String? = null) =
        db.downloadDao().updateStatus(id, status.name, error)

    suspend fun markDownloadCompleted(id: Long, filePath: String, contentUri: String, finalBytes: Long) =
        db.downloadDao().markCompleted(id, filePath, contentUri, finalBytes)

    suspend fun getQueuedDownloads(): List<DownloadEntity> = db.downloadDao().getQueued()

    suspend fun countDownloading(): Int = db.downloadDao().countDownloading()

    suspend fun pauseActiveOnStartup() = db.downloadDao().pauseAllActiveOnStartup()

    suspend fun deleteDownload(id: Long) = db.downloadDao().deleteById(id)

    suspend fun clearDownloadHistory() = db.downloadDao().clearHistory()

    suspend fun isBookmarked(url: String): Boolean = db.bookmarkDao().getByUrl(url) != null

    suspend fun toggleBookmark(title: String, url: String, faviconUrl: String = ""): Boolean {
        val existing = db.bookmarkDao().getByUrl(url)
        return if (existing != null) {
            db.bookmarkDao().delete(existing)
            false
        } else {
            db.bookmarkDao().insert(
                BookmarkEntity(
                    title = title.ifBlank { url },
                    url = url,
                    faviconUrl = faviconUrl,
                )
            )
            true
        }
    }

    suspend fun removeBookmark(entity: BookmarkEntity) = db.bookmarkDao().delete(entity)

    suspend fun clearBookmarks() = db.bookmarkDao().clearAll()

    suspend fun recordHistory(title: String, url: String) {
        if (url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) return
        db.historyDao().insert(
            HistoryEntity(
                title = title.ifBlank { url },
                url = url,
                visitedAt = System.currentTimeMillis(),
            )
        )
    }

    suspend fun deleteHistoryItem(id: Long) = db.historyDao().deleteById(id)

    suspend fun clearHistory() = db.historyDao().clearAll()
}
