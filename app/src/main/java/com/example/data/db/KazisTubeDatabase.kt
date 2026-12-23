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
    version = 1,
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
         * Example non-destructive migration scaffold for future schema updates.
         * Add MIGRATION_1_2, MIGRATION_2_3 here so user downloads, bookmarks,
         * and history are preserved across APK upgrades.
         */
        private val MIGRATIONS: Array<Migration> = emptyArray()

        fun getInstance(context: Context): KazisTubeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KazisTubeDatabase::class.java,
                    DB_NAME,
                )
                    .addMigrations(*MIGRATIONS)
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            // Seed default settings row atomically
                            db.execSQL(
                                """
                                INSERT OR IGNORE INTO app_settings
                                (id, homeUrl, searchEngine, themeMode, wifiOnly, autoDetectMedia,
                                 desktopModeDefault, maxConcurrentDownloads, defaultDownloadLocation, extractorBackendUrl)
                                VALUES (1, 'https://www.google.com', 'GOOGLE', 'DARK', 0, 1, 0, 2, 'PUBLIC_DOWNLOADS', '')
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
