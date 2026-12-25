package com.kazistube.adultmode.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.kazistube.adultmode.browser.AdultWebViewIsolation
import com.kazistube.adultmode.data.AdultIsolatedStore
import com.kazistube.adultmode.data.AdultModeRoute
import com.kazistube.adultmode.security.AdultModeSecurityManager
import com.kazistube.adultmode.ui.components.AdultTestModeBanner
import com.kazistube.adultmode.ui.screens.AdultBookmarksScreen
import com.kazistube.adultmode.ui.screens.AdultBrowserHomeScreen
import com.kazistube.adultmode.ui.screens.AdultChangePinScreen
import com.kazistube.adultmode.ui.screens.AdultDeleteAccountConfirmScreen
import com.kazistube.adultmode.ui.screens.AdultDirectoryScreen
import com.kazistube.adultmode.ui.screens.AdultDisableConfirmScreen
import com.kazistube.adultmode.ui.screens.AdultDownloadsScreen
import com.kazistube.adultmode.ui.screens.AdultEligibilityScreen
import com.kazistube.adultmode.ui.screens.AdultHistoryScreen
import com.kazistube.adultmode.ui.screens.AdultIntroScreen
import com.kazistube.adultmode.ui.screens.AdultPinLockScreen
import com.kazistube.adultmode.ui.screens.AdultRegistrationScreen
import com.kazistube.adultmode.ui.screens.AdultSettingsScreen
import com.kazistube.adultmode.ui.screens.AdultTabsScreen

/**
 * Public entry point composable for the isolated `:adult-mode` Android library module.
 * All 14 screens, navigation back stack, WebView isolation, and encrypted storage remain
 * completely encapsulated inside this module.
 */
@Composable
fun AdultModeFeature(
    security: AdultModeSecurityManager,
    isolatedStore: AdultIsolatedStore,
    isUnlocked: Boolean,
    isDarkTheme: Boolean = true,
    autoEnterTestMode: Boolean = false,
    onAuthenticated: () -> Unit,
    onLockAndClose: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var lastEligibilityReason by remember { mutableStateOf<String?>(null) }
    var isTestModeSession by remember { mutableStateOf(security.isTestModeSessionActive()) }
    val controller = remember(security, isolatedStore) {
        AdultModeController(
            security = security,
            isolatedStore = isolatedStore,
            scope = scope,
            onShowMessage = onShowMessage,
        )
    }

    val enterTestMode: () -> Unit = {
        security.enterTestModeSession()
            .onSuccess {
                isTestModeSession = true
                onAuthenticated()
                controller.syncWithUnlockState(true)
            }
            .onFailure { err ->
                onShowMessage(err.message ?: "TEST MODE is unavailable.")
            }
    }

    LaunchedEffect(isUnlocked, autoEnterTestMode) {
        if (!isUnlocked && autoEnterTestMode && security.isTestModeAvailable && !security.isSessionValid()) {
            enterTestMode()
        } else {
            isTestModeSession = security.isTestModeSessionActive()
            controller.syncWithUnlockState(isUnlocked)
        }
    }

    val handleLockAndExit = {
        isTestModeSession = false
        security.lockSession("USER_EXIT")
        AdultWebViewIsolation.clearIsolatedBrowserData(isolatedStore = isolatedStore)
        controller.clearSensitiveMemory()
        onLockAndClose()
    }

    val handleFullDeleteAndWipe = {
        isTestModeSession = false
        AdultWebViewIsolation.clearIsolatedBrowserData(isolatedStore = isolatedStore)
        AdultWebViewIsolation.deleteIsolatedProfileIfSupported()
        security.emergencyResetAndWipe()
        controller.clearSensitiveMemory()
        onShowMessage("Adult Mode account and isolated data permanently deleted.")
        onLockAndClose()
    }

    BackHandler {
        if (!controller.popBack()) {
            handleLockAndExit()
        }
    }

    AdultModeTheme(isDarkTheme = isDarkTheme) {
        Column(modifier = modifier.fillMaxSize()) {
            if (isTestModeSession && security.isTestModeAvailable) {
                AdultTestModeBanner(
                    onExitTestMode = handleLockAndExit,
                    modifier = Modifier.statusBarsPadding(),
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
            when (controller.currentRoute) {
                AdultModeRoute.INTRO -> AdultIntroScreen(
                    isolationStatus = controller.isolationStatus,
                    onContinue = {
                        security.markIntroSeen()
                        controller.navigate(AdultModeRoute.REGISTRATION)
                    },
                    onClose = handleLockAndExit,
                    onEnterTestMode = if (security.isTestModeAvailable) enterTestMode else null,
                )

                AdultModeRoute.REGISTRATION -> AdultRegistrationScreen(
                    security = security,
                    onActivated = {
                        lastEligibilityReason = null
                        onAuthenticated()
                        controller.syncWithUnlockState(true)
                    },
                    onEligibilityNotMet = { reason ->
                        lastEligibilityReason = reason
                        controller.navigate(AdultModeRoute.ELIGIBILITY)
                    },
                    onBack = {
                        if (!controller.popBack()) handleLockAndExit()
                    },
                    onShowMessage = onShowMessage,
                )

                AdultModeRoute.ELIGIBILITY -> AdultEligibilityScreen(
                    security = security,
                    lastReason = lastEligibilityReason,
                    onRetrySuccess = {
                        lastEligibilityReason = null
                        controller.navigate(
                            if (security.isConfigured()) AdultModeRoute.PIN_LOCK else AdultModeRoute.REGISTRATION,
                            clearStack = true,
                        )
                    },
                    onBackToRegistration = {
                        controller.navigate(AdultModeRoute.REGISTRATION, clearStack = true)
                    },
                    onDeleteAndReset = handleFullDeleteAndWipe,
                    onClose = handleLockAndExit,
                )

                AdultModeRoute.PIN_LOCK -> AdultPinLockScreen(
                    security = security,
                    onUnlocked = {
                        onAuthenticated()
                        controller.syncWithUnlockState(true)
                    },
                    onResetAndWipe = handleFullDeleteAndWipe,
                    onBack = handleLockAndExit,
                    onShowMessage = onShowMessage,
                )

                AdultModeRoute.BROWSER_HOME -> AdultBrowserHomeScreen(
                    controller = controller,
                    onLockAndClose = handleLockAndExit,
                    onShowMessage = onShowMessage,
                )

                AdultModeRoute.TABS -> AdultTabsScreen(
                    controller = controller,
                    onBack = { controller.popBack() },
                )

                AdultModeRoute.DIRECTORY -> AdultDirectoryScreen(
                    controller = controller,
                    onBack = { controller.popBack() },
                    onShowMessage = onShowMessage,
                )

                AdultModeRoute.BOOKMARKS -> AdultBookmarksScreen(
                    controller = controller,
                    onBack = { controller.popBack() },
                )

                AdultModeRoute.HISTORY -> AdultHistoryScreen(
                    controller = controller,
                    onBack = { controller.popBack() },
                )

                AdultModeRoute.DOWNLOADS -> AdultDownloadsScreen(
                    controller = controller,
                    onBack = { controller.popBack() },
                    onShowMessage = onShowMessage,
                )

                AdultModeRoute.SETTINGS -> AdultSettingsScreen(
                    controller = controller,
                    onLockNow = handleLockAndExit,
                    onBack = { controller.popBack() },
                    onShowMessage = onShowMessage,
                )

                AdultModeRoute.CHANGE_PIN -> AdultChangePinScreen(
                    controller = controller,
                    onPinChangedLock = {
                        security.lockSession("PIN_CHANGED")
                        controller.clearSensitiveMemory()
                        onShowMessage("Adult Mode locked. Sign in with your new PIN.")
                        onLockAndClose()
                    },
                    onBack = { controller.popBack() },
                    onShowMessage = onShowMessage,
                )

                AdultModeRoute.DISABLE_CONFIRM -> AdultDisableConfirmScreen(
                    onConfirmDisable = { keepAccount, wipeData ->
                        if (wipeData) {
                            AdultWebViewIsolation.clearIsolatedBrowserData(isolatedStore = isolatedStore)
                        }
                        security.disableModule(
                            wipeIsolatedData = wipeData,
                            keepAccountForReenable = keepAccount,
                        )
                        controller.clearSensitiveMemory()
                        onShowMessage(
                            if (wipeData) "Adult Mode disabled and isolated data wiped."
                            else "Adult Mode disabled and locked."
                        )
                        onLockAndClose()
                    },
                    onBack = { controller.popBack() },
                )

                AdultModeRoute.DELETE_ACCOUNT_CONFIRM -> AdultDeleteAccountConfirmScreen(
                    onConfirmDeleteAll = handleFullDeleteAndWipe,
                    onBack = { controller.popBack() },
                )
            }
            }
        }
    }
}
