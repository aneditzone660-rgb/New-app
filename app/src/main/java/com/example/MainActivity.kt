package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.DownloadEntity
import com.example.download.DownloadForegroundService
import com.example.download.DownloadStorageHelper
import com.example.ui.KazisTubeViewModel
import com.example.ui.LibrarySubScreen
import com.example.ui.MainNavTab
import com.example.ui.components.ConfirmDeleteDialog
import com.example.ui.screens.AboutScreen
import com.example.ui.screens.BookmarksScreen
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.BrowsingHistoryScreen
import com.example.ui.screens.DetectionResultsSheet
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.FormatSelectionSheet
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryHubScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.KazisTubeTheme
import com.example.ui.theme.ThemeMode
import com.example.util.UrlAndFormatUtils

class MainActivity : ComponentActivity() {

    private val viewModel: KazisTubeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)
        setContent {
            KazisTubeRoot(viewModel = viewModel)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(DownloadForegroundService.EXTRA_OPEN_DOWNLOADS, false)) {
            viewModel.selectTab(MainNavTab.DOWNLOADS)
            return
        }
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val url = UrlAndFormatUtils.extractFirstUrlFromText(sharedText)
            if (!url.isNullOrBlank()) {
                viewModel.analyzeDirectUrl(url)
            }
        }
    }
}

@Composable
private fun KazisTubeRoot(viewModel: KazisTubeViewModel) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val themeMode = remember(settings.themeMode) {
        runCatching { ThemeMode.valueOf(settings.themeMode) }.getOrDefault(ThemeMode.DARK)
    }

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val librarySubScreen by viewModel.librarySubScreen.collectAsStateWithLifecycle()
    val tabs by viewModel.tabs.collectAsStateWithLifecycle()
    val activeTabId by viewModel.activeTabId.collectAsStateWithLifecycle()
    val allDownloads by viewModel.allDownloads.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val downloadHistory by viewModel.downloadHistory.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val isAnalyzing by viewModel.isAnalyzing.collectAsStateWithLifecycle()
    val detectionSheetVisible by viewModel.detectionSheetVisible.collectAsStateWithLifecycle()
    val lastExtractionResult by viewModel.lastExtractionResult.collectAsStateWithLifecycle()
    val formatSheetMedia by viewModel.formatSheetMedia.collectAsStateWithLifecycle()
    val backendTestState by viewModel.backendTestState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var deleteCandidate by remember { mutableStateOf<DownloadEntity?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> /* Downloads continue gracefully even if notifications are denied */ }

    LaunchedEffect(viewModel.events) {
        viewModel.events.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(viewModel.requestNotificationPermission) {
        viewModel.requestNotificationPermission.collect {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
    val isCurrentBookmarked = bookmarks.any { it.url == activeTab.url }

    KazisTubeTheme(themeMode = themeMode) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 840.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 3.dp,
                        ) {
                            MainNavTab.entries.forEach { tab ->
                                val selected = selectedTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(tab) },
                                    label = { Text(tab.label) },
                                    icon = {
                                        NavTabIcon(
                                            tab = tab,
                                            selected = selected,
                                            activeDownloadCount = activeDownloads.size,
                                            detectedMediaCount = activeTab.detectedMedia.size,
                                        )
                                    },
                                    modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
                        ) {
                            MainNavTab.entries.forEach { tab ->
                                val selected = selectedTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(tab) },
                                    label = { Text(tab.label) },
                                    icon = {
                                        NavTabIcon(
                                            tab = tab,
                                            selected = selected,
                                            activeDownloadCount = activeDownloads.size,
                                            detectedMediaCount = activeTab.detectedMedia.size,
                                        )
                                    },
                                    modifier = Modifier.testTag("rail_${tab.name.lowercase()}"),
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        when (selectedTab) {
                            MainNavTab.HOME -> HomeScreen(
                                recentDownloads = allDownloads,
                                activeCount = activeDownloads.size,
                                onOpenUrlInBrowser = { input -> viewModel.navigateFromInput(input, true) },
                                onDetectDirectLink = { link -> viewModel.analyzeDirectUrl(link) },
                                onOpenBrowserTab = { viewModel.selectTab(MainNavTab.BROWSER) },
                                onOpenDownloads = { viewModel.selectTab(MainNavTab.DOWNLOADS) },
                                onOpenBookmarks = { viewModel.openLibrarySubScreen(LibrarySubScreen.BOOKMARKS) },
                                onOpenHistory = { viewModel.openLibrarySubScreen(LibrarySubScreen.HISTORY) },
                                onOpenSettings = { viewModel.openLibrarySubScreen(LibrarySubScreen.SETTINGS) },
                                onPauseDownload = viewModel::pauseDownload,
                                onResumeDownload = viewModel::resumeDownload,
                                onCancelDownload = viewModel::cancelDownload,
                                onRetryDownload = viewModel::retryDownload,
                                onOpenFile = { entity -> openDownloadedFile(context, entity, viewModel) },
                                onShareFile = { entity -> shareDownloadedFile(context, entity, viewModel) },
                                onRequestDelete = { deleteCandidate = it },
                            )

                            MainNavTab.BROWSER -> BrowserScreen(
                                tabs = tabs,
                                activeTabId = activeTabId,
                                homeUrl = settings.homeUrl.ifBlank { settings.searchEngineEnum.homeUrl },
                                isCurrentBookmarked = isCurrentBookmarked,
                                autoDetectEnabled = settings.autoDetectMedia,
                                navigationCommand = viewModel.navigationCommand,
                                manualScanRequest = viewModel.manualScanRequest,
                                onNavigateInput = { input -> viewModel.navigateFromInput(input, false) },
                                onCreateTab = viewModel::createNewTab,
                                onSwitchTab = viewModel::switchTab,
                                onCloseTab = viewModel::closeTab,
                                onPageStarted = viewModel::onTabPageStarted,
                                onProgressChanged = viewModel::onTabProgressChanged,
                                onPageFinished = viewModel::onTabPageFinished,
                                onPageError = viewModel::onTabError,
                                onAutoNetworkMedia = viewModel::onAutoNetworkMediaDetected,
                                onDomMediaPayload = { id, json -> viewModel.onDomMediaPayload(id, json) },
                                onManualScanTrigger = viewModel::triggerManualBrowserScan,
                                onManualScanResult = viewModel::onManualScanResult,
                                onOpenDetectedSheet = viewModel::openDetectedForCurrentTab,
                                onToggleBookmark = viewModel::toggleBookmarkForCurrentTab,
                                onToggleDesktopMode = viewModel::toggleDesktopMode,
                                onToggleAutoDetect = {
                                    viewModel.updateSettings { it.copy(autoDetectMedia = !it.autoDetectMedia) }
                                },
                                onClearCache = { viewModel.clearWebCache(context) },
                                onGoHomeScreen = { viewModel.selectTab(MainNavTab.HOME) },
                            )

                            MainNavTab.DOWNLOADS -> DownloadsScreen(
                                activeDownloads = activeDownloads,
                                historyDownloads = downloadHistory,
                                onPause = viewModel::pauseDownload,
                                onResume = viewModel::resumeDownload,
                                onCancel = viewModel::cancelDownload,
                                onRetry = viewModel::retryDownload,
                                onOpen = { entity -> openDownloadedFile(context, entity, viewModel) },
                                onShare = { entity -> shareDownloadedFile(context, entity, viewModel) },
                                onRequestDelete = { deleteCandidate = it },
                                onClearHistory = viewModel::clearDownloadHistory,
                                onGoToBrowser = { viewModel.selectTab(MainNavTab.BROWSER) },
                            )

                            MainNavTab.LIBRARY -> when (librarySubScreen) {
                                LibrarySubScreen.HUB -> LibraryHubScreen(
                                    bookmarksCount = bookmarks.size,
                                    historyCount = history.size,
                                    onNavigate = { viewModel.openLibrarySubScreen(it) },
                                )
                                LibrarySubScreen.BOOKMARKS -> BookmarksScreen(
                                    bookmarks = bookmarks,
                                    onBack = { viewModel.openLibrarySubScreen(LibrarySubScreen.HUB) },
                                    onOpenUrl = { url -> viewModel.navigateFromInput(url, true) },
                                    onDelete = viewModel::removeBookmark,
                                )
                                LibrarySubScreen.HISTORY -> BrowsingHistoryScreen(
                                    history = history,
                                    onBack = { viewModel.openLibrarySubScreen(LibrarySubScreen.HUB) },
                                    onOpenUrl = { url -> viewModel.navigateFromInput(url, true) },
                                    onDeleteItem = viewModel::deleteHistoryItem,
                                    onClearAll = viewModel::clearBrowsingHistory,
                                )
                                LibrarySubScreen.SETTINGS -> SettingsScreen(
                                    settings = settings,
                                    backendTestState = backendTestState,
                                    onBack = { viewModel.openLibrarySubScreen(LibrarySubScreen.HUB) },
                                    onUpdateSettings = viewModel::updateSettings,
                                    onSetTheme = viewModel::setThemeMode,
                                    onSetSearchEngine = viewModel::setSearchEngine,
                                    onTestBackend = viewModel::testExtractorBackend,
                                    onClearCache = { viewModel.clearWebCache(context) },
                                )
                                LibrarySubScreen.ABOUT -> AboutScreen(
                                    onBack = { viewModel.openLibrarySubScreen(LibrarySubScreen.HUB) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Video Detection Results Bottom Sheet
        if (detectionSheetVisible) {
            DetectionResultsSheet(
                isAnalyzing = isAnalyzing,
                extractionResult = lastExtractionResult,
                detectedForCurrentTab = if (selectedTab == MainNavTab.BROWSER) activeTab.detectedMedia else emptyList(),
                onRescan = {
                    if (selectedTab == MainNavTab.BROWSER) {
                        viewModel.triggerManualBrowserScan()
                    } else {
                        lastExtractionResult?.pageUrl?.let { viewModel.analyzeDirectUrl(it) }
                    }
                },
                onSelectMedia = viewModel::openFormatSelection,
                onOpenSettings = { viewModel.openLibrarySubScreen(LibrarySubScreen.SETTINGS) },
                onDismiss = viewModel::dismissDetectionSheet,
            )
        }

        // Format Selection Bottom Sheet
        formatSheetMedia?.let { media ->
            FormatSelectionSheet(
                media = media,
                defaultLocation = settings.defaultLocationEnum,
                onStartDownload = { fmt, name, loc ->
                    viewModel.startDownload(media, fmt, name, loc)
                },
                onDismiss = viewModel::dismissFormatSheet,
            )
        }

        // Delete Download Confirmation Dialog
        deleteCandidate?.let { item ->
            ConfirmDeleteDialog(
                title = "Delete Download?",
                message = "Remove \"${item.title}\" and delete the local file from storage?",
                onConfirm = {
                    viewModel.deleteDownload(item)
                    deleteCandidate = null
                },
                onDismiss = { deleteCandidate = null },
            )
        }
    }
}

@Composable
private fun NavTabIcon(
    tab: MainNavTab,
    selected: Boolean,
    activeDownloadCount: Int,
    detectedMediaCount: Int,
) {
    val icon = when (tab) {
        MainNavTab.HOME -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
        MainNavTab.BROWSER -> if (selected) Icons.Rounded.Language else Icons.Outlined.Language
        MainNavTab.DOWNLOADS -> if (selected) Icons.Rounded.Download else Icons.Outlined.Download
        MainNavTab.LIBRARY -> if (selected) Icons.Rounded.Folder else Icons.Outlined.Folder
    }
    val badgeCount = when (tab) {
        MainNavTab.DOWNLOADS -> activeDownloadCount
        MainNavTab.BROWSER -> detectedMediaCount
        else -> 0
    }
    if (badgeCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Text(badgeCount.coerceAtMost(99).toString())
                }
            }
        ) {
            Icon(icon, contentDescription = tab.label)
        }
    } else {
        Icon(icon, contentDescription = tab.label)
    }
}

private fun openDownloadedFile(
    context: android.content.Context,
    entity: DownloadEntity,
    viewModel: KazisTubeViewModel,
) {
    val intent = DownloadStorageHelper.buildOpenIntent(context, entity)
    if (intent == null) {
        viewModel.emitMessage("File not found on storage.")
        return
    }
    runCatching { context.startActivity(intent) }
        .onFailure { viewModel.emitMessage("No app available to open ${entity.formatLabel} files.") }
}

private fun shareDownloadedFile(
    context: android.content.Context,
    entity: DownloadEntity,
    viewModel: KazisTubeViewModel,
) {
    val intent = DownloadStorageHelper.buildShareIntent(context, entity)
    if (intent == null) {
        viewModel.emitMessage("File not found on storage.")
        return
    }
    runCatching { context.startActivity(intent) }
        .onFailure { viewModel.emitMessage("Could not share file.") }
}
