package com.example.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED', 'DOWNLOADING', 'PAUSED') ORDER BY createdAt DESC")
    fun observeActive(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED') ORDER BY updatedAt DESC")
    fun observeHistory(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE mediaUrl = :url AND status IN ('QUEUED', 'DOWNLOADING', 'PAUSED', 'COMPLETED') LIMIT 1")
    suspend fun findDuplicateByUrl(url: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE sourcePageUrl = :pageUrl AND resolutionLabel = :resolution AND formatLabel = :format AND status IN ('QUEUED', 'DOWNLOADING', 'PAUSED') LIMIT 1")
    suspend fun findActiveDuplicate(pageUrl: String, resolution: String, format: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status = 'QUEUED' ORDER BY createdAt ASC")
    suspend fun getQueued(): List<DownloadEntity>

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'DOWNLOADING'")
    suspend fun countDownloading(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadEntity): Long

    @Update
    suspend fun update(entity: DownloadEntity)

    @Query(
        "UPDATE downloads SET status = :status, downloadedBytes = :downloaded, totalBytes = :total, " +
            "speedBytesPerSec = :speed, etaSeconds = :eta, hlsSegmentCount = :segTotal, " +
            "hlsCompletedSegments = :segDone, supportsResume = :supportsResume, " +
            "updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateProgress(
        id: Long,
        status: String,
        downloaded: Long,
        total: Long,
        speed: Long,
        eta: Long,
        segTotal: Int,
        segDone: Int,
        supportsResume: Boolean,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query(
        "UPDATE downloads SET status = :status, errorMessage = :error, lastHttpCode = :httpCode, " +
            "speedBytesPerSec = 0, etaSeconds = -1, updatedAt = :updatedAt WHERE id = :id"
    )
    suspend fun updateStatus(
        id: Long,
        status: String,
        error: String? = null,
        httpCode: Int = 0,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE downloads SET mediaUrl = :newUrl, retryCount = retryCount + 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun refreshMediaUrl(id: Long, newUrl: String, updatedAt: Long = System.currentTimeMillis())

    @Query(
        "UPDATE downloads SET status = 'COMPLETED', filePath = :filePath, contentUri = :contentUri, " +
            "fileName = :fileName, mimeType = :mimeType, formatLabel = :formatLabel, " +
            "downloadedBytes = :finalBytes, totalBytes = :finalBytes, speedBytesPerSec = 0, etaSeconds = 0, " +
            "errorMessage = NULL, lastHttpCode = 200, completedAt = :now, updatedAt = :now WHERE id = :id"
    )
    suspend fun markCompleted(
        id: Long,
        filePath: String,
        contentUri: String,
        finalBytes: Long,
        fileName: String,
        mimeType: String,
        formatLabel: String,
        now: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE downloads SET status = 'PAUSED', speedBytesPerSec = 0, etaSeconds = -1 WHERE status = 'DOWNLOADING'")
    suspend fun pauseAllActiveOnStartup()

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM downloads WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED')")
    suspend fun clearHistory()
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE url = :url LIMIT 1")
    suspend fun getByUrl(url: String): BookmarkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: BookmarkEntity): Long

    @Delete
    suspend fun delete(entity: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE url = :url")
    suspend fun deleteByUrl(url: String)

    @Query("DELETE FROM bookmarks")
    suspend fun clearAll()
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY visitedAt DESC LIMIT 250")
    fun observeRecent(): Flow<List<HistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: HistoryEntity): Long

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM history")
    suspend fun clearAll()
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    fun observe(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 1 LIMIT 1")
    suspend fun get(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: AppSettingsEntity)
}

@Dao
interface WorkspaceDao {
    // Gallery albums & favorites
    @Query("SELECT * FROM gallery_albums ORDER BY createdAt DESC")
    fun observeAlbums(): Flow<List<GalleryAlbumEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlbum(album: GalleryAlbumEntity): Long

    @Query("UPDATE gallery_albums SET name = :name WHERE id = :albumId")
    suspend fun renameAlbum(albumId: Long, name: String)

    @Query("DELETE FROM gallery_albums WHERE id = :albumId")
    suspend fun deleteAlbum(albumId: Long)

    @Query("SELECT * FROM gallery_album_items WHERE albumId = :albumId")
    fun observeAlbumItems(albumId: Long): Flow<List<GalleryAlbumItemEntity>>

    @Query("SELECT * FROM gallery_album_items")
    fun observeAllAlbumItems(): Flow<List<GalleryAlbumItemEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addItemToAlbum(item: GalleryAlbumItemEntity)

    @Query("DELETE FROM gallery_album_items WHERE albumId = :albumId AND mediaUri = :uri")
    suspend fun removeItemFromAlbum(albumId: Long, uri: String)

    @Query("SELECT mediaUri FROM gallery_favorites")
    fun observeFavoriteUris(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(entity: GalleryFavoriteEntity)

    @Query("DELETE FROM gallery_favorites WHERE mediaUri = :uri")
    suspend fun removeFavorite(uri: String)

    // Recently watched discovery videos
    @Query("SELECT * FROM recently_watched ORDER BY watchedAt DESC LIMIT 30")
    fun observeRecentlyWatched(): Flow<List<RecentlyWatchedEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecentlyWatched(item: RecentlyWatchedEntity)

    @Query("DELETE FROM recently_watched")
    suspend fun clearRecentlyWatched()

    // Private Store vault metadata
    @Query("SELECT * FROM vault_items ORDER BY importedAt DESC")
    fun observeVaultItems(): Flow<List<VaultItemEntity>>

    @Query("SELECT * FROM vault_items WHERE id = :id LIMIT 1")
    suspend fun getVaultItemById(id: Long): VaultItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVaultItem(entity: VaultItemEntity): Long

    @Query("UPDATE vault_items SET displayName = :name WHERE id = :id")
    suspend fun renameVaultItem(id: Long, name: String)

    @Query("DELETE FROM vault_items WHERE id = :id")
    suspend fun deleteVaultItemById(id: Long)

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM vault_items")
    fun observeVaultTotalSizeBytes(): Flow<Long>

    // Saved SAF Folders
    @Query("SELECT * FROM saved_folders ORDER BY addedAt DESC")
    fun observeSavedFolders(): Flow<List<SavedFolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavedFolder(folder: SavedFolderEntity)

    @Query("DELETE FROM saved_folders WHERE treeUri = :treeUri")
    suspend fun deleteSavedFolder(treeUri: String)
}

