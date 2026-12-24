package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.db.AppSettingsEntity
import com.example.data.db.BookmarkEntity
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadStatus
import com.example.data.db.GalleryAlbumEntity
import com.example.data.db.GalleryAlbumItemEntity
import com.example.data.db.GalleryFavoriteEntity
import com.example.data.db.HistoryEntity
import com.example.data.db.KazisTubeDatabase
import com.example.data.db.KazisWorkspaceDatabase
import com.example.data.db.RecentlyWatchedEntity
import com.example.data.db.SavedFolderEntity
import com.example.data.db.VaultItemEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class KazisRepository(
    private val db: KazisTubeDatabase,
    private val workspaceDb: KazisWorkspaceDatabase,
) {

    val allDownloads: Flow<List<DownloadEntity>> = db.downloadDao().observeAll()
    val activeDownloads: Flow<List<DownloadEntity>> = db.downloadDao().observeActive()
    val downloadHistory: Flow<List<DownloadEntity>> = db.downloadDao().observeHistory()
    val bookmarks: Flow<List<BookmarkEntity>> = db.bookmarkDao().observeAll()
    val history: Flow<List<HistoryEntity>> = db.historyDao().observeRecent()
    val settings: Flow<AppSettingsEntity> = db.settingsDao().observe().map { it ?: AppSettingsEntity() }
    val galleryAlbums: Flow<List<GalleryAlbumEntity>> = workspaceDb.workspaceDao().observeAlbums()
    val galleryAlbumItems: Flow<List<GalleryAlbumItemEntity>> = workspaceDb.workspaceDao().observeAllAlbumItems()
    val galleryFavoriteUris: Flow<List<String>> = workspaceDb.workspaceDao().observeFavoriteUris()
    val recentlyWatched: Flow<List<RecentlyWatchedEntity>> = workspaceDb.workspaceDao().observeRecentlyWatched()
    val vaultItems: Flow<List<VaultItemEntity>> = workspaceDb.workspaceDao().observeVaultItems()
    val vaultTotalSizeBytes: Flow<Long> = workspaceDb.workspaceDao().observeVaultTotalSizeBytes()
    val savedFolders: Flow<List<SavedFolderEntity>> = workspaceDb.workspaceDao().observeSavedFolders()

    suspend fun getSettings(): AppSettingsEntity = db.settingsDao().get() ?: AppSettingsEntity()

    suspend fun saveSettings(settings: AppSettingsEntity) {
        db.settingsDao().upsert(settings.copy(id = 1))
    }

    suspend fun getDownload(id: Long): DownloadEntity? = db.downloadDao().getById(id)

    suspend fun findDuplicateDownload(url: String, pageUrl: String, resolution: String, format: String): DownloadEntity? {
        return db.downloadDao().findDuplicateByUrl(url)
            ?: db.downloadDao().findActiveDuplicate(pageUrl, resolution, format)
    }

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

    suspend fun updateDownloadStatus(
        id: Long,
        status: DownloadStatus,
        error: String? = null,
        httpCode: Int = 0,
    ) = db.downloadDao().updateStatus(id, status.name, error, httpCode)

    suspend fun refreshDownloadMediaUrl(id: Long, newUrl: String) =
        db.downloadDao().refreshMediaUrl(id, newUrl)

    suspend fun markDownloadCompleted(
        id: Long,
        filePath: String,
        contentUri: String,
        finalBytes: Long,
        fileName: String,
        mimeType: String,
        formatLabel: String,
    ) = db.downloadDao().markCompleted(id, filePath, contentUri, finalBytes, fileName, mimeType, formatLabel)

    suspend fun getQueuedDownloads(): List<DownloadEntity> = db.downloadDao().getQueued()

    suspend fun pauseActiveOnStartup() = db.downloadDao().pauseAllActiveOnStartup()

    suspend fun deleteDownload(id: Long) = db.downloadDao().deleteById(id)

    suspend fun clearDownloadHistory() = db.downloadDao().clearHistory()

    suspend fun toggleBookmark(title: String, url: String, faviconUrl: String = ""): Boolean {
        val existing = db.bookmarkDao().getByUrl(url)
        return if (existing != null) {
            db.bookmarkDao().delete(existing)
            false
        } else {
            db.bookmarkDao().insert(BookmarkEntity(title = title.ifBlank { url }, url = url, faviconUrl = faviconUrl))
            true
        }
    }

    suspend fun removeBookmark(entity: BookmarkEntity) = db.bookmarkDao().delete(entity)

    suspend fun recordHistory(title: String, url: String) {
        if (url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) return
        db.historyDao().insert(HistoryEntity(title = title.ifBlank { url }, url = url))
    }

    suspend fun deleteHistoryItem(id: Long) = db.historyDao().deleteById(id)
    suspend fun clearHistory() = db.historyDao().clearAll()

    // Gallery albums & favorites
    suspend fun createAlbum(name: String): Long =
        workspaceDb.workspaceDao().insertAlbum(GalleryAlbumEntity(name = name.trim()))

    suspend fun renameAlbum(albumId: Long, name: String) =
        workspaceDb.workspaceDao().renameAlbum(albumId, name.trim())

    suspend fun deleteAlbum(albumId: Long) = workspaceDb.workspaceDao().deleteAlbum(albumId)

    suspend fun addItemToAlbum(albumId: Long, mediaUri: String) =
        workspaceDb.workspaceDao().addItemToAlbum(GalleryAlbumItemEntity(albumId = albumId, mediaUri = mediaUri))

    suspend fun removeItemFromAlbum(albumId: Long, mediaUri: String) =
        workspaceDb.workspaceDao().removeItemFromAlbum(albumId, mediaUri)

    suspend fun setFavorite(mediaUri: String, favorite: Boolean) {
        if (favorite) workspaceDb.workspaceDao().addFavorite(GalleryFavoriteEntity(mediaUri))
        else workspaceDb.workspaceDao().removeFavorite(mediaUri)
    }

    // Recently watched discovery videos
    suspend fun recordRecentlyWatched(item: RecentlyWatchedEntity) =
        workspaceDb.workspaceDao().upsertRecentlyWatched(item.copy(watchedAt = System.currentTimeMillis()))

    suspend fun clearRecentlyWatched() = workspaceDb.workspaceDao().clearRecentlyWatched()

    // Private Store metadata
    suspend fun insertVaultItem(item: VaultItemEntity): Long = workspaceDb.workspaceDao().insertVaultItem(item)
    suspend fun insertAndVerifyVaultItem(item: VaultItemEntity): VaultItemEntity? = workspaceDb.withTransaction {
        val rowId = workspaceDb.workspaceDao().insertVaultItem(item)
        if (rowId <= 0L) null else workspaceDb.workspaceDao().getVaultItemById(rowId)
    }
    suspend fun getVaultItem(id: Long): VaultItemEntity? = workspaceDb.workspaceDao().getVaultItemById(id)
    suspend fun renameVaultItem(id: Long, newName: String) = workspaceDb.workspaceDao().renameVaultItem(id, newName.trim())
    suspend fun deleteVaultItem(id: Long) = workspaceDb.workspaceDao().deleteVaultItemById(id)

    // Saved SAF Folders
    suspend fun addSavedFolder(treeUri: String, displayName: String) =
        workspaceDb.workspaceDao().insertSavedFolder(SavedFolderEntity(treeUri = treeUri, displayName = displayName))

    suspend fun removeSavedFolder(treeUri: String) = workspaceDb.workspaceDao().deleteSavedFolder(treeUri)
}
