package com.kazistube.adultmode

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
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
import com.kazistube.adultmode.ui.AdultModeFeature
import org.junit.After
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
    fun introNavigatesToRegistration_andEnforcesConsentValidation() {
        val mgr = AdultModeSecurityManager(context, verifiedProvider) { fakeNowMs }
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

        // Intro screen visible first
        composeRule.onNodeWithText("Separate, Encrypted Private Space").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_intro_continue_button").performScrollTo().performClick()

        // Registration screen validates missing consent
        composeRule.onNodeWithTag("adult_reg_full_name").performScrollTo().performTextInput("Test Owner")
        composeRule.onNodeWithTag("adult_reg_dob").performScrollTo().performTextInput("1995-05-10")
        composeRule.onNodeWithTag("adult_reg_pin").performScrollTo().performTextInput("839204")
        composeRule.onNodeWithTag("adult_reg_confirm_pin").performScrollTo().performTextInput("839204")
        composeRule.onNodeWithTag("adult_reg_submit_button").performScrollTo().performClick()

        composeRule.onNodeWithText("Please review and accept the privacy notice and consent to continue.")
            .assertIsDisplayed()
    }

    @Test
    fun pinLockScreen_showsWrongPinErrorAndTogglesVisibility() {
        val mgr = AdultModeSecurityManager(context, verifiedProvider) { fakeNowMs }
        mgr.registerProfileAndPin(
            AdultRegistrationDraft("Owner", "1992-03-10", "", "839204", "839204", privacyConsentAccepted = true)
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
}
