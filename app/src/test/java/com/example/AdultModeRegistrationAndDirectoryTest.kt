package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kazistube.adultmode.data.AdultAuthResult
import com.kazistube.adultmode.data.AdultEligibilityResult
import com.kazistube.adultmode.data.AdultIsolatedStore
import com.kazistube.adultmode.data.AdultRegistrationDraft
import com.kazistube.adultmode.data.AdultRegistrationOutcome
import com.kazistube.adultmode.security.AdultModeSecurityManager
import com.kazistube.adultmode.security.AgeAssuranceProvider
import com.kazistube.adultmode.security.FailClosedAgeAssuranceProvider
import com.example.data.db.KazisTubeDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdultModeRegistrationAndDirectoryTest {

    private lateinit var context: Context
    private lateinit var mainDb: KazisTubeDatabase
    private var fakeNowMs: Long = 0L

    private fun utcMs(year: Int, month1Based: Int, day: Int): Long {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(year, month1Based - 1, day, 12, 0, 0)
        }.timeInMillis
    }

    private fun verifiedProvider(): AgeAssuranceProvider = object : AgeAssuranceProvider {
        override fun evaluate(
            context: Context,
            storedVerified: Boolean,
            storedProviderHost: String,
            storedExpiresAtMs: Long,
            nowMs: Long,
        ): AdultEligibilityResult {
            return AdultEligibilityResult.VerifiedAdult("assurance.example.org", nowMs + 86_400_000L)
        }
    }

    private fun supervisedProvider(): AgeAssuranceProvider = object : AgeAssuranceProvider {
        override fun evaluate(
            context: Context,
            storedVerified: Boolean,
            storedProviderHost: String,
            storedExpiresAtMs: Long,
            nowMs: Long,
        ): AdultEligibilityResult {
            return AdultEligibilityResult.DeniedSupervised("Supervised child account detected.")
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        fakeNowMs = utcMs(2026, 12, 24)
        File(context.filesDir, "adult_isolated").deleteRecursively()
        mainDb = Room.inMemoryDatabaseBuilder(context, KazisTubeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        runCatching { mainDb.close() }
        File(context.filesDir, "adult_isolated").deleteRecursively()
    }

    @Test
    fun automaticAgeCalculation_handlesExactBoundariesLeapDaysAndInvalidDates() {
        assertEquals(26, AdultModeSecurityManager.calculateAgeYears("2000-05-10", fakeNowMs))
        assertEquals(18, AdultModeSecurityManager.calculateAgeYears("2008-12-24", fakeNowMs))
        assertEquals(17, AdultModeSecurityManager.calculateAgeYears("2008-12-25", fakeNowMs))
        assertEquals(22, AdultModeSecurityManager.calculateAgeYears("2004-02-29", fakeNowMs))
        assertNull(AdultModeSecurityManager.calculateAgeYears("2000-02-30", fakeNowMs))
        assertNull(AdultModeSecurityManager.calculateAgeYears("2030-01-01", fakeNowMs))
        assertNull(AdultModeSecurityManager.calculateAgeYears("1995/01/01", fakeNowMs))
        assertNull(AdultModeSecurityManager.calculateAgeYears("", fakeNowMs))
    }

    @Test
    fun registration_rejectsUnder18_andKeepsAdultModeDisabled() {
        val manager = AdultModeSecurityManager(context, verifiedProvider()) { fakeNowMs }
        val result = manager.registerProfileAndPin(
            AdultRegistrationDraft(
                fullName = "Test Minor",
                dateOfBirthIso = "2008-12-25", // 17 years old on 2026-12-24
                fatherName = "Parent Name",
                pin = "749281",
                confirmPin = "749281",
                privacyConsentAccepted = true,
            )
        )
        assertTrue(result.isFailure)
        assertFalse(manager.isEnabled())
        assertFalse(manager.isConfigured())
    }

    @Test
    fun registration_withFailClosedDefaultProvider_neverBypassesAgeAssurance() {
        val manager = AdultModeSecurityManager(context, FailClosedAgeAssuranceProvider) { fakeNowMs }
        val result = manager.registerProfileAndPin(
            AdultRegistrationDraft(
                fullName = "Adult User",
                dateOfBirthIso = "1995-03-14",
                fatherName = "Optional Father",
                pin = "839204",
                confirmPin = "839204",
                privacyConsentAccepted = true,
            )
        )
        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow() is AdultRegistrationOutcome.PendingExternalAssurance)
        assertTrue(manager.isRegisteredPendingAssurance())
        assertFalse("Fail-closed default MUST stay disabled without external age assurance", manager.isEnabled())
        assertFalse(manager.isConfigured())
        assertFalse(manager.isSessionValid())

        // Raw DOB and plaintext PIN must NEVER be stored in security_state.enc
        val rawDiskBytes = File(manager.isolatedRootDir, "security_state.enc").readBytes()
        val rawText = String(rawDiskBytes, Charsets.ISO_8859_1)
        assertFalse(rawText.contains("1995-03-14"))
        assertFalse(rawText.contains("839204"))
        assertFalse(rawText.contains("Adult User")) // encrypted at rest
    }

    @Test
    fun registration_rejectsWeakPinAndMismatch() {
        val manager = AdultModeSecurityManager(context, verifiedProvider()) { fakeNowMs }
        assertTrue(
            manager.registerProfileAndPin(
                AdultRegistrationDraft("Name", "1990-01-01", "", "123456", "123456", privacyConsentAccepted = true)
            ).isFailure
        )
        assertTrue(
            manager.registerProfileAndPin(
                AdultRegistrationDraft("Name", "1990-01-01", "", "000000", "000000", privacyConsentAccepted = true)
            ).isFailure
        )
        assertTrue(
            manager.registerProfileAndPin(
                AdultRegistrationDraft("Name", "1990-01-01", "", "839204", "839205", privacyConsentAccepted = true)
            ).isFailure
        )
        assertTrue(
            manager.registerProfileAndPin(
                AdultRegistrationDraft("Name", "1990-01-01", "", "1234", "1234", privacyConsentAccepted = true)
            ).isFailure
        )
    }

    @Test
    fun registration_parentalControlsDenied_blocksActivation() {
        val manager = AdultModeSecurityManager(context, supervisedProvider()) { fakeNowMs }
        val result = manager.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1990-01-01", "", "839204", "839204", privacyConsentAccepted = true)
        )
        assertTrue(result.isFailure)
        assertFalse(manager.isEnabled())
    }

    @Test
    fun pinLockout_andAutoSessionTimeout_workCorrectly() {
        val manager = AdultModeSecurityManager(context, verifiedProvider()) { fakeNowMs }
        val reg = manager.registerProfileAndPin(
            AdultRegistrationDraft("Verified Owner", "1992-07-04", "Optional", "739182", "739182", privacyConsentAccepted = true)
        )
        assertTrue(reg.isSuccess)
        assertTrue(reg.getOrThrow() is AdultRegistrationOutcome.Activated)
        assertTrue(manager.isSessionValid())
        assertEquals("Verified Owner", manager.getAuthenticatedProfileSummary()?.fullName)

        // Advance past default 120s timeout -> auto-locks
        fakeNowMs += 125_000L
        assertFalse(manager.isSessionValid())
        assertNull(manager.getAuthenticatedProfileSummary())

        // 3 consecutive wrong PINs trigger 30s lockout
        assertTrue(manager.authenticate("111112") is AdultAuthResult.InvalidCredential)
        assertTrue(manager.authenticate("222223") is AdultAuthResult.InvalidCredential)
        val third = manager.authenticate("333334")
        assertTrue(third is AdultAuthResult.LockedOut)
        assertTrue(manager.getRemainingLockoutSeconds() in 1L..30L)

        // Even correct PIN is rejected during active lockout
        assertTrue(manager.authenticate("739182") is AdultAuthResult.LockedOut)

        // After lockout expires, correct PIN unlocks cleanly
        fakeNowMs += 31_000L
        assertTrue(manager.authenticate("739182") is AdultAuthResult.Success)
        assertTrue(manager.isSessionValid())
    }

    @Test
    fun directoryBookmarksHistoryAndDownloads_areCompletelyIsolated() = runBlocking {
        val manager = AdultModeSecurityManager(context, verifiedProvider()) { fakeNowMs }
        manager.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1990-06-15", "", "948271", "948271", privacyConsentAccepted = true)
        ).getOrThrow()
        val store = AdultIsolatedStore(manager)

        // Directory CRUD + URL validation
        assertTrue(store.addDirectorySite("Bad HTTP", "http://example.com", "General").isFailure)
        assertTrue(store.addDirectorySite("Local", "https://localhost/admin", "General").isFailure)
        assertTrue(store.addDirectorySite("Blocked", "https://csam-test.example.com", "General").isFailure)
        val added = store.addDirectorySite("Health Info", "https://example.org", "Wellness").getOrThrow()
        assertEquals("HI", AdultIsolatedStore.extractMonogram(added.title, added.url))
        assertEquals(1, store.getDirectorySites().size)

        // Separate bookmarks & history
        val bookmarked = store.toggleBookmark("Health Info", "https://example.org", "Wellness").getOrThrow()
        assertTrue(bookmarked)
        assertEquals(1, store.getBookmarks().size)
        store.recordHistory("Health Info", "https://example.org")
        assertEquals(1, store.getHistory().size)

        // Separate isolated downloads folder with .nomedia
        val dlFile = File(store.isolatedDownloadsDir, "isolated_sample.bin").apply { writeBytes(ByteArray(128)) }
        assertTrue(File(store.isolatedDownloadsDir, ".nomedia").exists())
        assertEquals(1, store.getIsolatedDownloads().size)
        assertEquals("isolated_sample.bin", store.getIsolatedDownloads().first().fileName)

        // Normal KazisTubeDatabase MUST have zero rows from Adult Mode
        assertTrue(mainDb.bookmarkDao().observeAll().first().isEmpty())
        assertTrue(mainDb.historyDao().observeRecent().first().isEmpty())
        assertTrue(mainDb.downloadDao().observeAll().first().isEmpty())

        // Locking hides directory/bookmarks/history/downloads immediately
        manager.lockSession()
        assertTrue(store.getDirectorySites().isEmpty())
        assertTrue(store.getBookmarks().isEmpty())
        assertTrue(store.getHistory().isEmpty())
        assertTrue(store.getIsolatedDownloads().isEmpty())

        // Re-auth restores access and deletion works
        assertNotNull(manager.authenticate("948271") as? AdultAuthResult.Success)
        assertEquals(1, store.getDirectorySites().size)
        store.removeDirectorySite(added.id)
        assertTrue(store.getDirectorySites().isEmpty())
        store.deleteIsolatedDownload(dlFile.name)
        assertTrue(store.getIsolatedDownloads().isEmpty())
    }

    @Test
    fun updateProfile_requiresAuth_andPersistsAcrossRestart() {
        val manager1 = AdultModeSecurityManager(context, verifiedProvider()) { fakeNowMs }
        manager1.registerProfileAndPin(
            AdultRegistrationDraft("Initial Owner", "1991-04-12", "Initial Father", "847291", "847291", privacyConsentAccepted = true)
        ).getOrThrow()

        // Active session allows updating profile
        val updated = manager1.updateProfile("Updated Owner", "Updated Father").getOrThrow()
        assertEquals("Updated Owner", updated.fullName)
        assertEquals("Updated Father", updated.fatherName)

        // Locking blocks profile edits and hides profile summary
        manager1.lockSession()
        assertTrue(manager1.updateProfile("Unauthorized Edit", "").isFailure)
        assertNull(manager1.getAuthenticatedProfileSummary())

        // Simulate app restart with a brand-new manager instance
        val manager2 = AdultModeSecurityManager(context, verifiedProvider()) { fakeNowMs }
        assertTrue(manager2.isConfigured())
        assertFalse(manager2.isSessionValid())
        assertNull(manager2.getAuthenticatedProfileSummary())

        // Wrong PIN rejected; correct PIN unlocks and restores updated profile
        assertTrue(manager2.authenticate("000001") is AdultAuthResult.InvalidCredential)
        assertTrue(manager2.authenticate("847291") is AdultAuthResult.Success)
        val restored = manager2.getAuthenticatedProfileSummary()
        assertNotNull(restored)
        assertEquals("Updated Owner", restored?.fullName)
        assertEquals("Updated Father", restored?.fatherName)
    }

    @Test
    fun pendingRegistration_persistsAcrossRestart_andStaysFailClosed() {
        val manager1 = AdultModeSecurityManager(context, FailClosedAgeAssuranceProvider) { fakeNowMs }
        val reg = manager1.registerProfileAndPin(
            AdultRegistrationDraft("Pending Owner", "1994-09-01", "Parent", "729418", "729418", privacyConsentAccepted = true)
        ).getOrThrow()
        assertTrue(reg is AdultRegistrationOutcome.PendingExternalAssurance)

        val manager2 = AdultModeSecurityManager(context, FailClosedAgeAssuranceProvider) { fakeNowMs }
        assertTrue(manager2.isRegisteredPendingAssurance())
        assertFalse(manager2.isEnabled())
        assertFalse(manager2.isConfigured())
        assertNull(manager2.getAuthenticatedProfileSummary())
    }

    @Test
    fun updateDirectorySite_validatesUrls_andPersistsAcrossRestart() {
        val manager1 = AdultModeSecurityManager(context, verifiedProvider()) { fakeNowMs }
        manager1.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1990-06-15", "", "948271", "948271", privacyConsentAccepted = true)
        ).getOrThrow()
        val store1 = AdultIsolatedStore(manager1)

        val first = store1.addDirectorySite("Alpha Portal", "https://alpha.example.org", "General").getOrThrow()
        store1.addDirectorySite("Beta Health", "https://beta.example.org", "Wellness").getOrThrow()

        // Invalid updates rejected without corrupting existing entry
        assertTrue(store1.updateDirectorySite(first.id, "Bad", "http://alpha.example.org", "General").isFailure)
        assertTrue(store1.updateDirectorySite(first.id, "Local", "https://127.0.0.1/test", "General").isFailure)
        assertTrue(store1.updateDirectorySite(first.id, "Blocked", "https://phishing.example.org", "General").isFailure)
        assertTrue(store1.updateDirectorySite("missing-id", "Ghost", "https://ghost.example.org", "General").isFailure)

        // Valid edit updates title, URL, and category
        val edited = store1.updateDirectorySite(first.id, "Alpha Docs", "https://docs.alpha.example.org", "Education").getOrThrow()
        assertEquals(first.id, edited.id)
        assertEquals("Alpha Docs", edited.title)
        assertEquals("https://docs.alpha.example.org", edited.url)
        assertEquals("Education", edited.category)

        // Directory search filter matches edited entry accurately
        val matches = store1.getDirectorySites().filter {
            it.title.contains("docs", ignoreCase = true) || it.url.contains("docs", ignoreCase = true)
        }
        assertEquals(1, matches.size)
        assertEquals(first.id, matches.first().id)

        // Simulate app restart with brand-new manager & store
        val manager2 = AdultModeSecurityManager(context, verifiedProvider()) { fakeNowMs }
        val store2 = AdultIsolatedStore(manager2)
        assertTrue(store2.getDirectorySites().isEmpty())
        assertTrue(store2.updateDirectorySite(first.id, "Locked", "https://locked.example.org", "General").isFailure)

        assertTrue(manager2.authenticate("948271") is AdultAuthResult.Success)
        val persisted = store2.getDirectorySites()
        assertEquals(2, persisted.size)
        val restoredEdited = persisted.find { it.id == first.id }
        assertNotNull(restoredEdited)
        assertEquals("Alpha Docs", restoredEdited?.title)
        assertEquals("https://docs.alpha.example.org", restoredEdited?.url)
        assertEquals("Education", restoredEdited?.category)
    }
}
