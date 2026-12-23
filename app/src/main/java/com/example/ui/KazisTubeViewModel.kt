package com.example.ui

import android.app.Application
import android.content.Context
import android.webkit.WebStorage
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.KazisTubeApp
import com.example.data.db.AppSettingsEntity
import com.example.data.db.BookmarkEntity
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadLocation
import com.example.data.db.HistoryEntity
import com.example.data.db.SearchEngine
import com.example.model.BrowserTab
import com.example.model.DetectedMedia
import com.example.model.DetectionSource
import com.example.model.ExtractionResult
import com.example.model.MediaFormatOption
import com.example.ui.theme.ThemeMode
import com.example.util.UrlAndFormatUtils
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

enum class MainNavTab(val label: String) {
    HOME("Home"),
    BROWSER("Browser"),
    DOWNLOADS("Downloads"),
    LIBRARY("Library"),
}

enum class LibrarySubScreen {
    HUB,
    BOOKMARKS,
    HISTORY,
    SETTINGS,
    ABOUT,
}

sealed class BackendTestState {
    data object Idle : BackendTestState()
    data object Testing : BackendTestState()
    data class Success(val message: String) : BackendTestState()
    data class Error(val message: String) : BackendTestState()
}

class KazisTubeViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as KazisTubeApp
    private val repository = app.repository
    private val extractor = app.extractorEngine
    private val downloadManager = app.downloadManager

    val settings: StateFlow<AppSettingsEntity> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppSettingsEntity(),
    )

    val allDownloads: StateFlow<List<DownloadEntity>> = repository.allDownloads.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val activeDownloads: StateFlow<List<DownloadEntity>> = repository.activeDownloads.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val downloadHistory: StateFlow<List<DownloadEntity>> = repository.downloadHistory.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val bookmarks: StateFlow<List<BookmarkEntity>> = repository.bookmarks.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val history: StateFlow<List<HistoryEntity>> = repository.history.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    private val _selectedTab = MutableStateFlow(MainNavTab.HOME)
    val selectedTab: StateFlow<MainNavTab> = _selectedTab.asStateFlow()

    private val _librarySubScreen = MutableStateFlow(LibrarySubScreen.HUB)
    val librarySubScreen: StateFlow<LibrarySubScreen> = _librarySubScreen.asStateFlow()

    // Browser multi-tab state
    private val initialTabId = UUID.randomUUID().toString()
    private val _tabs = MutableStateFlow(listOf(BrowserTab(id = initialTabId)))
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow(initialTabId)
    val activeTabId: StateFlow<String> = _activeTabId.asStateFlow()

    private val _navigationCommand = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 8)
    val navigationCommand: SharedFlow<Pair<String, String>> = _navigationCommand.asSharedFlow()

    private val _manualScanRequest = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val manualScanRequest: SharedFlow<String> = _manualScanRequest.asSharedFlow()

    // Detection & format bottom sheets
    private val _isAnalyzing = MutableStateFlow(false)
    val isAnalyzing: StateFlow<Boolean> = _isAnalyzing.asStateFlow()

    private val _detectionSheetVisible = MutableStateFlow(false)
    val detectionSheetVisible: StateFlow<Boolean> = _detectionSheetVisible.asStateFlow()

    private val _lastExtractionResult = MutableStateFlow<ExtractionResult?>(null)
    val lastExtractionResult: StateFlow<ExtractionResult?> = _lastExtractionResult.asStateFlow()

    private val _formatSheetMedia = MutableStateFlow<DetectedMedia?>(null)
    val formatSheetMedia: StateFlow<DetectedMedia?> = _formatSheetMedia.asStateFlow()

    private val _backendTestState = MutableStateFlow<BackendTestState>(BackendTestState.Idle)
    val backendTestState: StateFlow<BackendTestState> = _backendTestState.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _requestNotificationPermission = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val requestNotificationPermission: SharedFlow<Unit> = _requestNotificationPermission.asSharedFlow()

    private val seenCandidateKeys = mutableMapOf<String, MutableSet<String>>()

    fun selectTab(tab: MainNavTab) {
        _selectedTab.value = tab
        if (tab != MainNavTab.LIBRARY) {
            _librarySubScreen.value = LibrarySubScreen.HUB
        }
    }

    fun openLibrarySubScreen(screen: LibrarySubScreen) {
        _selectedTab.value = MainNavTab.LIBRARY
        _librarySubScreen.value = screen
    }

    fun currentTab(): BrowserTab {
        val id = _activeTabId.value
        return _tabs.value.firstOrNull { it.id == id } ?: _tabs.value.first()
    }

    fun navigateFromInput(rawInput: String, openInBrowser: Boolean = true) {
        val target = UrlAndFormatUtils.resolveInputToUrl(rawInput, settings.value.searchEngineEnum)
        if (!UrlAndFormatUtils.isSafeWebUrl(target)) {
            emitMessage("Please enter a valid http:// or https:// URL.")
            return
        }
        val tabId = _activeTabId.value
        resetTabMedia(tabId)
        updateTab(tabId) { it.copy(url = target, errorDescription = null) }
        if (openInBrowser) {
            _selectedTab.value = MainNavTab.BROWSER
        }
        _navigationCommand.tryEmit(tabId to target)
    }

    fun openUrlInNewTab(url: String) {
        val safeUrl = UrlAndFormatUtils.resolveInputToUrl(url, settings.value.searchEngineEnum)
        val newTab = BrowserTab(
            id = UUID.randomUUID().toString(),
            title = UrlAndFormatUtils.extractHost(safeUrl).ifBlank { "New Tab" },
            url = safeUrl,
            isDesktopMode = settings.value.desktopModeDefault,
        )
        _tabs.update { it + newTab }
        _activeTabId.value = newTab.id
        _selectedTab.value = MainNavTab.BROWSER
        _navigationCommand.tryEmit(newTab.id to safeUrl)
    }

    fun createNewTab() {
        openUrlInNewTab(settings.value.homeUrl.ifBlank { settings.value.searchEngineEnum.homeUrl })
    }

    fun switchTab(tabId: String) {
        if (_tabs.value.any { it.id == tabId }) {
            _activeTabId.value = tabId
        }
    }

    fun closeTab(tabId: String) {
        seenCandidateKeys.remove(tabId)
        val current = _tabs.value
        if (current.size <= 1) {
            val home = settings.value.homeUrl.ifBlank { settings.value.searchEngineEnum.homeUrl }
            val replacement = BrowserTab(id = UUID.randomUUID().toString(), url = home)
            _tabs.value = listOf(replacement)
            _activeTabId.value = replacement.id
            _navigationCommand.tryEmit(replacement.id to home)
            return
        }
        val updated = current.filterNot { it.id == tabId }
        _tabs.value = updated
        if (_activeTabId.value == tabId) {
            _activeTabId.value = updated.last().id
        }
    }

    fun onTabPageStarted(tabId: String, url: String) {
        resetTabMedia(tabId)
        updateTab(tabId) {
            it.copy(url = url, isLoading = true, progress = 10, errorDescription = null)
        }
    }

    fun onTabProgressChanged(tabId: String, progress: Int) {
        updateTab(tabId) { it.copy(progress = progress, isLoading = progress < 100) }
    }

    fun onTabPageFinished(tabId: String, url: String, title: String?, canBack: Boolean, canForward: Boolean) {
        val cleanTitle = title?.takeIf { it.isNotBlank() } ?: UrlAndFormatUtils.extractHost(url).ifBlank { url }
        updateTab(tabId) {
            it.copy(
                url = url,
                title = cleanTitle,
                isLoading = false,
                progress = 100,
                canGoBack = canBack,
                canGoForward = canForward,
            )
        }
        if (UrlAndFormatUtils.isSafeWebUrl(url)) {
            viewModelScope.launch {
                repository.recordHistory(cleanTitle, url)
            }
        }
    }

    fun onTabError(tabId: String, description: String) {
        updateTab(tabId) { it.copy(isLoading = false, errorDescription = description) }
    }

    fun toggleDesktopMode(tabId: String) {
        val next = !(_tabs.value.firstOrNull { it.id == tabId }?.isDesktopMode ?: false)
        updateTab(tabId) { it.copy(isDesktopMode = next) }
        emitMessage(if (next) "Desktop site enabled" else "Mobile site enabled")
    }

    private fun resetTabMedia(tabId: String) {
        seenCandidateKeys[tabId] = mutableSetOf()
        updateTab(tabId) { it.copy(detectedMedia = emptyList()) }
    }

    /**
     * Called automatically when WebViewClient intercepts a candidate media request.
     */
    fun onAutoNetworkMediaDetected(tabId: String, mediaUrl: String) {
        if (!settings.value.autoDetectMedia) return
        if (!UrlAndFormatUtils.isCandidateMediaUrl(mediaUrl)) return
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        val key = UrlAndFormatUtils.normalizeDedupeKey(mediaUrl)
        val bucket = seenCandidateKeys.getOrPut(tabId) { mutableSetOf() }
        if (!bucket.add(key)) return

        viewModelScope.launch {
            val inspected = extractor.inspectMediaCandidate(
                mediaUrl = mediaUrl,
                sourcePageUrl = tab.url,
                titleHint = tab.title,
                source = DetectionSource.AUTO_NETWORK,
            ) ?: return@launch
            appendDetectedMedia(tabId, inspected)
        }
    }

    /**
     * Called from the validated JavaScript DOM observer when HTML5 video/audio is found.
     */
    fun onDomMediaPayload(tabId: String, rawJson: String, source: DetectionSource = DetectionSource.AUTO_DOM) {
        if (source == DetectionSource.AUTO_DOM && !settings.value.autoDetectMedia) return
        if (rawJson.length > 32_768) return
        runCatching {
            val obj = JSONObject(rawJson)
            val mediaUrl = obj.optString("url")
            if (!UrlAndFormatUtils.isSafeWebUrl(mediaUrl) || UrlAndFormatUtils.isIgnoredAssetUrl(mediaUrl)) return
            val pageUrl = obj.optString("pageUrl").takeIf { UrlAndFormatUtils.isSafeWebUrl(it) }
                ?: currentTab().url
            val title = obj.optString("title")
            val thumb = obj.optString("thumbnail").takeIf { UrlAndFormatUtils.isSafeWebUrl(it) }.orEmpty()
            val width = obj.optInt("width", 0)
            val height = obj.optInt("height", 0)
            val duration = obj.optDouble("duration", 0.0).takeIf { !it.isNaN() && it > 0.0 }

            val key = UrlAndFormatUtils.normalizeDedupeKey(mediaUrl)
            val bucket = seenCandidateKeys.getOrPut(tabId) { mutableSetOf() }
            if (!bucket.add(key)) return

            viewModelScope.launch {
                val inspected = extractor.inspectMediaCandidate(
                    mediaUrl = mediaUrl,
                    sourcePageUrl = pageUrl,
                    titleHint = title,
                    thumbnailUrl = thumb,
                    source = source,
                    widthHint = width,
                    heightHint = height,
                    durationHint = duration,
                ) ?: return@launch
                appendDetectedMedia(tabId, inspected)
            }
        }
    }

    /**
     * Triggered when the user taps the Manual Detect button in the browser toolbar.
     */
    fun triggerManualBrowserScan() {
        val tab = currentTab()
        _detectionSheetVisible.value = true
        _isAnalyzing.value = true
        _manualScanRequest.tryEmit(tab.id)
    }

    fun onManualScanResult(tabId: String, rawJson: String) {
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        viewModelScope.launch {
            val domItems = mutableListOf<DetectedMedia>()
            runCatching {
                val cleaned = rawJson.trim()
                val root = JSONObject(cleaned)
                val items = root.optJSONArray("items")
                if (items != null) {
                    for (i in 0 until items.length()) {
                        val obj = items.optJSONObject(i) ?: continue
                        val url = obj.optString("url")
                        if (!UrlAndFormatUtils.isSafeWebUrl(url) || UrlAndFormatUtils.isIgnoredAssetUrl(url)) continue
                        val inspected = extractor.inspectMediaCandidate(
                            mediaUrl = url,
                            sourcePageUrl = tab.url,
                            titleHint = obj.optString("title", tab.title),
                            thumbnailUrl = obj.optString("thumbnail").takeIf { UrlAndFormatUtils.isSafeWebUrl(it) }.orEmpty(),
                            source = DetectionSource.MANUAL_SCAN,
                            widthHint = obj.optInt("width", 0),
                            heightHint = obj.optInt("height", 0),
                            durationHint = obj.optDouble("duration", 0.0).takeIf { !it.isNaN() && it > 0.0 },
                        )
                        if (inspected != null) {
                            domItems.add(inspected)
                            appendDetectedMedia(tabId, inspected)
                        }
                    }
                }
            }

            // Combine with already auto-detected network items & run native extractor
            val existing = _tabs.value.firstOrNull { it.id == tabId }?.detectedMedia.orEmpty()
            val result = extractor.analyzeUrl(
                targetUrl = tab.url,
                backendUrl = settings.value.extractorBackendUrl,
                domCandidates = (existing + domItems),
            )
            result.candidates.forEach { appendDetectedMedia(tabId, it) }
            _lastExtractionResult.value = result
            _isAnalyzing.value = false
            updateTab(tabId) { it.copy(lastScannedAt = System.currentTimeMillis()) }
        }
    }

    /**
     * Direct URL analysis triggered from Home screen "Detect Link" or shared Intent text.
     */
    fun analyzeDirectUrl(rawInput: String) {
        val extractedUrl = UrlAndFormatUtils.extractFirstUrlFromText(rawInput) ?: rawInput.trim()
        val normalized = if (extractedUrl.startsWith("http://", true) || extractedUrl.startsWith("https://", true)) {
            extractedUrl
        } else {
            "https://$extractedUrl"
        }
        if (!UrlAndFormatUtils.isSafeWebUrl(normalized)) {
            emitMessage("Enter a valid http:// or https:// video link.")
            return
        }
        _detectionSheetVisible.value = true
        _isAnalyzing.value = true
        _lastExtractionResult.value = null
        viewModelScope.launch {
            val result = extractor.analyzeUrl(
                targetUrl = normalized,
                backendUrl = settings.value.extractorBackendUrl,
            )
            _lastExtractionResult.value = result
            _isAnalyzing.value = false
        }
    }

    fun openDetectedForCurrentTab() {
        val tab = currentTab()
        _lastExtractionResult.value = ExtractionResult(
            pageUrl = tab.url,
            candidates = tab.detectedMedia,
            statusMessage = if (tab.detectedMedia.isNotEmpty()) {
                "${tab.detectedMedia.size} media candidate(s) detected automatically."
            } else {
                "No media detected yet. Tap Rescan Page or play the video first."
            },
            needsBackendHint = tab.detectedMedia.isEmpty() && extractor.isProtectedSpaPlatform(tab.url) &&
                settings.value.extractorBackendUrl.isBlank(),
        )
        _detectionSheetVisible.value = true
    }

    fun dismissDetectionSheet() {
        _detectionSheetVisible.value = false
    }

    fun openFormatSelection(media: DetectedMedia) {
        _detectionSheetVisible.value = false
        _formatSheetMedia.value = media
    }

    fun dismissFormatSheet() {
        _formatSheetMedia.value = null
    }

    fun startDownload(
        media: DetectedMedia,
        format: MediaFormatOption,
        customFileName: String,
        location: DownloadLocation,
    ) {
        _requestNotificationPermission.tryEmit(Unit)
        viewModelScope.launch {
            val res = downloadManager.enqueueDownload(media, format, customFileName, location)
            res.onSuccess {
                _formatSheetMedia.value = null
                emitMessage("Download started: ${media.title.take(36)}")
            }.onFailure { err ->
                emitMessage(err.message ?: "Could not start download.")
            }
        }
    }

    fun pauseDownload(id: Long) = downloadManager.pauseDownload(id)
    fun resumeDownload(id: Long) = downloadManager.resumeDownload(id)
    fun retryDownload(id: Long) = downloadManager.retryDownload(id)
    fun cancelDownload(id: Long) = downloadManager.cancelDownload(id)
    fun deleteDownload(entity: DownloadEntity) = downloadManager.deleteDownloadAndFile(entity)
    fun clearDownloadHistory() {
        downloadManager.clearHistory()
        emitMessage("Download history cleared")
    }

    fun toggleBookmarkForCurrentTab() {
        val tab = currentTab()
        if (!UrlAndFormatUtils.isSafeWebUrl(tab.url)) return
        viewModelScope.launch {
            val added = repository.toggleBookmark(tab.title, tab.url)
            emitMessage(if (added) "Bookmark saved" else "Bookmark removed")
        }
    }

    fun removeBookmark(entity: BookmarkEntity) {
        viewModelScope.launch {
            repository.removeBookmark(entity)
            emitMessage("Bookmark removed")
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { repository.deleteHistoryItem(id) }
    }

    fun clearBrowsingHistory() {
        viewModelScope.launch {
            repository.clearHistory()
            emitMessage("Browsing history cleared")
        }
    }

    fun clearWebCache(context: Context) {
        runCatching {
            WebStorage.getInstance().deleteAllData()
            context.cacheDir?.deleteRecursively()
        }
        emitMessage("Browser cache cleared")
    }

    fun updateSettings(transform: (AppSettingsEntity) -> AppSettingsEntity) {
        viewModelScope.launch {
            val current = repository.getSettings()
            repository.saveSettings(transform(current))
        }
    }

    fun setThemeMode(mode: ThemeMode) = updateSettings { it.copy(themeMode = mode.name) }
    fun setSearchEngine(engine: SearchEngine) = updateSettings {
        it.copy(searchEngine = engine.name, homeUrl = engine.homeUrl)
    }

    fun testExtractorBackend(url: String) {
        _backendTestState.value = BackendTestState.Testing
        viewModelScope.launch {
            val res = extractor.testSelfHostedBackend(url)
            _backendTestState.value = res.fold(
                onSuccess = { BackendTestState.Success(it) },
                onFailure = { BackendTestState.Error(it.message ?: "Connection failed") },
            )
        }
    }

    fun emitMessage(msg: String) {
        _events.tryEmit(msg)
    }

    private fun appendDetectedMedia(tabId: String, media: DetectedMedia) {
        val key = UrlAndFormatUtils.normalizeDedupeKey(media.primaryUrl)
        updateTab(tabId) { tab ->
            val exists = tab.detectedMedia.any { UrlAndFormatUtils.normalizeDedupeKey(it.primaryUrl) == key }
            if (exists) tab else tab.copy(detectedMedia = listOf(media) + tab.detectedMedia)
        }
    }

    private fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        _tabs.update { list -> list.map { if (it.id == tabId) transform(it) else it } }
    }
}
