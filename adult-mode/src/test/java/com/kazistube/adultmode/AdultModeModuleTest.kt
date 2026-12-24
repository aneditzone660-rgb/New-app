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
import com.kazistube.adultmode.security.EmailOtpProvider
import com.kazistube.adultmode.security.EmailOtpSendResult
import com.kazistube.adultmode.security.EmailOtpVerifyResult
import com.kazistube.adultmode.security.FailClosedAgeAssuranceProvider
import com.kazistube.adultmode.security.HttpEmailOtpProvider
import com.kazistube.adultmode.security.UnconfiguredEmailOtpProvider
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlinx.coroutines.runBlocking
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

    private fun testOtpProvider(expectedCode: String = "482913"): EmailOtpProvider = object : EmailOtpProvider {
        override val isConfigured: Boolean = true
        override suspend fun sendOtp(email: String): EmailOtpSendResult {
            return EmailOtpSendResult.Sent(expiresInSeconds = 300, cooldownSeconds = 60)
        }

        override suspend fun verifyOtp(email: String, code: String): EmailOtpVerifyResult {
            return if (code == expectedCode) {
                EmailOtpVerifyResult.Verified(email, fakeNowMs)
            } else {
                EmailOtpVerifyResult.InvalidCode(4, "Incorrect code")
            }
        }
    }

    private suspend fun verifyEmail(mgr: AdultModeSecurityManager, email: String, code: String = "482913") {
        assertTrue(mgr.sendEmailOtp(email) is EmailOtpSendResult.Sent)
        assertTrue(mgr.verifyEmailOtp(email, code) is EmailOtpVerifyResult.Verified)
        assertTrue(mgr.isEmailVerifiedFor(email))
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
    fun emailOtp_unconfiguredProvider_failsHonestlyWithoutBypass() = runBlocking {
        val mgr = AdultModeSecurityManager(context, verifiedProvider, UnconfiguredEmailOtpProvider) { fakeNowMs }
        assertFalse(mgr.isEmailOtpConfigured)
        val send = mgr.sendEmailOtp("user@example.com")
        assertTrue(send is EmailOtpSendResult.NotConfigured)
        val verify = mgr.verifyEmailOtp("user@example.com", "123456")
        assertTrue(verify is EmailOtpVerifyResult.Failed)
        assertFalse(mgr.isEmailVerifiedFor("user@example.com"))
    }

    @Test
    fun emailOtp_cooldown_invalidAttemptsLockout_expiry_andEmailChangeReset() = runBlocking {
        val mgr = AdultModeSecurityManager(context, verifiedProvider, testOtpProvider("482913")) { fakeNowMs }

        // Invalid email rejected
        assertTrue(mgr.sendEmailOtp("not-an-email") is EmailOtpSendResult.Failed)

        // Valid send starts 60s resend cooldown
        assertTrue(mgr.sendEmailOtp("adult@example.com") is EmailOtpSendResult.Sent)
        assertTrue(mgr.sendEmailOtp("adult@example.com") is EmailOtpSendResult.Cooldown)

        // Non-6-digit code rejected immediately
        assertTrue(mgr.verifyEmailOtp("adult@example.com", "12a4") is EmailOtpVerifyResult.InvalidCode)

        // 5 wrong attempts trigger lockout
        repeat(4) {
            assertTrue(mgr.verifyEmailOtp("adult@example.com", "000000") is EmailOtpVerifyResult.InvalidCode)
        }
        assertTrue(mgr.verifyEmailOtp("adult@example.com", "000000") is EmailOtpVerifyResult.LockedOut)

        // After cooldown expires, resend works; wait past 5m expiry -> Expired
        fakeNowMs += 61_000L
        assertTrue(mgr.sendEmailOtp("adult@example.com") is EmailOtpSendResult.Sent)
        fakeNowMs += 301_000L
        assertTrue(mgr.verifyEmailOtp("adult@example.com", "482913") is EmailOtpVerifyResult.Expired)

        // Fresh resend + right code -> VERIFIED
        assertTrue(mgr.sendEmailOtp("adult@example.com") is EmailOtpSendResult.Sent)
        assertTrue(mgr.verifyEmailOtp("adult@example.com", "482913") is EmailOtpVerifyResult.Verified)
        assertTrue(mgr.isEmailVerifiedFor("adult@example.com"))
        assertFalse(mgr.isEmailVerifiedFor("other@example.com"))

        // Reusing an already verified OTP is rejected
        assertTrue(mgr.verifyEmailOtp("adult@example.com", "482913") is EmailOtpVerifyResult.Failed)

        // Changing email clears verification immediately
        mgr.clearEmailVerification()
        assertFalse(mgr.isEmailVerifiedFor("adult@example.com"))
    }

    @Test
    fun httpEmailOtpProvider_mapsSendAndVerifyStatusCodesProperly() = runBlocking {
        var nextCode = 503
        var nextBody = """{"sent":false,"message":"Missing SMTP_HOST"}"""
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(nextCode)
                    .message("Mock")
                    .body(nextBody.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val provider = HttpEmailOtpProvider("https://otp.example.org", mockClient)

        // 503 -> NotConfigured
        assertTrue(provider.sendOtp("a@example.com") is EmailOtpSendResult.NotConfigured)

        // 200 -> Sent with 300s default expiry
        nextCode = 200
        nextBody = """{"sent":true}"""
        val sent = provider.sendOtp("a@example.com") as EmailOtpSendResult.Sent
        assertEquals(300, sent.expiresInSeconds)
        assertEquals(60, sent.cooldownSeconds)

        // 429 -> Cooldown
        nextCode = 429
        nextBody = """{"sent":false,"retryAfterSeconds":45,"message":"Wait 45s"}"""
        val cooldown = provider.sendOtp("a@example.com") as EmailOtpSendResult.Cooldown
        assertEquals(45L, cooldown.retryAfterSeconds)

        // 410 -> Expired (also covers reused challenge)
        nextCode = 410
        nextBody = """{"verified":false,"message":"Code already used"}"""
        assertTrue(provider.verifyOtp("a@example.com", "123456") is EmailOtpVerifyResult.Expired)

        // 200 verify -> Verified
        nextCode = 200
        nextBody = """{"verified":true,"message":"Email verified successfully."}"""
        assertTrue(provider.verifyOtp("a@example.com", "123456") is EmailOtpVerifyResult.Verified)
    }

    @Test
    fun registration_requiresVerifiedEmail_and18PlusConfirmation() = runBlocking {
        val mgr = AdultModeSecurityManager(context, verifiedProvider, testOtpProvider()) { fakeNowMs }

        // Blocked without email OTP verification
        val unverified = mgr.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1995-01-01", "owner@example.com", "749281", "749281", confirmAdult18Plus = true)
        )
        assertTrue(unverified.isFailure)

        // Verify email, then block without explicit 18+ confirmation
        verifyEmail(mgr, "owner@example.com")
        val noConfirm = mgr.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1995-01-01", "owner@example.com", "749281", "749281", confirmAdult18Plus = false)
        )
        assertTrue(noConfirm.isFailure)
        assertFalse(mgr.hasAnyAccountData())
    }

    @Test
    fun emailVerifiedAlone_doesNotProveAdulthood_andCreatesNoPermanentPendingState() = runBlocking {
        val mgr = AdultModeSecurityManager(context, FailClosedAgeAssuranceProvider, testOtpProvider()) { fakeNowMs }
        verifyEmail(mgr, "adult@example.com")

        val res = mgr.registerProfileAndPin(
            AdultRegistrationDraft("Adult User", "1994-05-10", "adult@example.com", "839204", "839204", confirmAdult18Plus = true)
        ).getOrThrow()

        assertTrue(res is AdultRegistrationOutcome.EligibilityNotMet)
        val outcome = res as AdultRegistrationOutcome.EligibilityNotMet
        assertTrue(outcome.emailVerified)
        assertTrue(outcome.retryable)
        assertFalse(mgr.isEnabled())
        assertFalse(mgr.isSessionValid())
        assertFalse(mgr.hasAnyAccountData())
    }

    @Test
    fun introFlag_disableKeepAccount_reEnableWithPin_andFullDelete() = runBlocking {
        val mgr = AdultModeSecurityManager(context, verifiedProvider, testOtpProvider()) { fakeNowMs }
        assertFalse(mgr.hasSeenIntro())
        mgr.markIntroSeen()
        assertTrue(mgr.hasSeenIntro())

        verifyEmail(mgr, "owner@example.com")
        mgr.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1992-03-10", "owner@example.com", "839204", "839204", confirmAdult18Plus = true)
        ).getOrThrow()
        assertTrue(mgr.isEnabled())
        assertEquals("owner@example.com", mgr.getAuthenticatedProfileSummary()?.email)
        assertTrue(mgr.getAuthenticatedProfileSummary()?.emailVerified == true)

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
    fun categories_directoryLogoDescriptionEnabled_andSearchCrud() = runBlocking {
        val mgr = AdultModeSecurityManager(context, verifiedProvider, testOtpProvider()) { fakeNowMs }
        verifyEmail(mgr, "owner@example.com")
        mgr.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1991-06-05", "owner@example.com", "948271", "948271", confirmAdult18Plus = true)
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
    fun bookmarksHistorySettings_andIsolatedDownloadExportWork() = runBlocking {
        val mgr = AdultModeSecurityManager(context, verifiedProvider, testOtpProvider()) { fakeNowMs }
        verifyEmail(mgr, "owner@example.com")
        mgr.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1990-01-01", "owner@example.com", "739182", "739182", confirmAdult18Plus = true)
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
}
