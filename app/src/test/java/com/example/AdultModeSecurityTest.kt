package com.example

import android.content.Context
import com.kazistube.adultmode.data.AdultAuthResult
import com.kazistube.adultmode.data.AdultEligibilityResult
import com.kazistube.adultmode.data.AdultIsolatedStore
import com.kazistube.adultmode.security.AdultModeSecurityManager
import com.kazistube.adultmode.security.AgeAssuranceProvider
import com.example.data.db.KazisTubeDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdultModeSecurityTest {

    private lateinit var context: Context
    private var fakeNowMs = 1_750_000_000_000L

    private val verifiedProvider = object : AgeAssuranceProvider {
        override fun evaluate(
            context: Context,
            storedVerified: Boolean,
            storedProviderHost: String,
            storedExpiresAtMs: Long,
            nowMs: Long,
        ): AdultEligibilityResult {
            return if (storedVerified && storedExpiresAtMs > nowMs) {
                AdultEligibilityResult.VerifiedAdult(storedProviderHost, storedExpiresAtMs)
            } else {
                AdultEligibilityResult.PendingExternalVerification("Verification required")
            }
        }
    }

    private val supervisedProvider = object : AgeAssuranceProvider {
        override fun evaluate(
            context: Context,
            storedVerified: Boolean,
            storedProviderHost: String,
            storedExpiresAtMs: Long,
            nowMs: Long,
        ): AdultEligibilityResult = AdultEligibilityResult.DeniedSupervised("Supervised account")
    }

    private val underageProvider = object : AgeAssuranceProvider {
        override fun evaluate(
            context: Context,
            storedVerified: Boolean,
            storedProviderHost: String,
            storedExpiresAtMs: Long,
            nowMs: Long,
        ): AdultEligibilityResult = AdultEligibilityResult.DeniedUnderage("Under 18")
    }

    @Before
    fun setup() {
        context = RuntimeEnvironment.getApplication()
        File(context.filesDir, "adult_isolated").deleteRecursively()
        fakeNowMs = 1_750_000_000_000L
    }

    @Test
    fun adultMode_isDisabledByDefault_andBlocksUnverifiedActivation() {
        val mgr = AdultModeSecurityManager(context, clock = { fakeNowMs })
        assertFalse(mgr.isEnabled())
        assertFalse(mgr.isConfigured())
        assertFalse(mgr.isSessionValid())
        assertTrue(mgr.evaluateEligibility() is AdultEligibilityResult.PendingExternalVerification)

        val res = mgr.activateModule("StrongPass#42", confirmAdult18Plus = true)
        assertTrue(res.isFailure)
        assertFalse(mgr.isEnabled())
    }

    @Test
    fun supervisedAndUnderageAccounts_areStrictlyDenied() {
        val supMgr = AdultModeSecurityManager(context, ageProvider = supervisedProvider, clock = { fakeNowMs })
        assertTrue(supMgr.evaluateEligibility() is AdultEligibilityResult.DeniedSupervised)
        assertTrue(supMgr.activateModule("StrongPass#42", true).isFailure)

        val underMgr = AdultModeSecurityManager(context, ageProvider = underageProvider, clock = { fakeNowMs })
        assertTrue(underMgr.evaluateEligibility() is AdultEligibilityResult.DeniedUnderage)
        assertTrue(underMgr.activateModule("StrongPass#42", true).isFailure)
    }

    @Test
    fun expiredVerification_failsClosed() {
        val mgr = AdultModeSecurityManager(context, ageProvider = verifiedProvider, clock = { fakeNowMs })
        mgr.storeAgeVerificationAttestation(true, "verify.example.com", fakeNowMs + 60_000L).getOrThrow()
        mgr.activateModule("StrongPass#42", confirmAdult18Plus = true).getOrThrow()
        assertTrue(mgr.isEnabled())
        assertTrue(mgr.isSessionValid())

        // Advance past attestation expiry
        fakeNowMs += 120_000L
        assertFalse(mgr.isEnabled())
        assertFalse(mgr.isSessionValid())
    }

    @Test
    fun credentialStrengthRules_rejectWeakPasswords() {
        val mgr = AdultModeSecurityManager(context, ageProvider = verifiedProvider, clock = { fakeNowMs })
        assertNotNull(mgr.validateCredentialStrength("1234"))
        assertNotNull(mgr.validateCredentialStrength("password"))
        assertNotNull(mgr.validateCredentialStrength("12345678"))
        assertNotNull(mgr.validateCredentialStrength("aaaaaaaaaa"))
        assertNull(mgr.validateCredentialStrength("SafeKey!99"))
    }

    @Test
    fun failedAuth_triggersEscalatingLockout_andNoSecretsStoredOrLogged() {
        val mgr = AdultModeSecurityManager(context, ageProvider = verifiedProvider, clock = { fakeNowMs })
        mgr.storeAgeVerificationAttestation(true, "verify.example.com", fakeNowMs + 3_600_000L).getOrThrow()
        val secretPass = "UltraSafe#987"
        mgr.activateModule(secretPass, confirmAdult18Plus = true).getOrThrow()
        mgr.lockSession("TEST_LOCK")

        // Confirm raw encrypted state file never contains plaintext password
        val stateFile = File(mgr.isolatedRootDir, "security_state.enc")
        assertTrue(stateFile.exists())
        assertFalse(String(stateFile.readBytes(), Charsets.ISO_8859_1).contains(secretPass))

        // 2 wrong attempts -> InvalidCredential
        assertTrue(mgr.authenticate("WrongPass1") is AdultAuthResult.InvalidCredential)
        assertTrue(mgr.authenticate("WrongPass2") is AdultAuthResult.InvalidCredential)
        // 3rd wrong attempt -> LockedOut (30s)
        val locked = mgr.authenticate("WrongPass3")
        assertTrue(locked is AdultAuthResult.LockedOut)
        assertTrue((locked as AdultAuthResult.LockedOut).retryAfterSeconds >= 25L)

        // Even correct password is blocked during lockout
        assertTrue(mgr.authenticate(secretPass) is AdultAuthResult.LockedOut)

        // Security audit events never contain the password or wrong inputs
        val codes = mgr.getSecurityEvents().map { it.eventCode }
        assertTrue(codes.contains("LOCKOUT_TRIGGERED"))
        assertFalse(codes.any { it.contains("WrongPass") || it.contains(secretPass) })

        // Wait past lockout -> succeeds
        fakeNowMs += 31_000L
        assertTrue(mgr.authenticate(secretPass) is AdultAuthResult.Success)
        assertTrue(mgr.isSessionValid())
    }

    @Test
    fun sessionTimeout_andAppRestart_requireFreshAuth() {
        val mgr = AdultModeSecurityManager(context, ageProvider = verifiedProvider, clock = { fakeNowMs })
        mgr.storeAgeVerificationAttestation(true, "verify.example.com", fakeNowMs + 3_600_000L).getOrThrow()
        mgr.activateModule("StrongPass#42", true).getOrThrow()
        assertTrue(mgr.isSessionValid())

        // Timeout expires (default 120s)
        fakeNowMs += 125_000L
        assertFalse(mgr.isSessionValid())

        // Fresh sign-in
        assertTrue(mgr.authenticate("StrongPass#42") is AdultAuthResult.Success)
        assertTrue(mgr.isSessionValid())

        // Simulated process restart -> new manager instance starts locked!
        val restarted = AdultModeSecurityManager(context, ageProvider = verifiedProvider, clock = { fakeNowMs })
        assertFalse(restarted.isSessionValid())
    }

    @Test
    fun changeCredential_requiresOldPass_andInvalidatesSession_andDisableWipesData() {
        val mgr = AdultModeSecurityManager(context, ageProvider = verifiedProvider, clock = { fakeNowMs })
        val store = AdultIsolatedStore(mgr)
        mgr.storeAgeVerificationAttestation(true, "verify.example.com", fakeNowMs + 3_600_000L).getOrThrow()
        mgr.activateModule("OldPass#123", true).getOrThrow()

        store.addDirectorySite("Safe Example", "https://example.com").getOrThrow()
        store.recordHistory("Safe Example", "https://example.com")

        // Wrong current credential rejected
        assertTrue(mgr.changeCredential("BadOld#111", "NewPass#456").isFailure)
        // Correct change invalidates session
        mgr.changeCredential("OldPass#123", "NewPass#456").getOrThrow()
        assertFalse(mgr.isSessionValid())

        // Old credential no longer works; new credential unlocks
        assertTrue(mgr.authenticate("OldPass#123") is AdultAuthResult.InvalidCredential)
        assertTrue(mgr.authenticate("NewPass#456") is AdultAuthResult.Success)

        // Disable & wipe removes isolated records and blocks further access
        mgr.disableModule(wipeIsolatedData = true).getOrThrow()
        assertFalse(mgr.isEnabled())
        assertFalse(mgr.isSessionValid())
        assertTrue(store.getDirectorySites().isEmpty())
        assertTrue(store.getHistory().isEmpty())
    }

    @Test
    fun isolatedStore_blocksUnsafeUrls_createsNomedia_andStaysOutOfNormalRoomDb() = runBlocking {
        val mgr = AdultModeSecurityManager(context, ageProvider = verifiedProvider, clock = { fakeNowMs })
        val store = AdultIsolatedStore(mgr)
        mgr.storeAgeVerificationAttestation(true, "verify.example.com", fakeNowMs + 3_600_000L).getOrThrow()
        mgr.activateModule("StrongPass#42", true).getOrThrow()

        assertTrue(File(mgr.isolatedRootDir, ".nomedia").exists())
        assertTrue(File(store.isolatedDownloadsDir, ".nomedia").exists())
        assertTrue(File(store.isolatedCacheDir, ".nomedia").exists())

        // Reject unsafe schemes, insecure HTTP, loopback/private IPs, and blocked keywords
        assertNull(AdultIsolatedStore.normalizeHttpsUrl("http://example.com"))
        assertNull(AdultIsolatedStore.normalizeHttpsUrl("javascript:alert(1)"))
        assertNull(AdultIsolatedStore.normalizeHttpsUrl("file:///etc/passwd"))
        assertNull(AdultIsolatedStore.normalizeHttpsUrl("https://localhost/test"))
        assertNull(AdultIsolatedStore.normalizeHttpsUrl("https://192.168.1.10/test"))
        assertTrue(store.addDirectorySite("Blocked", "https://phishing-test.example.com").isFailure)

        // Valid HTTPS entry saved strictly in isolated encrypted store, never in normal Room DB
        store.addDirectorySite("Example", "https://example.com").getOrThrow()
        store.recordHistory("Example", "https://example.com")
        assertEquals(1, store.getDirectorySites().size)
        assertEquals(1, store.getHistory().size)

        val normalDb = KazisTubeDatabase.getInstance(context)
        assertTrue(normalDb.historyDao().observeRecent().first().isEmpty())
        assertTrue(normalDb.bookmarkDao().observeAll().first().isEmpty())
        assertTrue(normalDb.downloadDao().observeAll().first().isEmpty())
    }

    @Test
    fun brandLogoAssets_existAndOldWebpLauncherRemoved() {
        val resIdLogo = context.resources.getIdentifier("img_kazistube_logo", "drawable", context.packageName)
        val resIdNotif = context.resources.getIdentifier("ic_notification_kazistube", "drawable", context.packageName)
        assertTrue("img_kazistube_logo must exist", resIdLogo != 0)
        assertTrue("ic_notification_kazistube must exist", resIdNotif != 0)
        val resRoot = if (File("src/main/res").exists()) File("src/main/res") else File("app/src/main/res")
        assertFalse(File(resRoot, "mipmap-xxxhdpi/ic_launcher.webp").exists())
        assertTrue(File(resRoot, "mipmap-xxxhdpi/ic_launcher.png").exists())
        assertTrue(File(resRoot, "mipmap-xxxhdpi/ic_launcher_round.png").exists())
    }
}
