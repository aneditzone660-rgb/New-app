package com.kazistube.adultmode

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kazistube.adultmode.browser.AdultWebViewIsolation
import com.kazistube.adultmode.data.AdultAuthResult
import com.kazistube.adultmode.data.AdultEligibilityResult
import com.kazistube.adultmode.data.AdultIsolatedStore
import com.kazistube.adultmode.data.AdultModeSettings
import com.kazistube.adultmode.data.AdultRegistrationDraft
import com.kazistube.adultmode.security.AdultModeSecurityManager
import com.kazistube.adultmode.security.AgeAssuranceProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdultModeModuleTest {

    private lateinit var context: Context
    private var fakeNowMs: Long = 0L

    private val verifiedProvider = object : AgeAssuranceProvider {
        override fun evaluate(
            context: Context,
            storedVerified: Boolean,
            storedProviderHost: String,
            storedExpiresAtMs: Long,
            nowMs: Long,
        ): AdultEligibilityResult {
            return AdultEligibilityResult.VerifiedAdult("verify.example.org", nowMs + 86_400_000L)
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        fakeNowMs = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2026, Calendar.DECEMBER, 24, 12, 0, 0)
        }.timeInMillis
        File(context.filesDir, "adult_isolated").deleteRecursively()
    }

    @After
    fun tearDown() {
        File(context.filesDir, "adult_isolated").deleteRecursively()
    }

    @Test
    fun registration_requiresExplicitPrivacyConsent() {
        val mgr = AdultModeSecurityManager(context, verifiedProvider) { fakeNowMs }
        val res = mgr.registerProfileAndPin(
            AdultRegistrationDraft(
                fullName = "Owner",
                dateOfBirthIso = "1995-01-01",
                fatherName = "",
                pin = "749281",
                confirmPin = "749281",
                privacyConsentAccepted = false,
            )
        )
        assertTrue(res.isFailure)
        assertFalse(mgr.hasAnyAccountData())
    }

    @Test
    fun introFlag_disableKeepAccount_reEnableWithPin_andFullDelete() {
        val mgr = AdultModeSecurityManager(context, verifiedProvider) { fakeNowMs }
        assertFalse(mgr.hasSeenIntro())
        mgr.markIntroSeen()
        assertTrue(mgr.hasSeenIntro())

        mgr.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1992-03-10", "Father", "839204", "839204", privacyConsentAccepted = true)
        ).getOrThrow()
        assertTrue(mgr.isEnabled())

        // Disable while keeping encrypted account
        mgr.disableModule(wipeIsolatedData = false, keepAccountForReenable = true).getOrThrow()
        assertFalse(mgr.isEnabled())
        assertFalse(mgr.isSessionValid())
        assertTrue(mgr.isDisabledWithSavedAccount())

        // Wrong PIN rejected; right PIN re-enables
        assertTrue(mgr.reEnableWithPin("111112") is AdultAuthResult.InvalidCredential)
        assertTrue(mgr.reEnableWithPin("839204") is AdultAuthResult.Success)
        assertTrue(mgr.isEnabled())
        assertTrue(mgr.isSessionValid())

        // Full delete wipes everything
        mgr.emergencyResetAndWipe()
        assertFalse(mgr.hasAnyAccountData())
        assertFalse(mgr.isEnabled())
        assertFalse(mgr.isSessionValid())
    }

    @Test
    fun categories_directoryLogoDescriptionEnabled_andSearchCrud() {
        val mgr = AdultModeSecurityManager(context, verifiedProvider) { fakeNowMs }
        mgr.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1991-06-05", "", "948271", "948271", privacyConsentAccepted = true)
        ).getOrThrow()
        val store = AdultIsolatedStore(mgr)

        // Categories CRUD
        assertTrue(store.addCategory("Research").isSuccess)
        assertTrue(store.addCategory("Research").isFailure) // duplicate
        assertTrue(store.removeCategory("General").isFailure) // built-in protected
        assertTrue(store.getCategories().contains("Research"))
        assertTrue(store.removeCategory("Research").isSuccess)
        assertFalse(store.getCategories().contains("Research"))

        // Logo URL validation (must be blank or safe public HTTPS)
        assertTrue(
            store.addDirectorySite(
                title = "Bad Logo",
                rawUrl = "https://example.org",
                logoUrl = "http://insecure.example.org/logo.png",
            ).isFailure
        )
        val created = store.addDirectorySite(
            title = "Privacy Docs",
            rawUrl = "https://example.org",
            category = "Education",
            description = "Official privacy reference documentation",
            logoUrl = "https://example.org/logo.png",
            enabled = true,
        ).getOrThrow()
        assertEquals("https://example.org/logo.png", created.logoUrl)
        assertEquals("Official privacy reference documentation", created.description)
        assertTrue(created.enabled)

        // Toggle enabled off & verify persisted
        store.setDirectorySiteEnabled(created.id, false).getOrThrow()
        assertFalse(store.getDirectorySites().first().enabled)

        // Update site
        val updated = store.updateDirectorySite(
            id = created.id,
            title = "Privacy Docs v2",
            rawUrl = "https://docs.example.org",
            category = "Wellness",
            description = "Updated description",
            logoUrl = "",
            enabled = true,
        ).getOrThrow()
        assertEquals("Privacy Docs v2", updated.title)
        assertEquals("", updated.logoUrl)
        assertTrue(updated.enabled)
    }

    @Test
    fun bookmarksHistorySettings_andIsolatedDownloadExportWork() {
        val mgr = AdultModeSecurityManager(context, verifiedProvider) { fakeNowMs }
        mgr.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1990-01-01", "", "739182", "739182", privacyConsentAccepted = true)
        ).getOrThrow()
        val store = AdultIsolatedStore(mgr)

        // Bookmarks toggle + clear
        assertTrue(store.toggleBookmark("One", "https://one.example.org").getOrThrow())
        assertTrue(store.toggleBookmark("Two", "https://two.example.org").getOrThrow())
        assertEquals(2, store.getBookmarks().size)
        store.clearBookmarks().getOrThrow()
        assertTrue(store.getBookmarks().isEmpty())

        // History single delete + clear
        store.recordHistory("Page A", "https://a.example.org")
        store.recordHistory("Page B", "https://b.example.org")
        assertEquals(2, store.getHistory().size)
        store.deleteHistoryEntry(store.getHistory().first().id).getOrThrow()
        assertEquals(1, store.getHistory().size)
        store.clearHistory().getOrThrow()
        assertTrue(store.getHistory().isEmpty())

        // Settings persistence
        val customSettings = AdultModeSettings(
            blockThirdPartyCookies = false,
            javaScriptEnabled = false,
            ownerManagementMode = true,
        )
        store.saveSettings(customSettings).getOrThrow()
        val loaded = store.getSettings()
        assertFalse(loaded.blockThirdPartyCookies)
        assertFalse(loaded.javaScriptEnabled)
        assertTrue(loaded.ownerManagementMode)

        // Isolated download path confinement + export stream
        val target = store.createIsolatedDownloadTarget("../escape/report.txt")
        assertEquals("report.txt", target.name)
        assertEquals(store.isolatedDownloadsDir.canonicalPath, target.parentFile?.canonicalPath)
        target.writeText("isolated-bytes")

        val out = ByteArrayOutputStream()
        val copied = store.exportIsolatedDownload("report.txt", out).getOrThrow()
        assertEquals("isolated-bytes".length.toLong(), copied)
        assertEquals("isolated-bytes", out.toString(Charsets.UTF_8.name()))

        store.clearIsolatedDownloads().getOrThrow()
        assertTrue(store.getIsolatedDownloads().isEmpty())
    }

    @Test
    fun isolationStatus_reportsHonestly() {
        val status = AdultWebViewIsolation.getIsolationStatus()
        assertNotNull(status.modeLabel)
        assertTrue(status.details.isNotBlank())
        if (status.multiProfileSupported) {
            assertEquals(AdultWebViewIsolation.PROFILE_NAME, status.profileName)
        } else {
            assertEquals("ephemeral_fallback", status.profileName)
        }
    }
}
