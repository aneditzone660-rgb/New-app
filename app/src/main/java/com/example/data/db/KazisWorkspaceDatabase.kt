package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        GalleryAlbumEntity::class,
        GalleryAlbumItemEntity::class,
        GalleryFavoriteEntity::class,
        RecentlyWatchedEntity::class,
        VaultItemEntity::class,
        SavedFolderEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class KazisWorkspaceDatabase : RoomDatabase() {
    abstract fun workspaceDao(): WorkspaceDao

    companion object {
        private const val DB_NAME = "kazistube_workspace.db"

        @Volatile
        private var INSTANCE: KazisWorkspaceDatabase? = null

        fun getInstance(context: Context): KazisWorkspaceDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KazisWorkspaceDatabase::class.java,
                    DB_NAME,
                ).build().also { INSTANCE = it }
            }
        }
    }
}
