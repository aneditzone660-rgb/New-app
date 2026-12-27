package com.kazistube.adultmode

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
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

    @Test
    fun adultBrowser_controlsHttpBlockAndMultiTabWorkflow() {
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
                onAuthenticated = {},
                onLockAndClose = {},
                onShowMessage = {},
            )
        }
        composeRule.waitForIdle()

        // All essential browser controls are rendered and interactive
        composeRule.onNodeWithTag("adult_browser_home_button").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_browser_url_input").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_browser_go_button").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_browser_tabs_button").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_browser_menu_button").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_browser_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_browser_forward_button").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_browser_reload_button").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_browser_bookmark_button").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_browser_lock_button").assertIsDisplayed()

        // Entering insecure HTTP URL shows visible error banner instead of failing silently
        composeRule.onNodeWithTag("adult_browser_url_input").performTextInput("http://example.org")
        composeRule.onNodeWithTag("adult_browser_go_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("adult_browser_error_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Insecure HTTP links are blocked", substring = true).assertIsDisplayed()

        // Multi-tab workflow: open Tabs, add new tab, verify tab count becomes 2
        composeRule.onNodeWithTag("adult_browser_tabs_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("adult_new_tab_fab").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2").assertIsDisplayed()

        // Return to Tabs, close second tab, verify tab count returns to 1
        composeRule.onNodeWithTag("adult_browser_tabs_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("adult_tab_close_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1 open tab(s)").assertIsDisplayed()
    }

    @Test
    fun adultWebsitesSection_shortcutsSearchCategoryAddAndInBrowserNavigation() {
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
                onAuthenticated = {},
                onLockAndClose = {},
                onShowMessage = {},
            )
        }
        composeRule.waitForIdle()

        // Never auto-opens any website on entering Adult Mode
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasTestTag("adult_websites_section"))
        composeRule.onNodeWithTag("adult_websites_section").assertIsDisplayed()
        composeRule.onNodeWithText("Adult Websites").assertIsDisplayed()

        // Search filters shortcuts accurately
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasTestTag("adult_websites_search"))
        composeRule.onNodeWithTag("adult_websites_search").performTextInput("archive")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasText("Internet Archive"))
        composeRule.onNodeWithText("Internet Archive").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Wikipedia").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasTestTag("adult_websites_search_clear"))
        composeRule.onNodeWithTag("adult_websites_search_clear").performClick()
        composeRule.waitForIdle()

        // Category chip filters shortcuts accurately
        composeRule.onNodeWithTag("adult_websites_cat_education").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasText("Planned Parenthood"))
        composeRule.onNodeWithText("Planned Parenthood").assertIsDisplayed()
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasTestTag("adult_websites_cat_all"))
        composeRule.onNodeWithTag("adult_websites_cat_all").performClick()
        composeRule.waitForIdle()

        // Add custom HTTPS shortcut right from the homepage section
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasTestTag("adult_websites_add_button"))
        composeRule.onNodeWithTag("adult_websites_add_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("adult_site_editor_title").performTextInput("Example Guide")
        composeRule.onNodeWithTag("adult_site_editor_url").performTextInput("https://example.org")
        composeRule.onNodeWithTag("adult_site_editor_save").performClick()
        composeRule.waitForIdle()

        // Search the newly added shortcut and tap to open inside the Adult Browser WebView
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasTestTag("adult_websites_search"))
        composeRule.onNodeWithTag("adult_websites_search").performTextInput("Example Guide")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasText("example.org") and hasClickAction())
        composeRule.onNode(hasText("example.org") and hasClickAction()).performClick()
        composeRule.waitForIdle()

        // Home section disappears and browser URL input shows the navigated HTTPS URL
        assertTrue(composeRule.onAllNodesWithText("Adult Websites").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("adult_browser_url_input").assertTextContains("https://example.org")
    }

    @Test
    fun adultWebsitesSection_favoritesAndNotVerifiedStatusWork() {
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
                onAuthenticated = {},
                onLockAndClose = {},
                onShowMessage = {},
            )
        }
        composeRule.waitForIdle()

        // Verify button is visible and enabled; starter sites start as "Not verified"
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasTestTag("adult_websites_verify_all"))
        composeRule.onNodeWithTag("adult_websites_verify_all")
            .assertIsDisplayed()
            .assertIsEnabled()

        val archiveSite = store.getDirectorySites().first { it.title == "Internet Archive" }
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasTestTag("adult_shortcut_card_${archiveSite.id}"))
        composeRule.onNode(
            hasTestTag("adult_shortcut_card_${archiveSite.id}") and hasText("Not verified")
        ).assertIsDisplayed()

        // Star the shortcut and confirm persistence in isolated store
        composeRule.onNodeWithTag("adult_shortcut_fav_${archiveSite.id}").performClick()
        composeRule.waitForIdle()
        assertTrue(store.getDirectorySites().first { it.id == archiveSite.id }.isFavorite)

        // Favorites filter chip displays only favorited shortcut(s)
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasTestTag("adult_websites_search"))
        composeRule.onNodeWithTag("adult_websites_cat_favorites")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("adult_websites_cat_favorites").assertIsSelected()
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasTestTag("adult_shortcut_card_${archiveSite.id}"))
        composeRule.onNode(
            hasTestTag("adult_shortcut_card_${archiveSite.id}") and hasText("Internet Archive")
        ).assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Wikipedia").fetchSemanticsNodes().isEmpty())

        // In All view, pinned Favorites section also shows the starred shortcut
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasTestTag("adult_websites_cat_all"))
        composeRule.onNodeWithTag("adult_websites_cat_all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("adult_browser_home_list")
            .performScrollToNode(hasTestTag("adult_fav_shortcut_card_${archiveSite.id}"))
        composeRule.onNodeWithTag("adult_fav_shortcut_card_${archiveSite.id}").assertIsDisplayed()
    }
}
