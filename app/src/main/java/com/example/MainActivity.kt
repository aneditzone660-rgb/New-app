package com.example

import android.Manifest
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.DownloadEntity
import com.example.download.DownloadForegroundService
import com.example.download.DownloadStorageHelper
import com.example.gallery.GallerySortMode
import com.example.ui.ActiveOverlay
import com.example.ui.KazisTubeViewModel
import com.example.ui.MainNavTab
import com.example.ui.components.ConfirmDeleteDialog
import com.example.ui.screens.AboutScreen
import com.example.ui.screens.BookmarksScreen
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.BrowsingHistoryScreen
import com.example.ui.screens.DetectionResultsSheet
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.FileManagerScreen
import com.example.ui.screens.FormatSelectionSheet
import com.example.ui.screens.GalleryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.KazisMediaPlayerScreen
import com.example.ui.screens.PrivateStoreScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.LocalKazisStrings
import com.example.ui.i18n.kazisStringsFor
import com.example.ui.theme.KazisTubeTheme
import com.example.ui.theme.ThemeMode
import com.example.util.UrlAndFormatUtils

/**
 * Extends FragmentActivity so AndroidX BiometricPrompt can authenticate Private Store access.
 */
class MainActivity : FragmentActivity() {

    private val viewModel: KazisTubeViewModel by viewModels()

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                viewModel.onScreenLocked()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyRecentAppsBranding()
        runCatching {
            registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        }
        handleIncomingIntent(intent)
        setContent {
            KazisTubeRoot(viewModel = viewModel)
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenOffReceiver) }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun applyRecentAppsBranding() {
        runCatching {
            val brandColor = ContextCompat.getColor(this, R.color.ic_launcher_bg)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setTaskDescription(
                    ActivityManager.TaskDescription.Builder()
                        .setLabel(getString(R.string.app_name))
                        .setPrimaryColor(brandColor)
                        .build()
                )
            } else {
                val icon = BitmapFactory.decodeResource(resources, R.mipmap.ic_launcher)
                @Suppress("DEPRECATION")
                setTaskDescription(ActivityManager.TaskDescription(getString(R.string.app_name), icon, brandColor))
            }
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        // Security: external intents and shortcuts can NEVER open or bypass Adult Mode
        when (intent.getStringExtra("open_tab")) {
            "browser" -> {
                viewModel.selectTab(MainNavTab.BROWSER)
                return
            }
            "gallery" -> {
                viewModel.selectTab(MainNavTab.GALLERY)
                return
            }
        }
        if (intent.getBooleanExtra(DownloadForegroundService.EXTRA_OPEN_DOWNLOADS, false)) {
            viewModel.selectTab(MainNavTab.DOWNLOADS)
            val openId = intent.getLongExtra(DownloadForegroundService.EXTRA_OPEN_DOWNLOAD_ID, 0L)
            if (openId > 0L) {
                viewModel.openDownloadByIdFromNotification(openId) { entity ->
                    openDownloadedFile(this, entity, viewModel)
                }
            }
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
    val lifecycleOwner = LocalLifecycleOwner.current

    // Auto-lock Private Store and wipe decrypted temp previews whenever app backgrounds
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.onAppBackgrounded()
            } else if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.checkInactivityTimeout()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val themeMode = remember(settings.themeMode) {
        runCatching { ThemeMode.valueOf(settings.themeMode) }.getOrDefault(ThemeMode.DARK)
    }
    val appLanguage = remember(settings.appLanguage) {
        AppLanguage.fromCode(settings.appLanguage)
    }
    val strings = remember(appLanguage) { kazisStringsFor(appLanguage) }
    val gallerySortMode = remember(settings.gallerySortMode) {
        runCatching { GallerySortMode.valueOf(settings.gallerySortMode) }.getOrDefault(GallerySortMode.NEWEST)
    }

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val activeOverlay by viewModel.activeOverlay.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val tabs by viewModel.tabs.collectAsStateWithLifecycle()
    val activeTabId by viewModel.activeTabId.collectAsStateWithLifecycle()
    val allDownloads by viewModel.allDownloads.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val downloadHistory by viewModel.downloadHistory.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val recentlyWatched by viewModel.recentlyWatched.collectAsStateWithLifecycle()
    val galleryAlbums by viewModel.galleryAlbums.collectAsStateWithLifecycle()
    val galleryAlbumItems by viewModel.galleryAlbumItems.collectAsStateWithLifecycle()
    val galleryFavoriteUris by viewModel.galleryFavoriteUris.collectAsStateWithLifecycle()
    val vaultItems by viewModel.vaultItems.collectAsStateWithLifecycle()
    val isVaultUnlocked by viewModel.isVaultUnlocked.collectAsStateWithLifecycle()
    val isAdultModeUnlocked by viewModel.isAdultModeUnlocked.collectAsStateWithLifecycle()
    val vaultImportState by viewModel.vaultImportState.collectAsStateWithLifecycle()
    val galleryRefreshKey by viewModel.galleryRefreshKey.collectAsStateWithLifecycle()
    val savedFolders by viewModel.savedFolders.collectAsStateWithLifecycle()
    val storageStats by viewModel.storageStats.collectAsStateWithLifecycle()

    // Apply FLAG_SECURE whenever sensitive screens (Adult Mode or Private Store) are open
    DisposableEffect(activeOverlay) {
        val window = (context as? FragmentActivity)?.window
        val secureNeeded = activeOverlay == ActiveOverlay.ADULT_MODE || activeOverlay == ActiveOverlay.PRIVATE_STORE
        if (secureNeeded) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    // Brief branded splash screen using the official KazisTube logo
    var showSplash by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(650L)
        showSplash = false
    }

    val isAnalyzing by viewModel.isAnalyzing.collectAsStateWithLifecycle()
    val detectionSheetVisible by viewModel.detectionSheetVisible.collectAsStateWithLifecycle()
    val lastExtractionResult by viewModel.lastExtractionResult.collectAsStateWithLifecycle()
    val formatSheetMedia by viewModel.formatSheetMedia.collectAsStateWithLifecycle()
    val activePlayerRequest by viewModel.activePlayerRequest.collectAsStateWithLifecycle()
    val backendTestState by viewModel.backendTestState.collectAsStateWithLifecycle()
    val remoteUpdateState by viewModel.remoteUpdateState.collectAsStateWithLifecycle()
    val activeUpdateDialogConfig by viewModel.activeUpdateDialogConfig.collectAsStateWithLifecycle()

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
    val showBottomBar = activeOverlay == ActiveOverlay.NONE

    KazisTubeTheme(themeMode = themeMode) {
        CompositionLocalProvider(LocalKazisStrings provides strings) {
        if (showSplash) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
                                MaterialTheme.colorScheme.background,
                            ),
                        )
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    com.example.ui.components.KazisBrandLogo(size = 112.dp, cornerRadius = 28.dp)
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = "KazisTube",
                        style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = strings.byline,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    ) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            return@CompositionLocalProvider
        }

        // Full-screen Media3 ExoPlayer overlay (Watch-before-Download & local playback)
        activePlayerRequest?.let { req ->
            KazisMediaPlayerScreen(
                request = req,
                onClose = viewModel::closePlayer,
                onDownloadClick = if (req.downloadOptionAvailable) viewModel::downloadFromActivePlayer else null,
            )
            return@CompositionLocalProvider
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 840.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useRail && showBottomBar) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 3.dp,
                        ) {
                            MainNavTab.entries.forEach { tab ->
                                val selected = selectedTab == tab
                                val tabLabel = localizedNavLabel(tab, strings)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(tab) },
                                    label = { Text(tabLabel, maxLines = 1) },
                                    icon = {
                                        NavTabIcon(
                                            tab = tab,
                                            label = tabLabel,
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
                    if (useRail && showBottomBar) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
                        ) {
                            MainNavTab.entries.forEach { tab ->
                                val selected = selectedTab == tab
                                val tabLabel = localizedNavLabel(tab, strings)
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(tab) },
                                    label = { Text(tabLabel) },
                                    icon = {
                                        NavTabIcon(
                                            tab = tab,
                                            label = tabLabel,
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
                        when (activeOverlay) {
                            ActiveOverlay.FILE_MANAGER -> FileManagerScreen(
                                savedFolders = savedFolders,
                                defaultTreeUri = settings.defaultTreeUri,
                                onAddSavedFolder = viewModel::addSavedFolder,
                                onRemoveSavedFolder = viewModel::removeSavedFolder,
                                onSetDefaultDownloadFolder = viewModel::setDefaultDownloadFolder,
                                onBack = viewModel::closeOverlay,
                                onShowMessage = viewModel::emitMessage,
                            )

                            ActiveOverlay.PRIVATE_STORE -> PrivateStoreScreen(
                                vaultCrypto = viewModel.vaultCrypto,
                                items = vaultItems,
                                isUnlocked = isVaultUnlocked,
                                importState = vaultImportState,
                                biometricEnabled = settings.biometricEnabled,
                                onUnlockSuccess = viewModel::unlockVault,
                                onLockVault = viewModel::lockVault,
                                onBeforeSystemPicker = viewModel::suppressAutoLockForSystemPicker,
                                onImportFiles = viewModel::importVaultFiles,
                                onImportFolder = viewModel::importVaultFolder,
                                onCancelImport = viewModel::cancelVaultImport,
                                onDismissImportSummary = viewModel::dismissVaultImportSummary,
                                onConfirmDeleteMoveOriginals = viewModel::confirmDeleteMoveOriginals,
                                onSystemDeleteResult = viewModel::onSystemDeleteResult,
                                onKeepMoveOriginals = viewModel::keepMoveOriginals,
                                onExportUri = viewModel::exportVaultFile,
                                onRenameItem = viewModel::renameVaultItem,
                                onDeleteItem = viewModel::deleteVaultItem,
                                onUserActivity = viewModel::recordVaultActivity,
                                onBack = viewModel::closeOverlay,
                                onShowMessage = viewModel::emitMessage,
                            )

                            ActiveOverlay.BOOKMARKS -> BookmarksScreen(
                                bookmarks = bookmarks,
                                onBack = viewModel::closeOverlay,
                                onOpenUrl = { url -> viewModel.navigateFromInput(url, true) },
                                onDelete = viewModel::removeBookmark,
                            )

                            ActiveOverlay.HISTORY -> BrowsingHistoryScreen(
                                history = history,
                                onBack = viewModel::closeOverlay,
                                onOpenUrl = { url -> viewModel.navigateFromInput(url, true) },
                                onDeleteItem = viewModel::deleteHistoryItem,
                                onClearAll = viewModel::clearBrowsingHistory,
                            )

                            ActiveOverlay.ABOUT -> AboutScreen(
                                onBack = viewModel::closeOverlay,
                                onOpenRestrictedGate = { viewModel.openOverlay(ActiveOverlay.ADULT_MODE) },
                            )

                            ActiveOverlay.ADULT_MODE -> com.kazistube.adultmode.ui.AdultModeFeature(
                                security = viewModel.adultSecurity,
                                isolatedStore = viewModel.adultStore,
                                isUnlocked = isAdultModeUnlocked,
                                isDarkTheme = when (themeMode) {
                                    ThemeMode.DARK -> true
                                    ThemeMode.LIGHT -> false
                                    ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
                                },
                                autoEnterTestMode = viewModel.adultSecurity.isTestModeAvailable,
                                onAuthenticated = viewModel::unlockAdultMode,
                                onLockAndClose = { viewModel.closeOverlay() },
                                onShowMessage = viewModel::emitMessage,
                            )

                            ActiveOverlay.NONE -> when (selectedTab) {
                                MainNavTab.HOME -> HomeScreen(
                                    recentDownloads = allDownloads,
                                    recentlyWatched = recentlyWatched,
                                    browserHistory = history,
                                    activeCount = activeDownloads.size,
                                    onOpenRecentlyWatched = viewModel::openRecentlyWatched,
                                    onOpenUrlInBrowser = { input -> viewModel.navigateFromInput(input, true) },
                                    onDetectDirectLink = { link -> viewModel.analyzeDirectUrl(link) },
                                    onOpenBrowserTab = { viewModel.selectTab(MainNavTab.BROWSER) },
                                    onOpenDownloads = { viewModel.selectTab(MainNavTab.DOWNLOADS) },
                                    onOpenGallery = { viewModel.selectTab(MainNavTab.GALLERY) },
                                    onOpenFileManager = { viewModel.openOverlay(ActiveOverlay.FILE_MANAGER) },
                                    onOpenPrivateStore = { viewModel.openOverlay(ActiveOverlay.PRIVATE_STORE) },
                                    onOpenBookmarks = { viewModel.openOverlay(ActiveOverlay.BOOKMARKS) },
                                    onOpenHistory = { viewModel.openOverlay(ActiveOverlay.HISTORY) },
                                    onOpenSettings = { viewModel.selectTab(MainNavTab.SETTINGS) },
                                    onOpenAbout = { viewModel.openOverlay(ActiveOverlay.ABOUT) },
                                    onOpenAdultMode = { viewModel.openOverlay(ActiveOverlay.ADULT_MODE) },
                                    onOpenFile = { entity -> openDownloadedFile(context, entity, viewModel) },
                                    onShareFile = { entity -> shareDownloadedFile(context, entity, viewModel) },
                                )

                                MainNavTab.BROWSER -> BrowserScreen(
                                    tabs = tabs,
                                    activeTabId = activeTabId,
                                    homeUrl = settings.homeUrl.ifBlank { settings.searchEngineEnum.homeUrl },
                                    isOnline = isOnline,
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

                                MainNavTab.GALLERY -> GalleryScreen(
                                    albums = galleryAlbums,
                                    albumItems = galleryAlbumItems,
                                    favoriteUris = galleryFavoriteUris,
                                    sortMode = gallerySortMode,
                                    completedDownloads = allDownloads,
                                    refreshTrigger = galleryRefreshKey,
                                    onChangeSortMode = viewModel::setGallerySortMode,
                                    onToggleFavorite = viewModel::toggleGalleryFavorite,
                                    onCreateAlbum = viewModel::createGalleryAlbum,
                                    onRenameAlbum = viewModel::renameGalleryAlbum,
                                    onDeleteAlbum = viewModel::deleteGalleryAlbum,
                                    onAddItemsToAlbum = viewModel::addItemsToGalleryAlbum,
                                    onShowMessage = viewModel::emitMessage,
                                )

                                MainNavTab.SETTINGS -> {
                                    val decryptedKeys = remember(
                                        settings.pexelsApiKeyEnc,
                                        settings.pixabayApiKeyEnc,
                                        settings.youtubeApiKeyEnc,
                                    ) { viewModel.getDecryptedDiscoveryKeys() }
                                    SettingsScreen(
                                        settings = settings,
                                        storageStats = storageStats,
                                        backendTestState = backendTestState,
                                        vaultCrypto = viewModel.vaultCrypto,
                                        isVaultUnlocked = isVaultUnlocked,
                                        bookmarksCount = bookmarks.size,
                                        historyCount = history.size,
                                        decryptedKeys = decryptedKeys,
                                        onUpdateSettings = viewModel::updateSettings,
                                        onSetTheme = viewModel::setThemeMode,
                                        onSetLanguage = viewModel::setAppLanguage,
                                        remoteUpdateState = remoteUpdateState,
                                        onCheckUpdates = viewModel::checkRemoteAppUpdate,
                                        onSetSearchEngine = viewModel::setSearchEngine,
                                        onSaveDiscoveryKeys = viewModel::saveDiscoveryApiKeys,
                                        onTestBackend = viewModel::testExtractorBackend,
                                        onLockVaultNow = viewModel::lockVault,
                                        onClearCache = { viewModel.clearWebCache(context) },
                                        onOpenBookmarks = { viewModel.openOverlay(ActiveOverlay.BOOKMARKS) },
                                        onOpenHistory = { viewModel.openOverlay(ActiveOverlay.HISTORY) },
                                        onOpenFileManager = { viewModel.openOverlay(ActiveOverlay.FILE_MANAGER) },
                                        onOpenPrivateStore = { viewModel.openOverlay(ActiveOverlay.PRIVATE_STORE) },
                                        onOpenRestrictedMode = { viewModel.openOverlay(ActiveOverlay.ADULT_MODE) },
                                        onOpenAbout = { viewModel.openOverlay(ActiveOverlay.ABOUT) },
                                        onShowMessage = viewModel::emitMessage,
                                    )
                                }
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
                onWatchMedia = viewModel::watchDetectedMedia,
                onSelectMedia = viewModel::openFormatSelection,
                onOpenSettings = { viewModel.selectTab(MainNavTab.SETTINGS) },
                onDismiss = viewModel::dismissDetectionSheet,
            )
        }

        // Format Selection Bottom Sheet
        formatSheetMedia?.let { media ->
            FormatSelectionSheet(
                media = media,
                defaultLocation = settings.defaultLocationEnum,
                defaultTreeUri = settings.defaultTreeUri,
                onWatchFirst = viewModel::watchDetectedMedia,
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

        // Optional Remote Update / Maintenance Dialog published by KazisTube Admin
        activeUpdateDialogConfig?.let { cfg ->
            val forced = cfg.requiresForceUpdate(BuildConfig.VERSION_CODE)
            val dialogTitle = when {
                cfg.maintenanceMode -> strings.maintenanceNoticeTitle
                forced -> strings.mandatoryUpdateTitle
                else -> cfg.updateTitle.ifBlank { strings.updateAvailableTitle }
            }
            val dialogBody = buildString {
                if (cfg.maintenanceMode && cfg.announcement.isNotBlank()) {
                    append(cfg.announcement)
                }
                if (cfg.hasUpdateFor(BuildConfig.VERSION_CODE)) {
                    if (isNotEmpty()) append("\n\n")
                    append("Latest version: v${cfg.latestVersionName} (current: v${BuildConfig.VERSION_NAME})")
                    if (cfg.updateNotes.isNotBlank()) {
                        append("\n\n")
                        append(cfg.updateNotes)
                    }
                } else if (isEmpty() && cfg.announcement.isNotBlank()) {
                    append(cfg.announcement)
                }
            }.ifBlank { "A new app configuration or update is available." }

            AlertDialog(
                onDismissRequest = { if (!forced) viewModel.dismissRemoteUpdateDialog() },
                title = { Text(dialogTitle) },
                text = { Text(dialogBody) },
                confirmButton = {
                    if (cfg.apkDownloadUrl.startsWith("https://", ignoreCase = true)) {
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(cfg.apkDownloadUrl)))
                                }.onFailure {
                                    viewModel.emitMessage("Could not open update URL.")
                                }
                                if (!forced) viewModel.dismissRemoteUpdateDialog()
                            },
                            modifier = Modifier.testTag("remote_update_open_button"),
                        ) {
                            Text(strings.updateNow)
                        }
                    } else if (!forced) {
                        Button(
                            onClick = viewModel::dismissRemoteUpdateDialog,
                            modifier = Modifier.testTag("remote_update_ok_button"),
                        ) {
                            Text("OK")
                        }
                    }
                },
                dismissButton = {
                    if (!forced && cfg.apkDownloadUrl.startsWith("https://", ignoreCase = true)) {
                        TextButton(onClick = viewModel::dismissRemoteUpdateDialog) {
                            Text(strings.dismiss)
                        }
                    }
                },
            )
        }
        }
    }
}

private fun localizedNavLabel(tab: MainNavTab, strings: com.example.ui.i18n.KazisStrings): String = when (tab) {
    MainNavTab.HOME -> strings.navHome
    MainNavTab.BROWSER -> strings.navBrowser
    MainNavTab.DOWNLOADS -> strings.navDownloads
    MainNavTab.GALLERY -> strings.navGallery
    MainNavTab.SETTINGS -> strings.navSettings
}

@Composable
private fun NavTabIcon(
    tab: MainNavTab,
    label: String,
    selected: Boolean,
    activeDownloadCount: Int,
    detectedMediaCount: Int,
) {
    val icon = when (tab) {
        MainNavTab.HOME -> if (selected) Icons.Rounded.Home else Icons.Outlined.Home
        MainNavTab.BROWSER -> if (selected) Icons.Rounded.Language else Icons.Outlined.Language
        MainNavTab.DOWNLOADS -> if (selected) Icons.Rounded.Download else Icons.Outlined.Download
        MainNavTab.GALLERY -> if (selected) Icons.Rounded.PhotoLibrary else Icons.Outlined.PhotoLibrary
        MainNavTab.SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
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
            Icon(icon, contentDescription = label)
        }
    } else {
        Icon(icon, contentDescription = label)
    }
}

private fun openDownloadedFile(
    context: android.content.Context,
    entity: DownloadEntity,
    viewModel: KazisTubeViewModel,
) {
    val uri = DownloadStorageHelper.resolveUri(context, entity)
    if (uri == null) {
        viewModel.emitMessage("File not found on storage.")
        return
    }
    // Open downloaded video & audio directly inside KazisTube's built-in Media3 Player
    if (entity.mimeType.startsWith("video/", ignoreCase = true) ||
        entity.mimeType.startsWith("audio/", ignoreCase = true)
    ) {
        viewModel.openDownloadInInternalPlayer(entity, uri.toString())
        return
    }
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
