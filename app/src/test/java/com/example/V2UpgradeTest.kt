package com.example

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.KazisTubeDatabase
import com.example.network.RemoteAppConfig
import com.example.network.RemoteConfigClient
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.kazisStringsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V2UpgradeTest {

    @Test
    fun appLanguage_switchesBetweenEnglishAndBengali() {
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode(null))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode("en"))
        assertEquals(AppLanguage.BENGALI, AppLanguage.fromCode("BN"))
        assertEquals(AppLanguage.BENGALI, AppLanguage.fromCode("bn"))

        val en = kazisStringsFor(AppLanguage.ENGLISH)
        val bn = kazisStringsFor(AppLanguage.BENGALI)
        assertEquals("Home", en.navHome)
        assertEquals("হোম", bn.navHome)
        assertEquals("Settings", en.navSettings)
        assertEquals("সেটিংস", bn.navSettings)
    }

    @Test
    fun remoteConfigClient_enforcesPublicHttpsUrlsOnly() {
        assertNull(RemoteConfigClient.normalizeHttpsBaseUrl(""))
        assertNull(RemoteConfigClient.normalizeHttpsBaseUrl("http://admin.example.com"))
        assertNull(RemoteConfigClient.normalizeHttpsBaseUrl("https://localhost:8000"))
        assertNull(RemoteConfigClient.normalizeHttpsBaseUrl("https://127.0.0.1"))
        assertNull(RemoteConfigClient.normalizeHttpsBaseUrl("https://10.0.2.2:8080"))
        assertEquals(
            "https://admin.kazismodstube.example",
            RemoteConfigClient.normalizeHttpsBaseUrl("https://admin.kazismodstube.example/"),
        )
    }

    @Test
    fun remoteAppConfig_detectsOptionalAndMandatoryUpdates() {
        val optional = RemoteAppConfig(
            latestVersionCode = 3,
            latestVersionName = "2.1.0",
            minSupportedVersionCode = 1,
            mandatoryUpdate = false,
            updateTitle = "Update",
            updateNotes = "",
            apkDownloadUrl = "https://example.com/a.apk",
            maintenanceMode = false,
            announcement = "",
            maxConcurrentDownloads = 2,
        )
        assertTrue(optional.hasUpdateFor(2))
        assertFalse(optional.requiresForceUpdate(2))
        assertFalse(optional.hasUpdateFor(3))

        val forced = optional.copy(mandatoryUpdate = true, minSupportedVersionCode = 3)
        assertTrue(forced.requiresForceUpdate(2))
        assertFalse(forced.requiresForceUpdate(3))
    }

    @Test
    fun migration2To3_addsLanguageAndAdminUrlWithoutLosingExistingSettings() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dbName = "migration_2_3_test.db"
        context.deleteDatabase(dbName)

        val helperConfig = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS app_settings (
                            id INTEGER NOT NULL PRIMARY KEY,
                            themeMode TEXT NOT NULL,
                            searchEngine TEXT NOT NULL,
                            homeUrl TEXT NOT NULL,
                            defaultLocation TEXT NOT NULL,
                            defaultTreeUri TEXT NOT NULL,
                            autoDetectMedia INTEGER NOT NULL,
                            maxConcurrentDownloads INTEGER NOT NULL,
                            extractorBackendUrl TEXT NOT NULL,
                            biometricEnabled INTEGER NOT NULL,
                            gallerySortMode TEXT NOT NULL,
                            pexelsApiKeyEnc TEXT NOT NULL,
                            pixabayApiKeyEnc TEXT NOT NULL,
                            youtubeApiKeyEnc TEXT NOT NULL
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        """
                        INSERT INTO app_settings VALUES (
                            1, 'DARK', 'GOOGLE', 'https://www.google.com', 'PUBLIC_DOWNLOADS', '',
                            1, 2, '', 1, 'NEWEST', '', '', ''
                        )
                        """.trimIndent()
                    )
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val db = FrameworkSQLiteOpenHelperFactory().create(helperConfig).writableDatabase
        KazisTubeDatabase.MIGRATION_2_3.migrate(db)

        db.query("SELECT themeMode, appLanguage, adminServerUrl, biometricEnabled FROM app_settings WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("DARK", c.getString(0))
            assertEquals("EN", c.getString(1))
            assertEquals("", c.getString(2))
            assertEquals(1, c.getInt(3))
        }
        assertNotNull(KazisTubeDatabase.MIGRATION_1_2)
        db.close()
        context.deleteDatabase(dbName)
    }
}
