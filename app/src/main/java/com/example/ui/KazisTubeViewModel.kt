package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.webkit.WebStorage
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.KazisTubeApp
import com.example.data.db.AppSettingsEntity
import com.example.data.db.BookmarkEntity
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadLocation
import com.example.data.db.GalleryAlbumEntity
import com.example.data.db.GalleryAlbumItemEntity
import com.example.data.db.HistoryEntity
import com.example.data.db.RecentlyWatchedEntity
import com.example.data.db.SavedFolderEntity
import com.example.data.db.SearchEngine
import com.example.data.db.VaultItemEntity
import com.example.discovery.DiscoveredVideo
import com.example.discovery.DiscoveryCategory
import com.example.gallery.GallerySortMode
import com.example.model.BrowserTab
import com.example.model.DetectedMedia
import com.example.model.DetectionSource
import com.example.model.ExtractionResult
import com.example.model.MediaFormatOption
import com.example.model.MediaKind
import com.example.ui.screens.PlayerLaunchRequest
import com.example.ui.theme.ThemeMode
import com.example.util.NetworkConnectivityHelper
import com.example.util.UrlAndFormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class MainNavTab(val label: String) {
    HOME("Home"),
    BROWSER("Browser"),
    DOWNLOADS("Downloads"),
    GALLERY("Gallery"),
    SETTINGS("Settings"),
}

enum class ActiveOverlay {
    NONE,
    FILE_MANAGER,
    PRIVATE_STORE,
    BOOKMARKS,
    HISTORY,
    ABOUT,
    ADULT_MODE,
}

sealed class BackendTestState {
    data object Idle : BackendTestState()
    data object Testing : BackendTestState()
    data class Success(val message: String) : BackendTestState()
    data class Error(val message: String) : BackendTestState()
}

data class StorageStats(
    val freeDeviceBytes: Long = 0L,
    val totalDeviceBytes: Long = 0L,
    val downloadsBytes: Long = 0L,
    val vaultEncryptedBytes: Long = 0L,
    val cacheBytes: Long = 0L,
)

data class DecryptedDiscoveryKeys(
    val pexels: String = "",
    val pixabay: String = "",
    val youtube: String = "",
)

data class VaultImportState(
    val isImporting: Boolean = false,
    val isMoveMode: Boolean = false,
    val totalCount: Int = 0,
    val currentIndex: Int = 0,
    val currentFileName: String = "",
    val currentPercent: Int = 0,
    val succeededCount: Int = 0,
    val failedCount: Int = 0,
    val lastError: String? = null,
    val finishedSummary: String? = null,
    val pendingDeleteUris: List<Uri> = emptyList(),
    val pendingSystemDeleteSender: android.content.IntentSender? = null,
    val pendingSystemDeleteUris: List<Uri> = emptyList(),
)

class KazisTubeViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as KazisTubeApp
    private val repository = app.repository
    private val extractor = app.extractorEngine
    private val downloadManager = app.downloadManager
    private val discoveryService = app.discoveryService
    val vaultCrypto = app.vaultCrypto
    val adultSecurity = app.adultSecurity
    val adultStore = app.adultStore

    private val _isAdultModeUnlocked = MutableStateFlow(false)
    val isAdultModeUnlocked: StateFlow<Boolean> = _isAdultModeUnlocked.asStateFlow()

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

    val recentlyWatched: StateFlow<List<RecentlyWatchedEntity>> = repository.recentlyWatched.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val galleryAlbums: StateFlow<List<GalleryAlbumEntity>> = repository.galleryAlbums.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val galleryAlbumItems: StateFlow<List<GalleryAlbumItemEntity>> = repository.galleryAlbumItems.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val galleryFavoriteUris: StateFlow<Set<String>> = repository.galleryFavoriteUris
        .map { it.toSet() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptySet(),
        )

    val vaultItems: StateFlow<List<VaultItemEntity>> = repository.vaultItems.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val vaultTotalSizeBytes: StateFlow<Long> = repository.vaultTotalSizeBytes.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = 0L,
    )

    val savedFolders: StateFlow<List<SavedFolderEntity>> = repository.savedFolders.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val isOnline: StateFlow<Boolean> = NetworkConnectivityHelper.observeConnectivity(application)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = NetworkConnectivityHelper.isInternetAvailable(application),
        )

    private val _selectedTab = MutableStateFlow(MainNavTab.HOME)
    val selectedTab: StateFlow<MainNavTab> = _selectedTab.asStateFlow()

    private val _activeOverlay = MutableStateFlow(ActiveOverlay.NONE)
    val activeOverlay: StateFlow<ActiveOverlay> = _activeOverlay.asStateFlow()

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

    // Free Video Discovery state
    private val _selectedCategory = MutableStateFlow(DiscoveryCategory.TRENDING)
    val selectedCategory: StateFlow<DiscoveryCategory> = _selectedCategory.asStateFlow()

    private val _discoveryQuery = MutableStateFlow("")
    val discoveryQuery: StateFlow<String> = _discoveryQuery.asStateFlow()

    private val _discoveryVideos = MutableStateFlow<List<DiscoveredVideo>>(emptyList())
    val discoveryVideos: StateFlow<List<DiscoveredVideo>> = _discoveryVideos.asStateFlow()

    private val _discoveryLoading = MutableStateFlow(false)
    val discoveryLoading: StateFlow<Boolean> = _discoveryLoading.asStateFlow()

    private val _discoveryError = MutableStateFlow<String?>(null)
    val discoveryError: StateFlow<String?> = _discoveryError.asStateFlow()

    private val _discoveryPage = MutableStateFlow(1)
    val discoveryPage: StateFlow<Int> = _discoveryPage.asStateFlow()

    private val _discoveryHasMore = MutableStateFlow(false)
    val discoveryHasMore: StateFlow<Boolean> = _discoveryHasMore.asStateFlow()

    private val _discoveryActiveSources = MutableStateFlow<List<String>>(emptyList())
    val discoveryActiveSources: StateFlow<List<String>> = _discoveryActiveSources.asStateFlow()

    // Private Store Lock State
    private val _isVaultUnlocked = MutableStateFlow(false)
    val isVaultUnlocked: StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()
    private val _vaultImportState = MutableStateFlow(VaultImportState())
    val vaultImportState: StateFlow<VaultImportState> = _vaultImportState.asStateFlow()
    val isVaultImporting: StateFlow<Boolean> = _vaultImportState
        .map { it.isImporting }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    private var vaultImportJob: Job? = null
    private var lastVaultActivityMs: Long = 0L
    private var suppressAutoLockForPicker: Boolean = false

    // Incremented whenever a download finishes so Gallery refreshes MediaStore automatically
    private val _galleryRefreshKey = MutableStateFlow(0)
    val galleryRefreshKey: StateFlow<Int> = _galleryRefreshKey.asStateFlow()

    // Storage info
    private val _storageStats = MutableStateFlow(StorageStats())
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

    // Detection & format bottom sheets
    private val _isAnalyzing = MutableStateFlow(false)
    val isAnalyzing: StateFlow<Boolean> = _isAnalyzing.asStateFlow()

    private val _detectionSheetVisible = MutableStateFlow(false)
    val detectionSheetVisible: StateFlow<Boolean> = _detectionSheetVisible.asStateFlow()

    private val _lastExtractionResult = MutableStateFlow<ExtractionResult?>(null)
    val lastExtractionResult: StateFlow<ExtractionResult?> = _lastExtractionResult.asStateFlow()

    private val _formatSheetMedia = MutableStateFlow<DetectedMedia?>(null)
    val formatSheetMedia: StateFlow<DetectedMedia?> = _formatSheetMedia.asStateFlow()

    private val _activePlayerRequest = MutableStateFlow<PlayerLaunchRequest?>(null)
    val activePlayerRequest: StateFlow<PlayerLaunchRequest?> = _activePlayerRequest.asStateFlow()
    private val _activePlayerMedia = MutableStateFlow<DetectedMedia?>(null)

    private val _backendTestState = MutableStateFlow<BackendTestState>(BackendTestState.Idle)
    val backendTestState: StateFlow<BackendTestState> = _backendTestState.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val _requestNotificationPermission = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val requestNotificationPermission: SharedFlow<Unit> = _requestNotificationPermission.asSharedFlow()

    private val seenCandidateKeys = mutableMapOf<String, MutableSet<String>>()

    init {
        loadDiscovery(DiscoveryCategory.TRENDING, "", page = 1, append = false)
        refreshStorageStats()
        viewModelScope.launch {
            var lastSeenCompletedId = 0L
            downloadManager.notificationSnapshot.collect { snap ->
                if (snap.lastCompletedId > 0L && snap.lastCompletedId != lastSeenCompletedId) {
                    lastSeenCompletedId = snap.lastCompletedId
                    _galleryRefreshKey.update { it + 1 }
                }
            }
        }
    }

    // Navigation
    fun selectTab(tab: MainNavTab) {
        if (_activeOverlay.value == ActiveOverlay.ADULT_MODE) {
            lockAdultMode("NAV_AWAY_LOCK")
        }
        _activeOverlay.value = ActiveOverlay.NONE
        _selectedTab.value = tab
        if (tab == MainNavTab.SETTINGS) {
            refreshStorageStats()
        }
    }

    fun openOverlay(overlay: ActiveOverlay) {
        if (overlay == ActiveOverlay.PRIVATE_STORE) {
            checkInactivityTimeout()
        }
        if (overlay == ActiveOverlay.ADULT_MODE) {
            // Never restore a stale unlocked Adult Mode session
            _isAdultModeUnlocked.value = adultSecurity.isSessionValid()
        } else if (_activeOverlay.value == ActiveOverlay.ADULT_MODE) {
            lockAdultMode("NAV_AWAY_LOCK")
        }
        _activeOverlay.value = overlay
    }

    fun unlockAdultMode() {
        _isAdultModeUnlocked.value = adultSecurity.isSessionValid()
    }

    fun lockAdultMode(reason: String = "MANUAL_LOCK") {
        adultSecurity.lockSession(reason)
        adultStore.clearTempAndCache()
        _isAdultModeUnlocked.value = false
    }

    fun closeOverlay() {
        if (_activeOverlay.value == ActiveOverlay.PRIVATE_STORE) {
            vaultCrypto.wipeTempViewCache()
        }
        if (_activeOverlay.value == ActiveOverlay.ADULT_MODE) {
            lockAdultMode("OVERLAY_CLOSED")
        }
        _activeOverlay.value = ActiveOverlay.NONE
    }

    // Free Video Discovery
    fun selectDiscoveryCategory(category: DiscoveryCategory) {
        _selectedCategory.value = category
        _discoveryQuery.value = ""
        loadDiscovery(category, "", page = 1, append = false)
    }

    fun searchDiscovery(query: String) {
        _discoveryQuery.value = query.trim()
        loadDiscovery(_selectedCategory.value, query.trim(), page = 1, append = false)
    }

    fun loadMoreDiscovery() {
        if (_discoveryLoading.value || !_discoveryHasMore.value) return
        loadDiscovery(_selectedCategory.value, _discoveryQuery.value, page = _discoveryPage.value + 1, append = true)
    }

    fun refreshDiscovery() {
        loadDiscovery(_selectedCategory.value, _discoveryQuery.value, page = 1, append = false, forceRefresh = true)
    }

    private fun loadDiscovery(
        category: DiscoveryCategory,
        query: String,
        page: Int,
        append: Boolean,
        forceRefresh: Boolean = false,
    ) {
        viewModelScope.launch {
            _discoveryLoading.value = true
            _discoveryError.value = null
            val keys = getDecryptedDiscoveryKeys()
            val result = discoveryService.searchVideos(
                query = query,
                category = category,
                page = page,
                pexelsKey = keys.pexels,
                pixabayKey = keys.pixabay,
                youtubeKey = keys.youtube,
                forceRefresh = forceRefresh,
            )
            _discoveryPage.value = result.page
            _discoveryHasMore.value = result.hasMore
            _discoveryActiveSources.value = result.activeSources
            _discoveryError.value = result.error
            _discoveryVideos.value = if (append) {
                (_discoveryVideos.value + result.videos).distinctBy { it.id }
            } else {
                result.videos
            }
            _discoveryLoading.value = false
        }
    }

    fun openDiscoveredVideo(video: DiscoveredVideo) {
        viewModelScope.launch {
            repository.recordRecentlyWatched(
                RecentlyWatchedEntity(
                    videoId = video.id,
                    title = video.title,
                    sourceName = video.source.label,
                    thumbnailUrl = video.thumbnailUrl,
                    watchUrl = video.watchUrl,
                    directMediaUrl = video.directMediaUrl,
                    durationLabel = UrlAndFormatUtils.formatDuration(video.durationSeconds.takeIf { it > 0 }).orEmpty(),
                    licenseInfo = video.licenseInfo,
                )
            )
        }
        val directUrl = video.directMediaUrl
        if (video.isDirectlyDownloadable && (UrlAndFormatUtils.isSafeWebUrl(directUrl) || video.id.startsWith("ia_"))) {
            viewModelScope.launch {
                val resolvedUrl = directUrl.ifBlank {
                    discoveryService.resolveInternetArchiveMp4(video.id.removePrefix("ia_")).orEmpty()
                }
                if (UrlAndFormatUtils.isSafeWebUrl(resolvedUrl)) {
                    val ext = UrlAndFormatUtils.extractExtension(resolvedUrl).ifBlank { "mp4" }
                    val resLabel = NetworkConnectivityHelper.formatResolutionLabel(video.width, video.height, ext)
                    val detected = DetectedMedia(
                        id = video.id,
                        title = video.title,
                        sourcePageUrl = video.watchUrl.ifBlank { resolvedUrl },
                        primaryUrl = resolvedUrl,
                        thumbnailUrl = video.thumbnailUrl,
                        kind = MediaKind.VIDEO,
                        source = DetectionSource.MANUAL_SCAN,
                        durationSeconds = video.durationSeconds.takeIf { it > 0 },
                        formats = listOf(
                            MediaFormatOption(
                                id = "disc_${video.id}",
                                url = resolvedUrl,
                                container = ext.uppercase(),
                                resolutionLabel = resLabel,
                                mimeType = UrlAndFormatUtils.mimeTypeForExtension(ext),
                                supportsResume = true,
                                note = "${video.source.label} • ${video.licenseInfo}",
                            )
                        ),
                        note = video.licenseInfo,
                    )
                    _activePlayerMedia.value = detected
                    _activePlayerRequest.value = PlayerLaunchRequest(
                        title = video.title,
                        uri = resolvedUrl,
                        refererUrl = video.watchUrl,
                        mimeType = UrlAndFormatUtils.mimeTypeForExtension(ext),
                        isLocalFile = false,
                        downloadOptionAvailable = true,
                        sourceLabel = video.source.label,
                    )
                    return@launch
                }
                val fallback = video.watchUrl
                if (UrlAndFormatUtils.isSafeWebUrl(fallback)) openUrlInNewTab(fallback)
            }
            return
        }
        val target = video.watchUrl.ifBlank { video.directMediaUrl }
        if (UrlAndFormatUtils.isSafeWebUrl(target)) {
            openUrlInNewTab(target)
        }
    }

    fun openRecentlyWatched(item: RecentlyWatchedEntity) {
        val target = item.watchUrl.ifBlank { item.directMediaUrl }
        if (UrlAndFormatUtils.isSafeWebUrl(target)) {
            openUrlInNewTab(target)
        }
    }

    fun downloadDiscoveredVideo(video: DiscoveredVideo) {
        if (!video.isDirectlyDownloadable) {
            emitMessage("This source uses its official player. Opening in Browser.")
            openDiscoveredVideo(video)
            return
        }
        viewModelScope.launch {
            var directUrl = video.directMediaUrl
            if (directUrl.isBlank() && video.id.startsWith("ia_")) {
                emitMessage("Resolving Archive.org MP4 stream…")
                val identifier = video.id.removePrefix("ia_")
                directUrl = discoveryService.resolveInternetArchiveMp4(identifier).orEmpty()
            }
            if (directUrl.isBlank()) {
                emitMessage("No direct MP4 found. Opening page in Browser to detect formats.")
                openDiscoveredVideo(video)
                return@launch
            }
            val ext = UrlAndFormatUtils.extractExtension(directUrl).ifBlank { "mp4" }
            val resLabel = NetworkConnectivityHelper.formatResolutionLabel(video.width, video.height, ext)
            val format = MediaFormatOption(
                id = "disc_${video.id}",
                url = directUrl,
                container = ext.uppercase(),
                resolutionLabel = resLabel,
                mimeType = UrlAndFormatUtils.mimeTypeForExtension(ext),
                supportsResume = true,
                note = "${video.source.label} • ${video.licenseInfo}",
            )
            val media = DetectedMedia(
                id = video.id,
                title = video.title,
                sourcePageUrl = video.watchUrl.ifBlank { directUrl },
                primaryUrl = directUrl,
                thumbnailUrl = video.thumbnailUrl,
                kind = MediaKind.VIDEO,
                source = DetectionSource.MANUAL_SCAN,
                durationSeconds = video.durationSeconds.takeIf { it > 0 },
                formats = listOf(format),
                note = video.licenseInfo,
            )
            openFormatSelection(media)
        }
    }

    // Encrypted Discovery API Keys
    fun getDecryptedDiscoveryKeys(): DecryptedDiscoveryKeys {
        val s = settings.value
        return DecryptedDiscoveryKeys(
            pexels = vaultCrypto.decryptShortSecret(s.pexelsApiKeyEnc),
            pixabay = vaultCrypto.decryptShortSecret(s.pixabayApiKeyEnc),
            youtube = vaultCrypto.decryptShortSecret(s.youtubeApiKeyEnc),
        )
    }

    fun saveDiscoveryApiKeys(pexels: String, pixabay: String, youtube: String) {
        viewModelScope.launch {
            val current = repository.getSettings()
            repository.saveSettings(
                current.copy(
                    pexelsApiKeyEnc = vaultCrypto.encryptShortSecret(pexels.trim()),
                    pixabayApiKeyEnc = vaultCrypto.encryptShortSecret(pixabay.trim()),
                    youtubeApiKeyEnc = vaultCrypto.encryptShortSecret(youtube.trim()),
                )
            )
            emitMessage("Discovery API keys saved securely.")
            refreshDiscovery()
        }
    }

    // Browser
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
        updateTab(tabId) {
            it.copy(url = target, errorDescription = null, errorTitle = null, errorIsOffline = false, errorHttpCode = 0)
        }
        if (openInBrowser) {
            _activeOverlay.value = ActiveOverlay.NONE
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
        _activeOverlay.value = ActiveOverlay.NONE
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
            it.copy(
                url = url,
                isLoading = true,
                progress = 10,
                errorDescription = null,
                errorTitle = null,
                errorIsOffline = false,
                errorHttpCode = 0,
            )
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

    fun onTabError(tabId: String, title: String, description: String, isOffline: Boolean, httpCode: Int) {
        updateTab(tabId) {
            it.copy(
                isLoading = false,
                errorTitle = title,
                errorDescription = description,
                errorIsOffline = isOffline,
                errorHttpCode = httpCode,
            )
        }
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
            var hasBlobStream = false
            var filteredAdsCount = 0
            runCatching {
                val cleaned = rawJson.trim()
                val root = JSONObject(cleaned)
                hasBlobStream = root.optBoolean("hasBlobStream", false)
                filteredAdsCount = root.optInt("filteredAdsCount", 0)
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

            val existing = _tabs.value.firstOrNull { it.id == tabId }?.detectedMedia.orEmpty()
            val rawResult = extractor.analyzeUrl(
                targetUrl = tab.url,
                backendUrl = settings.value.extractorBackendUrl,
                domCandidates = (existing + domItems),
                hasBlobStream = hasBlobStream,
            )
            val result = if (filteredAdsCount > 0 && rawResult.candidates.isNotEmpty()) {
                rawResult.copy(statusMessage = "${rawResult.statusMessage} ($filteredAdsCount ad/tracking clip(s) filtered)")
            } else rawResult
            result.candidates.forEach { appendDetectedMedia(tabId, it) }
            _lastExtractionResult.value = result
            _isAnalyzing.value = false
            updateTab(tabId) { it.copy(lastScannedAt = System.currentTimeMillis()) }
        }
    }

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

    /**
     * Mandatory Watch-before-Download flow: opens detected media directly in KazisTube's
     * built-in Media3 ExoPlayer without requiring any download first.
     */
    fun watchDetectedMedia(media: DetectedMedia) {
        val playable = media.formats.firstOrNull { !it.isDrmProtected && UrlAndFormatUtils.isSafeWebUrl(it.url) }
            ?.url ?: media.primaryUrl
        if (!UrlAndFormatUtils.isSafeWebUrl(playable)) {
            emitMessage("No directly playable stream URL available. Opening source page in Browser.")
            if (UrlAndFormatUtils.isSafeWebUrl(media.sourcePageUrl)) {
                openUrlInNewTab(media.sourcePageUrl)
            }
            return
        }
        val canDownload = !media.isDrmProtected &&
            media.formats.any { !it.isDrmProtected && !(it.isDash && it.requiresMuxing) }
        _detectionSheetVisible.value = false
        _formatSheetMedia.value = null
        _activePlayerMedia.value = media
        _activePlayerRequest.value = PlayerLaunchRequest(
            title = media.title,
            uri = playable,
            refererUrl = media.sourcePageUrl,
            mimeType = media.formats.firstOrNull()?.mimeType.orEmpty(),
            isLocalFile = false,
            isAudioOnly = media.kind == MediaKind.AUDIO,
            downloadOptionAvailable = canDownload,
            sourceLabel = UrlAndFormatUtils.extractHost(media.sourcePageUrl).ifBlank { "Web Stream" },
        )
        viewModelScope.launch {
            repository.recordRecentlyWatched(
                RecentlyWatchedEntity(
                    videoId = media.id,
                    title = media.title,
                    sourceName = UrlAndFormatUtils.extractHost(media.sourcePageUrl).ifBlank { "Browser" },
                    thumbnailUrl = media.thumbnailUrl,
                    watchUrl = media.sourcePageUrl,
                    directMediaUrl = playable,
                    durationLabel = UrlAndFormatUtils.formatDuration(media.durationSeconds).orEmpty(),
                    licenseInfo = media.note,
                )
            )
        }
    }

    fun openDownloadInInternalPlayer(entity: DownloadEntity, resolvedUri: String) {
        _activePlayerMedia.value = null
        _activePlayerRequest.value = PlayerLaunchRequest(
            title = entity.title.ifBlank { entity.fileName },
            uri = resolvedUri,
            mimeType = entity.mimeType,
            isLocalFile = true,
            isAudioOnly = entity.mimeType.startsWith("audio/", ignoreCase = true),
            downloadOptionAvailable = false,
            sourceLabel = "Local • ${entity.formatLabel} ${entity.resolutionLabel}".trim(),
        )
    }

    fun openDownloadByIdFromNotification(id: Long, onResolved: (DownloadEntity) -> Unit) {
        viewModelScope.launch {
            val entity = repository.getDownload(id) ?: return@launch
            onResolved(entity)
        }
    }

    fun downloadFromActivePlayer() {
        val media = _activePlayerMedia.value ?: return
        _activePlayerRequest.value = null
        openFormatSelection(media)
    }

    fun closePlayer() {
        _activePlayerRequest.value = null
        _activePlayerMedia.value = null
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

    // Gallery operations
    fun setGallerySortMode(mode: GallerySortMode) = updateSettings { it.copy(gallerySortMode = mode.name) }

    fun toggleGalleryFavorite(mediaUri: String, favorite: Boolean) {
        viewModelScope.launch { repository.setFavorite(mediaUri, favorite) }
    }

    fun createGalleryAlbum(name: String) {
        viewModelScope.launch {
            if (name.isNotBlank()) {
                repository.createAlbum(name)
                emitMessage("Album created: ${name.trim()}")
            }
        }
    }

    fun renameGalleryAlbum(albumId: Long, name: String) {
        viewModelScope.launch {
            if (name.isNotBlank()) repository.renameAlbum(albumId, name)
        }
    }

    fun deleteGalleryAlbum(albumId: Long) {
        viewModelScope.launch { repository.deleteAlbum(albumId) }
    }

    fun addItemsToGalleryAlbum(albumId: Long, uris: List<String>) {
        viewModelScope.launch {
            uris.forEach { repository.addItemToAlbum(albumId, it) }
            emitMessage("Added ${uris.size} item(s) to album")
        }
    }

    // Private Store Vault operations
    fun unlockVault() {
        _isVaultUnlocked.value = true
        lastVaultActivityMs = System.currentTimeMillis()
    }

    fun recordVaultActivity() {
        if (_isVaultUnlocked.value) {
            lastVaultActivityMs = System.currentTimeMillis()
        }
    }

    fun suppressAutoLockForSystemPicker() {
        suppressAutoLockForPicker = true
        recordVaultActivity()
    }

    fun clearSystemPickerSuppression() {
        suppressAutoLockForPicker = false
        recordVaultActivity()
    }

    fun lockVault() {
        suppressAutoLockForPicker = false
        _isVaultUnlocked.value = false
        lastVaultActivityMs = 0L
        vaultCrypto.wipeTempViewCache()
    }

    fun onAppBackgrounded() {
        // Adult Mode ALWAYS locks immediately when backgrounded (never suppressed by pickers)
        lockAdultMode("APP_BACKGROUNDED")
        if (_activeOverlay.value == ActiveOverlay.ADULT_MODE) {
            _activeOverlay.value = ActiveOverlay.NONE
        }
        if (suppressAutoLockForPicker) {
            // Do not lock the vault while the user is choosing files inside Android's SAF picker
            return
        }
        if (_isVaultUnlocked.value) {
            lockVault()
        } else {
            vaultCrypto.wipeTempViewCache()
        }
    }

    fun onScreenLocked() {
        lockAdultMode("SCREEN_LOCKED")
        if (_activeOverlay.value == ActiveOverlay.ADULT_MODE) {
            _activeOverlay.value = ActiveOverlay.NONE
        }
        if (_isVaultUnlocked.value) {
            lockVault()
        }
    }

    fun checkInactivityTimeout() {
        if (_isAdultModeUnlocked.value && !adultSecurity.isSessionValid()) {
            lockAdultMode("SESSION_TIMEOUT")
        }
        if (suppressAutoLockForPicker) {
            suppressAutoLockForPicker = false
            recordVaultActivity()
            return
        }
        if (!_isVaultUnlocked.value) return
        val timeoutSec = settings.value.autoLockTimeoutSec
        if (timeoutSec <= 0) return
        val elapsedSec = (System.currentTimeMillis() - lastVaultActivityMs) / 1000L
        if (elapsedSec >= timeoutSec) {
            lockVault()
        }
    }

    fun importVaultFile(sourceUri: Uri) {
        importVaultFiles(listOf(sourceUri), moveMode = false)
    }

    fun importVaultFolder(treeUri: Uri, moveMode: Boolean) {
        suppressAutoLockForPicker = false
        recordVaultActivity()
        viewModelScope.launch {
            _vaultImportState.value = VaultImportState(
                isImporting = true,
                isMoveMode = moveMode,
                currentFileName = "Scanning selected folder…",
            )
            val files = vaultCrypto.collectFilesFromTree(treeUri)
            if (files.isEmpty()) {
                _vaultImportState.value = VaultImportState(
                    finishedSummary = "No readable files found in the selected folder.",
                )
                return@launch
            }
            importVaultFiles(files, moveMode = moveMode)
        }
    }

    fun importVaultFiles(sourceUris: List<Uri>, moveMode: Boolean) {
        suppressAutoLockForPicker = false
        recordVaultActivity()
        if (sourceUris.isEmpty()) return

        vaultImportJob?.cancel()
        vaultImportJob = viewModelScope.launch {
            val total = sourceUris.size
            var succeeded = 0
            var failed = 0
            var lastError: String? = null
            val verifiedMoveOriginals = mutableListOf<Uri>()
            val existingNames = vaultItems.value.mapTo(mutableSetOf()) { it.displayName }

            _vaultImportState.value = VaultImportState(
                isImporting = true,
                isMoveMode = moveMode,
                totalCount = total,
                currentIndex = 1,
                currentFileName = "Preparing…",
                currentPercent = 0,
            )

            try {
                for ((idx, uri) in sourceUris.withIndex()) {
                    recordVaultActivity()
                    vaultCrypto.tryPersistReadPermission(uri)
                    val meta = withContext(Dispatchers.IO) { vaultCrypto.querySourceMeta(uri) }
                    _vaultImportState.update {
                        it.copy(
                            isImporting = true,
                            currentIndex = idx + 1,
                            currentFileName = meta.displayName,
                            currentPercent = 0,
                        )
                    }

                    val res = vaultCrypto.encryptAndImportFile(
                        sourceUri = uri,
                        existingNames = existingNames,
                    ) { pct, stageLabel ->
                        // Never show 100% until encryption, move, AND DB transaction all verify
                        val clamped = pct.coerceIn(0, 96)
                        _vaultImportState.update { st ->
                            st.copy(
                                currentPercent = clamped,
                                currentFileName = if (clamped >= 86) "${meta.displayName} • $stageLabel" else meta.displayName,
                            )
                        }
                    }

                    var itemSucceeded = false
                    res.onSuccess { entity ->
                        _vaultImportState.update {
                            it.copy(currentPercent = 98, currentFileName = "${entity.displayName} • Saving record…")
                        }
                        // Confirm encrypted file exists AND transactional DB insert+readback succeeds
                        if (!vaultCrypto.isEncryptedFilePresent(entity)) {
                            vaultCrypto.deleteEncryptedFile(entity)
                            failed++
                            lastError = "Encrypted file verification failed."
                        } else {
                            val persisted = runCatching { repository.insertAndVerifyVaultItem(entity) }.getOrNull()
                            if (persisted != null && persisted.id > 0L && vaultCrypto.isEncryptedFilePresent(persisted)) {
                                existingNames.add(persisted.displayName)
                                succeeded++
                                itemSucceeded = true
                                if (moveMode) verifiedMoveOriginals.add(uri)
                            } else {
                                vaultCrypto.deleteEncryptedFile(entity)
                                failed++
                                lastError = "Database registration failed."
                            }
                        }
                    }.onFailure { err ->
                        failed++
                        lastError = err.message ?: "Encryption failed."
                    }

                    _vaultImportState.update {
                        it.copy(
                            succeededCount = succeeded,
                            failedCount = failed,
                            lastError = lastError,
                            currentPercent = if (itemSucceeded) 100 else it.currentPercent,
                        )
                    }
                }
            } finally {
                refreshStorageStats()
                val summary = buildString {
                    append(if (moveMode) "Encrypted $succeeded/$total file(s)" else "Copied & encrypted $succeeded/$total file(s)")
                    if (failed > 0) append(" • $failed failed")
                    if (!lastError.isNullOrBlank() && failed > 0) append(": $lastError")
                }
                _vaultImportState.value = VaultImportState(
                    isImporting = false,
                    isMoveMode = moveMode,
                    totalCount = total,
                    currentIndex = total,
                    succeededCount = succeeded,
                    failedCount = failed,
                    lastError = lastError,
                    finishedSummary = summary,
                    pendingDeleteUris = if (moveMode) verifiedMoveOriginals.toList() else emptyList(),
                )
                emitMessage(summary)
            }
        }
    }

    fun cancelVaultImport() {
        vaultImportJob?.cancel()
        vaultImportJob = null
        _vaultImportState.update {
            it.copy(
                isImporting = false,
                finishedSummary = "Import cancelled (${it.succeededCount} saved, ${it.failedCount} failed).",
            )
        }
    }

    fun dismissVaultImportSummary() {
        _vaultImportState.update { it.copy(finishedSummary = null, lastError = null) }
    }

    fun confirmDeleteMoveOriginals() {
        val uris = _vaultImportState.value.pendingDeleteUris
        _vaultImportState.update { it.copy(pendingDeleteUris = emptyList()) }
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var deleted = 0
            var kept = 0
            val needsSystemUris = mutableListOf<Uri>()
            var fallbackSender: android.content.IntentSender? = null
            val alreadyDeletedUris = mutableListOf<Uri>()

            for (uri in uris) {
                when (val result = vaultCrypto.deleteOriginalDocumentWithResult(uri)) {
                    com.example.vault.OriginalDeleteResult.Deleted -> {
                        deleted++
                        alreadyDeletedUris.add(uri)
                    }
                    is com.example.vault.OriginalDeleteResult.RequiresSystemConfirmation -> {
                        needsSystemUris.add(uri)
                        if (fallbackSender == null) fallbackSender = result.intentSender
                    }
                    is com.example.vault.OriginalDeleteResult.UnsupportedOrDenied -> {
                        kept++
                    }
                }
            }

            if (deleted > 0) {
                _galleryRefreshKey.update { it + 1 }
            }

            if (needsSystemUris.isNotEmpty()) {
                val batchSender = vaultCrypto.buildMediaStoreDeleteIntentSender(needsSystemUris) ?: fallbackSender
                if (batchSender != null) {
                    suppressAutoLockForPicker = true
                    _vaultImportState.update {
                        it.copy(
                            pendingSystemDeleteSender = batchSender,
                            pendingSystemDeleteUris = needsSystemUris.toList(),
                        )
                    }
                    if (deleted > 0) {
                        emitMessage("Deleted $deleted original(s). Confirm remaining ${needsSystemUris.size} removal(s) in system prompt.")
                    }
                    return@launch
                } else {
                    kept += needsSystemUris.size
                }
            }

            val msg = when {
                kept == 0 -> "Moved $deleted file(s). Originals verified removed from source storage."
                deleted == 0 -> "Original file(s) could NOT be deleted by this storage provider — kept as encrypted COPY in Private Store."
                else -> "Moved $deleted file(s); $kept original(s) still exist (provider denied/unsupported) and remain as encrypted copies."
            }
            _vaultImportState.update { it.copy(finishedSummary = msg) }
            emitMessage(msg)
        }
    }

    fun onSystemDeleteResult(approved: Boolean) {
        suppressAutoLockForPicker = false
        recordVaultActivity()
        val pendingUris = _vaultImportState.value.pendingSystemDeleteUris
        _vaultImportState.update {
            it.copy(pendingSystemDeleteSender = null, pendingSystemDeleteUris = emptyList())
        }
        if (pendingUris.isEmpty()) return
        viewModelScope.launch {
            var verifiedDeleted = 0
            var stillExists = 0
            for (uri in pendingUris) {
                val exists = vaultCrypto.doesOriginalUriStillExist(uri)
                if (!exists) verifiedDeleted++ else stillExists++
            }
            _galleryRefreshKey.update { it + 1 }
            val msg = when {
                stillExists == 0 -> "Moved $verifiedDeleted file(s). Originals verified removed from Gallery."
                !approved -> "Removal cancelled. $stillExists original(s) still exist — kept as encrypted copies in Private Store."
                verifiedDeleted == 0 -> "Could not verify deletion of $stillExists original(s). Kept as encrypted copies in Private Store."
                else -> "Moved $verifiedDeleted file(s); $stillExists original(s) still exist and remain as encrypted copies."
            }
            _vaultImportState.update { it.copy(finishedSummary = msg) }
            emitMessage(msg)
        }
    }

    fun keepMoveOriginals() {
        _vaultImportState.update {
            it.copy(
                pendingDeleteUris = emptyList(),
                pendingSystemDeleteSender = null,
                pendingSystemDeleteUris = emptyList(),
            )
        }
        emitMessage("Original file(s) kept. Encrypted copies saved in Private Store.")
    }

    fun exportVaultFile(item: VaultItemEntity, destUri: Uri) {
        suppressAutoLockForPicker = false
        recordVaultActivity()
        viewModelScope.launch {
            vaultCrypto.exportToDestinationUri(item, destUri)
                .onSuccess { emitMessage("Exported unencrypted copy of ${item.displayName}") }
                .onFailure { emitMessage(it.message ?: "Export failed") }
        }
    }

    fun onVaultItemImported(item: VaultItemEntity) {
        viewModelScope.launch {
            repository.insertVaultItem(item)
            refreshStorageStats()
        }
    }

    fun renameVaultItem(id: Long, newName: String) {
        viewModelScope.launch {
            if (newName.isNotBlank()) repository.renameVaultItem(id, newName)
        }
    }

    fun deleteVaultItem(item: VaultItemEntity) {
        viewModelScope.launch {
            vaultCrypto.deleteEncryptedFile(item)
            repository.deleteVaultItem(item.id)
            emitMessage("Deleted from Private Store")
            refreshStorageStats()
        }
    }

    // SAF File Manager folders
    fun addSavedFolder(treeUri: String, displayName: String) {
        viewModelScope.launch { repository.addSavedFolder(treeUri, displayName) }
    }

    fun removeSavedFolder(treeUri: String) {
        viewModelScope.launch { repository.removeSavedFolder(treeUri) }
    }

    fun setDefaultDownloadFolder(treeUri: String) {
        updateSettings {
            it.copy(
                defaultTreeUri = treeUri,
                defaultDownloadLocation = DownloadLocation.SAF_TREE.name,
            )
        }
        emitMessage("Default download folder updated")
    }

    // Bookmarks & History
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
            vaultCrypto.wipeTempViewCache()
            context.cacheDir?.listFiles()?.forEach { child ->
                val name = child.name.lowercase()
                if (!name.startsWith("webview") && !name.contains("chromium")) {
                    child.deleteRecursively()
                }
            }
        }
        refreshStorageStats()
        emitMessage("Browser & temporary cache cleared")
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) {
                val statFs = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
                val free = statFs?.availableBytes ?: 0L
                val total = statFs?.totalBytes ?: 0L
                val downloadsDir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                val downloadsBytes = dirSize(downloadsDir)
                val vaultBytes = vaultCrypto.getEncryptedVaultDiskSize()
                val cacheBytes = dirSize(app.cacheDir)
                StorageStats(
                    freeDeviceBytes = free,
                    totalDeviceBytes = total,
                    downloadsBytes = downloadsBytes,
                    vaultEncryptedBytes = vaultBytes,
                    cacheBytes = cacheBytes,
                )
            }
            _storageStats.value = stats
        }
    }

    private fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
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
