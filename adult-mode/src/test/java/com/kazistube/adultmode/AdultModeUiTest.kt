package com.kazistube.adultmode

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.kazistube.adultmode.data.AdultEligibilityResult
import com.kazistube.adultmode.data.AdultIsolatedStore
import com.kazistube.adultmode.data.AdultRegistrationDraft
import com.kazistube.adultmode.security.AdultModeSecurityManager
import com.kazistube.adultmode.security.AgeAssuranceProvider
import com.kazistube.adultmode.security.FailClosedAgeAssuranceProvider
import com.kazistube.adultmode.ui.AdultModeFeature
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AdultModeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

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
    fun simplifiedRegistration_removesEmailOtpAndUnnecessaryFields_andEnforcesAgeAssurance() {
        val mgr = AdultModeSecurityManager(context, FailClosedAgeAssuranceProvider) { fakeNowMs }
        val store = AdultIsolatedStore(mgr)

        composeRule.setContent {
            AdultModeFeature(
                security = mgr,
                isolatedStore = store,
                isUnlocked = false,
                onAuthenticated = {},
                onLockAndClose = {},
                onShowMessage = {},
            )
        }

        composeRule.onNodeWithText("Separate, Encrypted Private Space").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_intro_continue_button").performScrollTo().performClick()

        // Confirm Email, OTP, Father's Name, NID, and Passport fields are completely gone
        assertTrue(composeRule.onAllNodesWithText("Email", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("OTP", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Pending Verify", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Father's Name", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("NID", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Passport", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())

        // Fill only the 4 required fields + 18+ declaration
        composeRule.onNodeWithTag("adult_reg_full_name").performScrollTo().performTextInput("Adult Owner")
        composeRule.onNodeWithTag("adult_reg_dob").performScrollTo().performTextInput("1995-05-10")
        composeRule.onNodeWithTag("adult_reg_pin").performScrollTo().performTextInput("839204")
        composeRule.onNodeWithTag("adult_reg_confirm_pin").performScrollTo().performTextInput("839204")
        composeRule.onNodeWithTag("adult_reg_18plus_checkbox").performScrollTo().performClick()
        composeRule.onNodeWithTag("adult_reg_submit_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Fail-closed age assurance still prevents bypass — routes cleanly to retryable Eligibility screen
        composeRule.onNodeWithText("Additional Age Verification Required").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_eligibility_retry_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("adult_eligibility_edit_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun simplifiedRegistration_activatesImmediatelyWhenAgeAssurancePasses() {
        var authenticated = false
        val mgr = AdultModeSecurityManager(context, verifiedProvider) { fakeNowMs }
        val store = AdultIsolatedStore(mgr)

        composeRule.setContent {
            AdultModeFeature(
                security = mgr,
                isolatedStore = store,
                isUnlocked = false,
                onAuthenticated = { authenticated = true },
                onLockAndClose = {},
                onShowMessage = {},
            )
        }

        composeRule.onNodeWithTag("adult_intro_continue_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("adult_reg_full_name").performScrollTo().performTextInput("Adult Owner")
        composeRule.onNodeWithTag("adult_reg_dob").performScrollTo().performTextInput("1995-05-10")
        composeRule.onNodeWithTag("adult_reg_pin").performScrollTo().performTextInput("839204")
        composeRule.onNodeWithTag("adult_reg_confirm_pin").performScrollTo().performTextInput("839204")
        composeRule.onNodeWithTag("adult_reg_18plus_checkbox").performScrollTo().performClick()
        composeRule.onNodeWithTag("adult_reg_submit_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertTrue(authenticated)
        assertTrue(mgr.isEnabled())
        assertTrue(mgr.isSessionValid())
    }

    @Test
    fun pinLockScreen_showsWrongPinErrorAndTogglesVisibility() {
        val mgr = AdultModeSecurityManager(context, verifiedProvider) { fakeNowMs }
        mgr.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1992-03-10", "839204", "839204", confirmAdult18Plus = true)
        ).getOrThrow()
        mgr.lockSession("TEST")
        val store = AdultIsolatedStore(mgr)

        composeRule.setContent {
            AdultModeFeature(
                security = mgr,
                isolatedStore = store,
                isUnlocked = false,
                onAuthenticated = {},
                onLockAndClose = {},
                onShowMessage = {},
            )
        }

        composeRule.onNodeWithText("Enter Your Private PIN").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_lock_pin_toggle").performClick()
        composeRule.onNodeWithTag("adult_lock_pin_input").performTextInput("111112")
        composeRule.onNodeWithTag("adult_unlock_button").performClick()

        composeRule.onNodeWithText("Incorrect PIN. 2 attempt(s) remaining before lockout.")
            .assertIsDisplayed()
    }

    @Test
    fun debugTestMode_autoEntersWithVisibleBannerAndNeverFakesAgeVerification() {
        var authenticated = false
        val mgr = AdultModeSecurityManager(
            context = context,
            ageProvider = FailClosedAgeAssuranceProvider,
            clock = { fakeNowMs },
            allowTestMode = true,
        )
        val store = AdultIsolatedStore(mgr)

        composeRule.setContent {
            AdultModeFeature(
                security = mgr,
                isolatedStore = store,
                isUnlocked = false,
                autoEnterTestMode = true,
                onAuthenticated = { authenticated = true },
                onLockAndClose = {},
                onShowMessage = {},
            )
        }
        composeRule.waitForIdle()

        assertTrue(authenticated)
        assertTrue(mgr.isTestModeSessionActive())
        assertTrue(mgr.isSessionValid())
        assertTrue(mgr.evaluateEligibility() is AdultEligibilityResult.VerificationRequired)
        composeRule.onNodeWithTag("adult_test_mode_banner").assertIsDisplayed()
        composeRule.onNodeWithText("TEST MODE").assertIsDisplayed()
        composeRule.onNodeWithText("Age NOT verified", substring = true).assertIsDisplayed()
    }

    @Test
    fun releaseSimulation_hidesTestModeButtonAndIgnoresAutoEnter() {
        var authenticated = false
        val mgr = AdultModeSecurityManager(
            context = context,
            ageProvider = FailClosedAgeAssuranceProvider,
            clock = { fakeNowMs },
            allowTestMode = false,
        )
        val store = AdultIsolatedStore(mgr)

        composeRule.setContent {
            AdultModeFeature(
                security = mgr,
                isolatedStore = store,
                isUnlocked = false,
                autoEnterTestMode = true,
                onAuthenticated = { authenticated = true },
                onLockAndClose = {},
                onShowMessage = {},
            )
        }
        composeRule.waitForIdle()

        assertTrue(!authenticated)
        assertTrue(!mgr.isTestModeSessionActive())
        assertTrue(composeRule.onAllNodesWithText("TEST MODE", substring = true).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("Separate, Encrypted Private Space").assertIsDisplayed()
    }
}
