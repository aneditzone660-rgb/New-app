package com.kazistube.adultmode.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kazistube.adultmode.browser.AdultWebViewIsolation
import com.kazistube.adultmode.data.AdultActiveDownload
import com.kazistube.adultmode.data.AdultBookmarkEntry
import com.kazistube.adultmode.data.AdultBrowserIsolationStatus
import com.kazistube.adultmode.data.AdultBrowserTab
import com.kazistube.adultmode.data.AdultDirectorySite
import com.kazistube.adultmode.data.AdultHistoryEntry
import com.kazistube.adultmode.data.AdultIsolatedDownloadEntry
import com.kazistube.adultmode.data.AdultIsolatedStore
import com.kazistube.adultmode.data.AdultModeRoute
import com.kazistube.adultmode.data.AdultModeSettings
import com.kazistube.adultmode.data.AdultProfileSummary
import com.kazistube.adultmode.data.AdultSecurityEvent
import com.kazistube.adultmode.data.AdultSiteAvailability
import com.kazistube.adultmode.security.AdultModeSecurityManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.OutputStream

/**
 * Isolated state controller for the `:adult-mode` feature module.
 * Owns internal navigation stack, tabs, encrypted repository snapshots, and downloads.
 * Zero state leaks to the normal KazisTube ViewModel or Room databases.
 */
internal class AdultModeController(
    val security: AdultModeSecurityManager,
    val isolatedStore: AdultIsolatedStore,
    private val scope: CoroutineScope,
    private val onShowMessage: (String) -> Unit,
    var onTabClosed: ((String) -> Unit)? = null,
    var onAllTabsCleared: (() -> Unit)? = null,
) {
    var currentRoute by mutableStateOf(resolveInitialRoute(false))
        private set

    private val backStack = mutableStateListOf<AdultModeRoute>()

    val tabs = mutableStateListOf(AdultBrowserTab())
    var activeTabId by mutableStateOf(tabs.first().id)
        private set

    var directory by mutableStateOf<List<AdultDirectorySite>>(emptyList())
        private set
    var categories by mutableStateOf<List<String>>(AdultIsolatedStore.DEFAULT_CATEGORIES)
        private set
    var bookmarks by mutableStateOf<List<AdultBookmarkEntry>>(emptyList())
        private set
    var history by mutableStateOf<List<AdultHistoryEntry>>(emptyList())
        private set
    var downloads by mutableStateOf<List<AdultIsolatedDownloadEntry>>(emptyList())
        private set
    val activeDownloads = mutableStateListOf<AdultActiveDownload>()
    var settings by mutableStateOf(AdultModeSettings())
        private set
    var profile by mutableStateOf<AdultProfileSummary?>(null)
        private set
    var securityEvents by mutableStateOf<List<AdultSecurityEvent>>(emptyList())
        private set
    var storageBytes by mutableLongStateOf(0L)
        private set
    var biometricEnabled by mutableStateOf(false)
        private set
    var sessionTimeoutSec by mutableIntStateOf(AdultModeSecurityManager.DEFAULT_TIMEOUT_SEC)
        private set
    var isolationStatus by mutableStateOf<AdultBrowserIsolationStatus>(
        AdultWebViewIsolation.getIsolationStatus()
    )
        private set

    private val downloadJobs = mutableMapOf<String, Job>()
    private val availabilityJobs = mutableMapOf<String, Job>()
    private val availabilitySemaphore = Semaphore(4)
    val siteAvailability = mutableStateMapOf<String, AdultSiteAvailability>()
    var isVerifyingAllSites by mutableStateOf(false)
        private set

    // Signal counter targeting a specific tab when forcing navigation (e.g. URL bar, bookmark, home)
    var webLoadCommandId by mutableIntStateOf(0)
        private set
    var webLoadCommandTabId by mutableStateOf<String?>(null)
        private set
    var webLoadCommandUrl by mutableStateOf<String?>(null)
        private set

    val activeTab: AdultBrowserTab
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()

    fun resolveInitialRoute(isUnlocked: Boolean): AdultModeRoute {
        return when {
            isUnlocked && security.isSessionValid() -> AdultModeRoute.BROWSER_HOME
            security.isEnabled() -> AdultModeRoute.PIN_LOCK
            security.isDisabledWithSavedAccount() -> AdultModeRoute.PIN_LOCK
            !security.hasSeenIntro() -> AdultModeRoute.INTRO
            else -> AdultModeRoute.REGISTRATION
        }
    }

    fun syncWithUnlockState(isUnlocked: Boolean) {
        if (isUnlocked && security.isSessionValid()) {
            refreshAll()
            if (currentRoute in setOf(
                    AdultModeRoute.INTRO,
                    AdultModeRoute.REGISTRATION,
                    AdultModeRoute.ELIGIBILITY,
                    AdultModeRoute.PIN_LOCK,
                )
            ) {
                backStack.clear()
                currentRoute = AdultModeRoute.BROWSER_HOME
            }
        } else {
            clearSensitiveMemory()
            val target = resolveInitialRoute(false)
            if (currentRoute !in setOf(
                    AdultModeRoute.INTRO,
                    AdultModeRoute.REGISTRATION,
                    AdultModeRoute.ELIGIBILITY,
                    AdultModeRoute.PIN_LOCK,
                )
            ) {
                backStack.clear()
                currentRoute = target
            }
        }
    }

    fun navigate(route: AdultModeRoute, clearStack: Boolean = false) {
        security.touchSessionActivity()
        if (clearStack) {
            backStack.clear()
        } else if (currentRoute != route) {
            backStack.add(currentRoute)
        }
        currentRoute = route
        if (security.isSessionValid()) {
            refreshAll()
        }
    }

    fun popBack(): Boolean {
        if (backStack.isEmpty()) return false
        val previous = backStack.removeAt(backStack.lastIndex)
        currentRoute = previous
        return true
    }

    fun refreshAll() {
        isolationStatus = AdultWebViewIsolation.getIsolationStatus()
        securityEvents = security.getSecurityEvents().reversed()
        if (!security.isSessionValid()) {
            clearSensitiveMemory()
            return
        }
        isolatedStore.seedDefaultShortcutsIfNeeded()
        directory = isolatedStore.getDirectorySites()
        categories = isolatedStore.getCategories()
        bookmarks = isolatedStore.getBookmarks()
        history = isolatedStore.getHistory()
        downloads = isolatedStore.getIsolatedDownloads()
        settings = isolatedStore.getSettings()
        profile = security.getAuthenticatedProfileSummary()
        storageBytes = isolatedStore.getIsolatedStorageBytes()
        biometricEnabled = security.isBiometricSecondFactorEnabled()
        sessionTimeoutSec = security.getSessionTimeoutSec()
    }

    fun clearSensitiveMemory() {
        downloadJobs.values.forEach { it.cancel() }
        downloadJobs.clear()
        availabilityJobs.values.forEach { it.cancel() }
        availabilityJobs.clear()
        siteAvailability.clear()
        isVerifyingAllSites = false
        directory = emptyList()
        bookmarks = emptyList()
        history = emptyList()
        downloads = emptyList()
        activeDownloads.clear()
        profile = null
        storageBytes = 0L
        webLoadCommandTabId = null
        webLoadCommandUrl = null
        onAllTabsCleared?.invoke()
        tabs.clear()
        val fresh = AdultBrowserTab()
        tabs.add(fresh)
        activeTabId = fresh.id
    }

    // ---- Browser Tab Operations ----
    fun createNewTab(initialUrl: String = "") {
        security.touchSessionActivity()
        val cleanUrl = if (initialUrl.isNotBlank() && AdultIsolatedStore.isSafeDirectoryUrl(initialUrl)) {
            initialUrl
        } else {
            ""
        }
        val tab = AdultBrowserTab(url = cleanUrl, title = if (cleanUrl.isBlank()) "New Tab" else cleanUrl)
        tabs.add(tab)
        activeTabId = tab.id
        if (cleanUrl.isNotBlank()) {
            triggerWebLoad(tab.id, cleanUrl)
        } else {
            webLoadCommandTabId = null
            webLoadCommandUrl = null
        }
        navigate(AdultModeRoute.BROWSER_HOME, clearStack = true)
    }

    fun switchTab(tabId: String) {
        if (tabs.any { it.id == tabId }) {
            security.touchSessionActivity()
            activeTabId = tabId
            webLoadCommandTabId = null
            webLoadCommandUrl = null
            navigate(AdultModeRoute.BROWSER_HOME, clearStack = true)
        }
    }

    fun closeTab(tabId: String) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx == -1) return
        onTabClosed?.invoke(tabId)
        if (tabs.size == 1) {
            val fresh = AdultBrowserTab()
            tabs[0] = fresh
            activeTabId = fresh.id
            webLoadCommandTabId = null
            webLoadCommandUrl = null
            return
        }
        tabs.removeAt(idx)
        if (activeTabId == tabId) {
            activeTabId = tabs[idx.coerceAtMost(tabs.lastIndex)].id
            webLoadCommandTabId = null
            webLoadCommandUrl = null
        }
    }

    fun closeAllTabs() {
        security.touchSessionActivity()
        val existingIds = tabs.map { it.id }
        existingIds.forEach { onTabClosed?.invoke(it) }
        onAllTabsCleared?.invoke()
        tabs.clear()
        val fresh = AdultBrowserTab()
        tabs.add(fresh)
        activeTabId = fresh.id
        webLoadCommandTabId = null
        webLoadCommandUrl = null
    }

    fun openUrlInActiveTab(rawInput: String) {
        security.touchSessionActivity()
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            onShowMessage("Enter an HTTPS URL or search query.")
            return
        }
        val resolved = isolatedStore.resolveInputToSafeHttpsUrl(trimmed, settings.searchEngineBaseUrl)
        if (resolved == null) {
            val msg = when {
                trimmed.startsWith("http://", ignoreCase = true) ->
                    "Insecure HTTP links are blocked. Please use https://."
                AdultIsolatedStore.isBlockedUnsafeHost(trimmed) ->
                    "Blocked by Adult Mode safety filters."
                trimmed.contains("localhost", ignoreCase = true) ||
                    trimmed.contains(".local", ignoreCase = true) ||
                    trimmed.contains(".internal", ignoreCase = true) ->
                    "Local and private network addresses are blocked."
                else -> "Only safe public HTTPS URLs or search queries are allowed."
            }
            onShowMessage(msg)
            updateActiveTab { it.copy(lastError = msg, isLoading = false) }
            return
        }
        val targetTabId = activeTabId
        updateTab(targetTabId) { it.copy(url = resolved, lastError = null, isLoading = true, progress = 10) }
        triggerWebLoad(targetTabId, resolved)
        if (currentRoute != AdultModeRoute.BROWSER_HOME) {
            backStack.clear()
            currentRoute = AdultModeRoute.BROWSER_HOME
        }
    }

    fun retryActiveTab() {
        val tab = activeTab
        if (tab.url.isNotBlank()) {
            security.touchSessionActivity()
            updateTab(tab.id) { it.copy(lastError = null, isLoading = true, progress = 10) }
            triggerWebLoad(tab.id, tab.url)
        }
    }

    fun clearActiveTabError() {
        updateActiveTab { it.copy(lastError = null) }
    }

    fun navigateActiveTabHome() {
        security.touchSessionActivity()
        val targetTabId = activeTabId
        updateTab(targetTabId) {
            it.copy(url = "", title = "New Tab", isLoading = false, progress = 0, lastError = null)
        }
        triggerWebLoad(targetTabId, "")
    }

    fun consumeWebLoadCommand(commandId: Int) {
        if (webLoadCommandId == commandId) {
            webLoadCommandTabId = null
            webLoadCommandUrl = null
        }
    }

    private fun triggerWebLoad(tabId: String, url: String) {
        webLoadCommandTabId = tabId
        webLoadCommandUrl = url
        webLoadCommandId++
    }

    fun onTabPageStarted(tabId: String, url: String) {
        updateTab(tabId) { it.copy(url = url, isLoading = true, progress = 15, lastError = null) }
    }

    fun onTabProgress(tabId: String, progress: Int) {
        updateTab(tabId) { it.copy(progress = progress, isLoading = progress < 100) }
    }

    fun onTabTitleChanged(tabId: String, title: String) {
        val clean = title.trim()
        if (clean.isBlank() || clean.equals("about:blank", ignoreCase = true)) return
        updateTab(tabId) { it.copy(title = clean) }
    }

    fun onTabPageFinished(tabId: String, url: String, title: String, canBack: Boolean, canFwd: Boolean) {
        val existingError = tabs.firstOrNull { it.id == tabId }?.lastError
        updateTab(tabId) {
            it.copy(
                url = url,
                title = title.ifBlank { it.title.ifBlank { url } },
                isLoading = false,
                progress = 100,
                canGoBack = canBack,
                canGoForward = canFwd,
                lastError = existingError,
            )
        }
        if (url.isNotBlank() && security.isSessionValid() && AdultIsolatedStore.isSafeDirectoryUrl(url)) {
            isolatedStore.recordHistory(title.ifBlank { url }, url)
            history = isolatedStore.getHistory()
        }
    }

    fun onTabError(tabId: String, description: String) {
        updateTab(tabId) { it.copy(isLoading = false, progress = 0, lastError = description) }
    }

    fun updateTabNavState(tabId: String, canBack: Boolean, canFwd: Boolean) {
        updateTab(tabId) { it.copy(canGoBack = canBack, canGoForward = canFwd) }
    }

    private fun updateActiveTab(transform: (AdultBrowserTab) -> AdultBrowserTab) {
        updateTab(activeTabId, transform)
    }

    private fun updateTab(tabId: String, transform: (AdultBrowserTab) -> AdultBrowserTab) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx >= 0) tabs[idx] = transform(tabs[idx])
    }

    // ---- Bookmarks / History / Directory / Settings ----
    fun toggleBookmark(title: String, url: String, category: String = "General") {
        isolatedStore.toggleBookmark(title, url, category)
            .onSuccess { added ->
                bookmarks = isolatedStore.getBookmarks()
                onShowMessage(if (added) "Saved to isolated bookmarks." else "Removed from isolated bookmarks.")
            }
            .onFailure { onShowMessage(it.message ?: "Unable to update bookmark.") }
    }

    fun removeBookmark(id: String) {
        isolatedStore.removeBookmark(id)
            .onSuccess { bookmarks = isolatedStore.getBookmarks() }
            .onFailure { onShowMessage(it.message ?: "Unable to remove bookmark.") }
    }

    fun clearBookmarks() {
        isolatedStore.clearBookmarks()
            .onSuccess {
                bookmarks = emptyList()
                onShowMessage("Isolated bookmarks cleared.")
            }
            .onFailure { onShowMessage(it.message ?: "Failed to clear bookmarks.") }
    }

    fun deleteHistoryEntry(id: String) {
        isolatedStore.deleteHistoryEntry(id)
            .onSuccess { history = isolatedStore.getHistory() }
    }

    fun clearHistory() {
        isolatedStore.clearHistory()
            .onSuccess {
                history = emptyList()
                onShowMessage("Isolated history cleared.")
            }
            .onFailure { onShowMessage(it.message ?: "Failed to clear history.") }
    }

    fun addCategory(name: String): Result<String> {
        return isolatedStore.addCategory(name).also { res ->
            if (res.isSuccess) categories = isolatedStore.getCategories()
        }
    }

    fun removeCategory(name: String): Result<Unit> {
        return isolatedStore.removeCategory(name).also { res ->
            if (res.isSuccess) categories = isolatedStore.getCategories()
        }
    }

    fun saveDirectorySite(
        existingId: String?,
        title: String,
        url: String,
        category: String,
        description: String,
        logoUrl: String,
        enabled: Boolean,
    ): Result<AdultDirectorySite> {
        val res = if (existingId == null) {
            isolatedStore.addDirectorySite(title, url, category, description, logoUrl, enabled)
        } else {
            isolatedStore.updateDirectorySite(existingId, title, url, category, description, logoUrl, enabled)
        }
        if (res.isSuccess) {
            directory = isolatedStore.getDirectorySites()
            storageBytes = isolatedStore.getIsolatedStorageBytes()
        }
        return res
    }

    fun setDirectorySiteEnabled(id: String, enabled: Boolean) {
        isolatedStore.setDirectorySiteEnabled(id, enabled)
            .onSuccess { directory = isolatedStore.getDirectorySites() }
            .onFailure { onShowMessage(it.message ?: "Unable to update website status.") }
    }

    fun toggleSiteFavorite(id: String) {
        isolatedStore.toggleDirectorySiteFavorite(id)
            .onSuccess { isFav ->
                directory = isolatedStore.getDirectorySites()
                onShowMessage(if (isFav) "Added to favorites." else "Removed from favorites.")
            }
            .onFailure { onShowMessage(it.message ?: "Unable to update favorite.") }
    }

    fun getSiteAvailability(siteId: String): AdultSiteAvailability {
        return siteAvailability[siteId] ?: AdultSiteAvailability.Unchecked
    }

    fun verifySiteAvailability(site: AdultDirectorySite) {
        if (!security.isSessionValid()) {
            onShowMessage("Session locked. Unlock Adult Mode to verify websites.")
            return
        }
        availabilityJobs.remove(site.id)?.cancel()
        siteAvailability[site.id] = AdultSiteAvailability.Checking
        val job = scope.launch {
            val status = availabilitySemaphore.withPermit {
                AdultWebViewIsolation.checkWebsiteAvailability(site.url)
            }
            siteAvailability[site.id] = status
            availabilityJobs.remove(site.id)
        }
        availabilityJobs[site.id] = job
    }

    fun verifyAllSitesAvailability() {
        if (!security.isSessionValid()) {
            onShowMessage("Session locked. Unlock Adult Mode to verify websites.")
            return
        }
        val targets = directory.filter { it.enabled }
        if (targets.isEmpty()) {
            onShowMessage("No shortcuts to verify.")
            return
        }
        isVerifyingAllSites = true
        targets.forEach { verifySiteAvailability(it) }
        scope.launch {
            availabilityJobs.values.toList().forEach { it.join() }
            isVerifyingAllSites = false
            val onlineCount = targets.count { siteAvailability[it.id] is AdultSiteAvailability.Reachable }
            val restrictedCount = targets.count { siteAvailability[it.id] is AdultSiteAvailability.Restricted }
            onShowMessage("Verified ${targets.size} site(s): $onlineCount online, $restrictedCount restricted.")
        }
    }

    fun removeDirectorySite(id: String) {
        availabilityJobs.remove(id)?.cancel()
        siteAvailability.remove(id)
        isolatedStore.removeDirectorySite(id)
            .onSuccess {
                directory = isolatedStore.getDirectorySites()
                onShowMessage("Website removed from directory.")
            }
            .onFailure { onShowMessage(it.message ?: "Unable to remove website.") }
    }

    fun restoreDefaultShortcuts() {
        isolatedStore.restoreDefaultShortcuts()
            .onSuccess { added ->
                directory = isolatedStore.getDirectorySites()
                storageBytes = isolatedStore.getIsolatedStorageBytes()
                onShowMessage(
                    if (added > 0) "Restored $added starter website shortcut(s)."
                    else "All starter shortcuts are already present."
                )
            }
            .onFailure { onShowMessage(it.message ?: "Unable to restore starter shortcuts.") }
    }

    fun updateSettings(transform: (AdultModeSettings) -> AdultModeSettings) {
        val next = transform(settings)
        isolatedStore.saveSettings(next)
            .onSuccess { settings = next }
            .onFailure { onShowMessage(it.message ?: "Could not save settings.") }
    }

    fun updateProfile(fullName: String): Result<AdultProfileSummary> {
        return security.updateProfile(fullName).also { res ->
            res.onSuccess { profile = it }
            securityEvents = security.getSecurityEvents().reversed()
        }
    }

    fun updateBiometricEnabled(enabled: Boolean) {
        security.setBiometricSecondFactor(enabled)
            .onSuccess {
                biometricEnabled = enabled
                onShowMessage(if (enabled) "Biometric unlock enabled." else "Biometric unlock disabled.")
            }
            .onFailure { onShowMessage(it.message ?: "Unable to update biometric setting.") }
    }

    fun setSessionTimeout(seconds: Int) {
        security.setSessionTimeoutSec(seconds)
            .onSuccess {
                sessionTimeoutSec = seconds
                onShowMessage("Auto-lock timeout updated.")
            }
            .onFailure { onShowMessage(it.message ?: "Unable to update timeout.") }
    }

    // ---- Isolated Downloads ----
    fun startIsolatedDownload(url: String, suggestedName: String, referer: String? = null) {
        if (!security.isSessionValid()) {
            onShowMessage("Session locked. Unlock Adult Mode to download.")
            return
        }
        if (!AdultIsolatedStore.isSafeDirectoryUrl(url)) {
            onShowMessage("Only safe public HTTPS download URLs are allowed.")
            return
        }
        val cleanName = suggestedName.ifBlank {
            url.substringAfterLast('/').substringBefore('?').ifBlank { "download_${System.currentTimeMillis()}.bin" }
        }
        val task = AdultActiveDownload(fileName = cleanName, url = url)
        activeDownloads.add(0, task)
        onShowMessage("Downloading into isolated storage…")
        val job = scope.launch {
            val result = AdultWebViewIsolation.downloadToIsolatedStorage(
                url = url,
                suggestedFileName = cleanName,
                isolatedStore = isolatedStore,
                referer = referer,
                onProgress = { pct ->
                    val idx = activeDownloads.indexOfFirst { it.id == task.id }
                    if (idx >= 0) {
                        activeDownloads[idx] = activeDownloads[idx].copy(progressPercent = pct)
                    }
                },
            )
            downloadJobs.remove(task.id)
            val idx = activeDownloads.indexOfFirst { it.id == task.id }
            result.onSuccess { file ->
                if (idx >= 0) {
                    activeDownloads[idx] = activeDownloads[idx].copy(
                        progressPercent = 100,
                        status = "Saved to isolated storage",
                        isFinished = true,
                    )
                }
                downloads = isolatedStore.getIsolatedDownloads()
                storageBytes = isolatedStore.getIsolatedStorageBytes()
                onShowMessage("Downloaded ${file.name} to isolated storage.")
            }.onFailure { err ->
                if (err is CancellationException) {
                    if (idx >= 0) {
                        activeDownloads[idx] = activeDownloads[idx].copy(
                            status = "Cancelled",
                            isFinished = true,
                            error = "Download cancelled by user.",
                        )
                    }
                    return@onFailure
                }
                if (idx >= 0) {
                    activeDownloads[idx] = activeDownloads[idx].copy(
                        status = "Failed",
                        isFinished = true,
                        error = err.message ?: "Download failed",
                    )
                }
                onShowMessage(err.message ?: "Isolated download failed.")
            }
        }
        downloadJobs[task.id] = job
    }

    fun cancelActiveDownload(id: String) {
        downloadJobs.remove(id)?.cancel()
        val idx = activeDownloads.indexOfFirst { it.id == id }
        if (idx >= 0 && !activeDownloads[idx].isFinished) {
            activeDownloads[idx] = activeDownloads[idx].copy(
                status = "Cancelled",
                isFinished = true,
                error = "Download cancelled by user.",
            )
        }
    }

    fun dismissActiveDownload(id: String) {
        downloadJobs.remove(id)?.cancel()
        activeDownloads.removeAll { it.id == id }
    }

    fun deleteIsolatedDownload(fileName: String) {
        isolatedStore.deleteIsolatedDownload(fileName)
            .onSuccess {
                downloads = isolatedStore.getIsolatedDownloads()
                storageBytes = isolatedStore.getIsolatedStorageBytes()
                onShowMessage("Deleted $fileName.")
            }
            .onFailure { onShowMessage(it.message ?: "Unable to delete file.") }
    }

    fun clearAllDownloads() {
        isolatedStore.clearIsolatedDownloads()
            .onSuccess {
                downloads = emptyList()
                storageBytes = isolatedStore.getIsolatedStorageBytes()
                onShowMessage("All isolated downloads deleted.")
            }
            .onFailure { onShowMessage(it.message ?: "Unable to clear downloads.") }
    }

    fun exportDownloadToStream(fileName: String, out: OutputStream) {
        isolatedStore.exportIsolatedDownload(fileName, out)
            .onSuccess { onShowMessage("Exported copy of $fileName.") }
            .onFailure { onShowMessage(it.message ?: "Export failed.") }
    }
}
