package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.adult.AdultAuthResult
import com.example.adult.AdultEligibilityResult
import com.example.adult.AdultIsolatedStore
import com.example.adult.AdultModeSecurityManager
import com.example.adult.AdultRegistrationDraft
import com.example.adult.AdultRegistrationOutcome
import com.example.adult.AgeAssuranceProvider
import com.example.adult.FailClosedAgeAssuranceProvider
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
                AdultRegistrationDraft("Name", "1990-01-01", "", "123456", "123456")
            ).isFailure
        )
        assertTrue(
            manager.registerProfileAndPin(
                AdultRegistrationDraft("Name", "1990-01-01", "", "000000", "000000")
            ).isFailure
        )
        assertTrue(
            manager.registerProfileAndPin(
                AdultRegistrationDraft("Name", "1990-01-01", "", "839204", "839205")
            ).isFailure
        )
        assertTrue(
            manager.registerProfileAndPin(
                AdultRegistrationDraft("Name", "1990-01-01", "", "1234", "1234")
            ).isFailure
        )
    }

    @Test
    fun registration_parentalControlsDenied_blocksActivation() {
        val manager = AdultModeSecurityManager(context, supervisedProvider()) { fakeNowMs }
        val result = manager.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1990-01-01", "", "839204", "839204")
        )
        assertTrue(result.isFailure)
        assertFalse(manager.isEnabled())
    }

    @Test
    fun pinLockout_andAutoSessionTimeout_workCorrectly() {
        val manager = AdultModeSecurityManager(context, verifiedProvider()) { fakeNowMs }
        val reg = manager.registerProfileAndPin(
            AdultRegistrationDraft("Verified Owner", "1992-07-04", "Optional", "739182", "739182")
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
            AdultRegistrationDraft("Owner", "1990-06-15", "", "948271", "948271")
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
}
