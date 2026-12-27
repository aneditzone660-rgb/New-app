package com.kazistube.adultmode.data

import java.util.UUID

/**
 * Navigation routes strictly inside the isolated :adult-mode module.
 * Never exposed to normal app navigation, shortcuts, or external intents.
 */
enum class AdultModeRoute {
    INTRO,
    REGISTRATION,
    ELIGIBILITY,
    PIN_LOCK,
    BROWSER_HOME,
    DIRECTORY,
    TABS,
    BOOKMARKS,
    HISTORY,
    DOWNLOADS,
    SETTINGS,
    CHANGE_PIN,
    DISABLE_CONFIRM,
    DELETE_ACCOUNT_CONFIRM,
}

data class AdultDirectorySite(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val logoUrl: String = "",
    val description: String = "",
    val category: String = "General",
    val enabled: Boolean = true,
    val isFavorite: Boolean = false,
    val addedAtMs: Long = System.currentTimeMillis(),
)

sealed class AdultSiteAvailability {
    data object Unchecked : AdultSiteAvailability()
    data object Checking : AdultSiteAvailability()
    data class Reachable(val httpCode: Int) : AdultSiteAvailability()
    data class Restricted(val httpCode: Int, val reason: String) : AdultSiteAvailability()
    data class Unavailable(val reason: String) : AdultSiteAvailability()
}

data class AdultBookmarkEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val category: String = "General",
    val addedAtMs: Long = System.currentTimeMillis(),
)

data class AdultHistoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val visitedAtMs: Long = System.currentTimeMillis(),
)

data class AdultIsolatedDownloadEntry(
    val fileName: String,
    val sizeBytes: Long,
    val modifiedAtMs: Long,
    val mimeType: String = "application/octet-stream",
)

data class AdultBrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Tab",
    val url: String = "",
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val lastError: String? = null,
)

data class AdultModeSettings(
    val blockThirdPartyCookies: Boolean = true,
    val javaScriptEnabled: Boolean = true,
    val ownerManagementMode: Boolean = false,
    val searchEngineBaseUrl: String = "https://duckduckgo.com/?q=",
    val safeBrowsingEnabled: Boolean = true,
)

data class AdultSecurityEvent(
    val timestampMs: Long,
    val eventCode: String,
)

/**
 * Simplified Adult Mode registration draft.
 * Contains ONLY the required fields: Full Name, Date of Birth (used in memory only),
 * Create PIN, Confirm PIN, and explicit 18+ declaration.
 */
data class AdultRegistrationDraft(
    val fullName: String,
    val dateOfBirthIso: String,
    val pin: String,
    val confirmPin: String,
    val confirmAdult18Plus: Boolean = false,
)

data class AdultProfileSummary(
    val fullName: String,
    val confirmAdult18Plus: Boolean = false,
)

sealed class AdultEligibilityResult {
    data class VerifiedAdult(val providerHost: String, val expiresAtEpochMs: Long) : AdultEligibilityResult()
    data class VerificationRequired(val reason: String) : AdultEligibilityResult()
    data class DeniedSupervised(val reason: String) : AdultEligibilityResult()
    data class DeniedUnderage(val reason: String) : AdultEligibilityResult()
    data class DeniedUnavailable(val reason: String) : AdultEligibilityResult()
}

sealed class AdultAuthResult {
    data class Success(val sessionToken: String, val expiresAtEpochMs: Long) : AdultAuthResult()
    data class LockedOut(val retryAfterSeconds: Long, val message: String) : AdultAuthResult()
    data class InvalidCredential(val remainingBeforeDelay: Int, val message: String) : AdultAuthResult()
    data class Denied(val message: String) : AdultAuthResult()
    data object NotConfigured : AdultAuthResult()
}

sealed class AdultRegistrationOutcome {
    data class Activated(val sessionToken: String) : AdultRegistrationOutcome()
    data class EligibilityNotMet(
        val calculatedAge: Int,
        val reason: String,
        val retryable: Boolean = true,
    ) : AdultRegistrationOutcome()
}

data class AdultBrowserIsolationStatus(
    val multiProfileSupported: Boolean,
    val profileName: String,
    val modeLabel: String,
    val details: String,
)

data class AdultActiveDownload(
    val id: String = UUID.randomUUID().toString(),
    val fileName: String,
    val url: String,
    val progressPercent: Int = 0,
    val status: String = "Downloading…",
    val isFinished: Boolean = false,
    val error: String? = null,
)
