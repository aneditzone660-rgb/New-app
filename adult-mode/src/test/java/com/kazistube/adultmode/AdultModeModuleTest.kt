package com.kazistube.adultmode

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kazistube.adultmode.browser.AdultWebViewIsolation
import com.kazistube.adultmode.data.AdultAuthResult
import com.kazistube.adultmode.data.AdultEligibilityResult
import com.kazistube.adultmode.data.AdultIsolatedStore
import com.kazistube.adultmode.data.AdultModeSettings
import com.kazistube.adultmode.data.AdultRegistrationDraft
import com.kazistube.adultmode.data.AdultRegistrationOutcome
import com.kazistube.adultmode.security.AdultModeSecurityManager
import com.kazistube.adultmode.security.AgeAssuranceProvider
import com.kazistube.adultmode.security.FailClosedAgeAssuranceProvider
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
    fun registration_requiresFullName_adultDob_18PlusDeclaration_andValidPin() {
        val mgr = AdultModeSecurityManager(context, verifiedProvider) { fakeNowMs }

        // Blank full name rejected
        assertTrue(
            mgr.registerProfileAndPin(
                AdultRegistrationDraft("   ", "1995-01-01", "749281", "749281", confirmAdult18Plus = true)
            ).isFailure
        )

        // Under-18 rejected
        assertTrue(
            mgr.registerProfileAndPin(
                AdultRegistrationDraft("Minor", "2010-01-01", "749281", "749281", confirmAdult18Plus = true)
            ).isFailure
        )

        // Missing explicit 18+ declaration rejected
        assertTrue(
            mgr.registerProfileAndPin(
                AdultRegistrationDraft("Owner", "1995-01-01", "749281", "749281", confirmAdult18Plus = false)
            ).isFailure
        )
        assertFalse(mgr.hasAnyAccountData())

        // Weak PIN & mismatch rejected
        assertTrue(
            mgr.registerProfileAndPin(
                AdultRegistrationDraft("Owner", "1995-01-01", "123456", "123456", confirmAdult18Plus = true)
            ).isFailure
        )
        assertTrue(
            mgr.registerProfileAndPin(
                AdultRegistrationDraft("Owner", "1995-01-01", "749281", "749282", confirmAdult18Plus = true)
            ).isFailure
        )

        // Valid simplified registration activates cleanly when legal age assurance is satisfied
        val ok = mgr.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1995-01-01", "749281", "749281", confirmAdult18Plus = true)
        ).getOrThrow()
        assertTrue(ok is AdultRegistrationOutcome.Activated)
        assertTrue(mgr.isEnabled())
        assertTrue(mgr.isSessionValid())
        assertEquals("Owner", mgr.getAuthenticatedProfileSummary()?.fullName)
    }

    @Test
    fun selfDeclarationAlone_doesNotProveAdulthood_andCreatesNoPermanentPendingState() {
        val mgr = AdultModeSecurityManager(context, FailClosedAgeAssuranceProvider) { fakeNowMs }

        val res = mgr.registerProfileAndPin(
            AdultRegistrationDraft("Adult User", "1994-05-10", "839204", "839204", confirmAdult18Plus = true)
        ).getOrThrow()

        assertTrue(res is AdultRegistrationOutcome.EligibilityNotMet)
        val outcome = res as AdultRegistrationOutcome.EligibilityNotMet
        assertEquals(32, outcome.calculatedAge)
        assertTrue(outcome.retryable)
        assertFalse(mgr.isEnabled())
        assertFalse(mgr.isSessionValid())
        assertFalse(mgr.hasAnyAccountData())
    }

    @Test
    fun introFlag_disableKeepAccount_reEnableWithPin_andFullDelete() {
        val mgr = AdultModeSecurityManager(context, verifiedProvider) { fakeNowMs }
        assertFalse(mgr.hasSeenIntro())
        mgr.markIntroSeen()
        assertTrue(mgr.hasSeenIntro())

        mgr.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1992-03-10", "839204", "839204", confirmAdult18Plus = true)
        ).getOrThrow()
        assertTrue(mgr.isEnabled())
        assertEquals("Owner", mgr.getAuthenticatedProfileSummary()?.fullName)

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
    fun legacyStateWithEmailFields_unlocksWithoutErrorOrPendingBlock() {
        val mgr = AdultModeSecurityManager(context, verifiedProvider) { fakeNowMs }
        mgr.registerProfileAndPin(
            AdultRegistrationDraft("Legacy Owner", "1990-01-01", "839204", "839204", confirmAdult18Plus = true)
        ).getOrThrow()
        val stateFile = File(mgr.isolatedRootDir, "security_state.enc")
        val existingJson = org.json.JSONObject(String(mgr.decryptBytes(stateFile.readBytes()), Charsets.UTF_8))
        existingJson.put("email", "legacy@example.com")
        existingJson.put("emailVerified", false)
        existingJson.put("emailVerifiedAt", 0L)
        stateFile.writeBytes(mgr.encryptBytes(existingJson.toString().toByteArray(Charsets.UTF_8)))

        val restarted = AdultModeSecurityManager(context, verifiedProvider) { fakeNowMs }
        assertTrue(restarted.isEnabled())
        assertTrue(restarted.authenticate("839204") is AdultAuthResult.Success)
        assertEquals("Legacy Owner", restarted.getAuthenticatedProfileSummary()?.fullName)
    }

    @Test
    fun categories_directoryLogoDescriptionEnabled_andSearchCrud() {
        val mgr = AdultModeSecurityManager(context, verifiedProvider) { fakeNowMs }
        mgr.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1991-06-05", "948271", "948271", confirmAdult18Plus = true)
        ).getOrThrow()
        val store = AdultIsolatedStore(mgr)

        assertTrue(store.addCategory("Research").isSuccess)
        assertTrue(store.addCategory("Research").isFailure)
        assertTrue(store.removeCategory("General").isFailure)
        assertTrue(store.getCategories().contains("Research"))
        assertTrue(store.removeCategory("Research").isSuccess)
        assertFalse(store.getCategories().contains("Research"))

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

        store.setDirectorySiteEnabled(created.id, false).getOrThrow()
        assertFalse(store.getDirectorySites().first().enabled)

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
            AdultRegistrationDraft("Owner", "1990-01-01", "739182", "739182", confirmAdult18Plus = true)
        ).getOrThrow()
        val store = AdultIsolatedStore(mgr)

        assertTrue(store.toggleBookmark("One", "https://one.example.org").getOrThrow())
        assertTrue(store.toggleBookmark("Two", "https://two.example.org").getOrThrow())
        assertEquals(2, store.getBookmarks().size)
        store.clearBookmarks().getOrThrow()
        assertTrue(store.getBookmarks().isEmpty())

        store.recordHistory("Page A", "https://a.example.org")
        store.recordHistory("Page B", "https://b.example.org")
        assertEquals(2, store.getHistory().size)
        store.deleteHistoryEntry(store.getHistory().first().id).getOrThrow()
        assertEquals(1, store.getHistory().size)
        store.clearHistory().getOrThrow()
        assertTrue(store.getHistory().isEmpty())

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

    @Test
    fun debugTestMode_bypassesRegistration_neverFakesAgeVerification_andKeepsIsolationAndSafety() {
        val mgr = AdultModeSecurityManager(
            context = context,
            ageProvider = FailClosedAgeAssuranceProvider,
            clock = { fakeNowMs },
            allowTestMode = true,
        )
        assertTrue(mgr.isTestModeCompiledIn)
        assertTrue(mgr.isTestModeAvailable)

        // Enter TEST MODE without name, DOB, PIN, email, or OTP
        val token = mgr.enterTestModeSession().getOrThrow()
        assertTrue(token.isNotBlank())
        assertTrue(mgr.isTestModeSessionActive())
        assertTrue(mgr.isSessionValid())

        // Must NEVER pretend age is verified or persist fake account/attestation data
        assertFalse(mgr.isEnabled())
        assertFalse(mgr.isConfigured())
        assertFalse(mgr.hasAnyAccountData())
        assertTrue(mgr.evaluateEligibility() is AdultEligibilityResult.VerificationRequired)
        assertEquals(false, mgr.getAuthenticatedProfileSummary()?.confirmAdult18Plus)

        // Isolated storage works inside TEST MODE and safety filters stay enforced
        val store = AdultIsolatedStore(mgr)
        assertTrue(store.addDirectorySite("Blocked HTTP", "http://example.org").isFailure)
        assertTrue(store.addDirectorySite("Blocked Local", "https://localhost/panel").isFailure)
        assertTrue(store.addDirectorySite("Blocked Safety", "https://malware.example.org").isFailure)
        val site = store.addDirectorySite("Safe Docs", "https://example.org", "Education").getOrThrow()
        assertEquals("https://example.org", site.url)
        assertTrue(store.toggleBookmark("Safe Docs", "https://example.org").getOrThrow())
        assertEquals(1, store.getBookmarks().size)

        // Session timeout and manual lock clear the ephemeral test session
        fakeNowMs += (AdultModeSecurityManager.DEFAULT_TIMEOUT_SEC + 5) * 1000L
        assertFalse(mgr.isSessionValid())
        assertFalse(mgr.isTestModeSessionActive())
    }

    @Test
    fun releaseSimulation_blocksTestModeAndRemainsFailClosed() {
        val releaseMgr = AdultModeSecurityManager(
            context = context,
            ageProvider = FailClosedAgeAssuranceProvider,
            clock = { fakeNowMs },
            allowTestMode = false,
        )
        assertFalse(releaseMgr.isTestModeAvailable)
        assertTrue(releaseMgr.enterTestModeSession().isFailure)
        assertFalse(releaseMgr.isTestModeSessionActive())
        assertFalse(releaseMgr.isSessionValid())
        assertTrue(releaseMgr.evaluateEligibility() is AdultEligibilityResult.VerificationRequired)
    }
}
