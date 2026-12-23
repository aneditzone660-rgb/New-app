package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "gallery_albums")
data class GalleryAlbumEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "gallery_album_items", primaryKeys = ["albumId", "mediaUri"])
data class GalleryAlbumItemEntity(
    val albumId: Long,
    val mediaUri: String,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "gallery_favorites")
data class GalleryFavoriteEntity(
    @PrimaryKey val mediaUri: String,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "recently_watched")
data class RecentlyWatchedEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val sourceName: String,
    val thumbnailUrl: String,
    val watchUrl: String,
    val directMediaUrl: String = "",
    val durationLabel: String = "",
    val licenseInfo: String = "",
    val watchedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "vault_items")
data class VaultItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val displayName: String,
    val encryptedFileName: String,
    val mimeType: String,
    val category: String,
    val sizeBytes: Long,
    val originalExtension: String = "",
    val ivBase64: String,
    val importedAt: Long = System.currentTimeMillis(),
) {
    val categoryEnum: VaultCategory
        get() = runCatching { VaultCategory.valueOf(category) }.getOrDefault(VaultCategory.OTHER)
}

@Entity(tableName = "saved_folders")
data class SavedFolderEntity(
    @PrimaryKey val treeUri: String,
    val displayName: String,
    val addedAt: Long = System.currentTimeMillis(),
)
