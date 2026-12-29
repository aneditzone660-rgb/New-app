package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        DownloadEntity::class,
        BookmarkEntity::class,
        HistoryEntity::class,
        AppSettingsEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class KazisTubeDatabase : RoomDatabase() {
    abstract fun downloadDao(): DownloadDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun historyDao(): HistoryDao
    abstract fun settingsDao(): SettingsDao

    companion object {
        private const val DB_NAME = "kazistube.db"

        @Volatile
        private var INSTANCE: KazisTubeDatabase? = null

        /**
         * Non-destructive v1 -> v2 migration preserving all existing downloads,
         * bookmarks, browsing history, and user settings across app upgrades.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN lastHttpCode INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE downloads ADD COLUMN retryCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE downloads ADD COLUMN extractionMeta TEXT NOT NULL DEFAULT ''")

                db.execSQL("ALTER TABLE app_settings ADD COLUMN autoLockTimeoutSec INTEGER NOT NULL DEFAULT 60")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN biometricEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN defaultTreeUri TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN gallerySortMode TEXT NOT NULL DEFAULT 'NEWEST'")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN pexelsApiKeyEnc TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN pixabayApiKeyEnc TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN youtubeApiKeyEnc TEXT NOT NULL DEFAULT ''")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS gallery_albums (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS gallery_album_items (
                        albumId INTEGER NOT NULL,
                        mediaUri TEXT NOT NULL,
                        addedAt INTEGER NOT NULL,
                        PRIMARY KEY(albumId, mediaUri)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS gallery_favorites (
                        mediaUri TEXT NOT NULL PRIMARY KEY,
                        addedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS recently_watched (
                        videoId TEXT NOT NULL PRIMARY KEY,
                        title TEXT NOT NULL,
                        sourceName TEXT NOT NULL,
                        thumbnailUrl TEXT NOT NULL,
                        watchUrl TEXT NOT NULL,
                        directMediaUrl TEXT NOT NULL,
                        durationLabel TEXT NOT NULL,
                        licenseInfo TEXT NOT NULL,
                        watchedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS vault_items (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        displayName TEXT NOT NULL,
                        encryptedFileName TEXT NOT NULL,
                        mimeType TEXT NOT NULL,
                        category TEXT NOT NULL,
                        sizeBytes INTEGER NOT NULL,
                        originalExtension TEXT NOT NULL,
                        ivBase64 TEXT NOT NULL,
                        importedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS saved_folders (
                        treeUri TEXT NOT NULL PRIMARY KEY,
                        displayName TEXT NOT NULL,
                        addedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Non-destructive v2 -> v3 migration adding display language and optional
         * remote update server URL while keeping every user record untouched.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN appLanguage TEXT NOT NULL DEFAULT 'EN'")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN adminServerUrl TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): KazisTubeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KazisTubeDatabase::class.java,
                    DB_NAME,
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            db.execSQL(
                                """
                                INSERT OR IGNORE INTO app_settings
                                (id, homeUrl, searchEngine, themeMode, wifiOnly, autoDetectMedia,
                                 desktopModeDefault, maxConcurrentDownloads, defaultDownloadLocation, extractorBackendUrl,
                                 autoLockTimeoutSec, biometricEnabled, defaultTreeUri, gallerySortMode,
                                 pexelsApiKeyEnc, pixabayApiKeyEnc, youtubeApiKeyEnc, appLanguage, adminServerUrl)
                                VALUES (1, 'https://www.google.com', 'GOOGLE', 'DARK', 0, 1, 0, 2, 'PUBLIC_DOWNLOADS', '',
                                        60, 0, '', 'NEWEST', '', '', '', 'EN', '')
                                """.trimIndent()
                            )
                        }
                    })
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
