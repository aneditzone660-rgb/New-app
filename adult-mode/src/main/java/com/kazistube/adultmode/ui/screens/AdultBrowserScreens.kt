package com.kazistube.adultmode.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.kazistube.adultmode.browser.AdultWebViewIsolation
import com.kazistube.adultmode.data.AdultIsolatedStore
import com.kazistube.adultmode.data.AdultModeRoute
import com.kazistube.adultmode.ui.AdultAmber
import com.kazistube.adultmode.ui.AdultAmberContainer
import com.kazistube.adultmode.ui.AdultEmerald
import com.kazistube.adultmode.ui.AdultEmeraldContainer
import com.kazistube.adultmode.ui.AdultModeController
import com.kazistube.adultmode.ui.components.AdultBadgePill
import com.kazistube.adultmode.ui.components.AdultConfirmDialog
import com.kazistube.adultmode.ui.components.AdultEmptyState
import com.kazistube.adultmode.ui.components.AdultSiteAvatar
import com.kazistube.adultmode.ui.components.AdultTopBar

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun AdultBrowserHomeScreen(
    controller: AdultModeController,
    onLockAndClose: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val activeTab = controller.activeTab
    val settings = controller.settings
    val isolation = controller.isolationStatus
    val isBookmarked = controller.bookmarks.any { it.url.equals(activeTab.url, ignoreCase = true) }

    var addressText by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var menuExpanded by remember { mutableStateOf(false) }
    var pendingDownload by remember { mutableStateOf<Pair<String, String>?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var multiProfileApplied by remember { mutableStateOf(false) }

    LaunchedEffect(controller.webLoadCommandId) {
        val target = controller.webLoadCommandUrl
        if (target != null) {
            if (target.isBlank()) {
                webViewRef?.stopLoading()
                webViewRef?.loadUrl("about:blank")
            } else {
                webViewRef?.loadUrl(target)
            }
        }
    }

    LaunchedEffect(settings.javaScriptEnabled, settings.blockThirdPartyCookies, settings.safeBrowsingEnabled) {
        webViewRef?.let { wv ->
            wv.settings.javaScriptEnabled = settings.javaScriptEnabled
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                wv.settings.safeBrowsingEnabled = settings.safeBrowsingEnabled
            }
            val cm = AdultWebViewIsolation.getIsolatedCookieManager()
            if (cm != null) {
                cm.setAcceptThirdPartyCookies(wv, !settings.blockThirdPartyCookies)
            } else if (AdultWebViewIsolation.isMultiProfileSupported()) {
                runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(wv, !settings.blockThirdPartyCookies) }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.loadUrl("about:blank")
                webViewRef?.destroy()
            }
            webViewRef = null
        }
    }

    Scaffold(
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { controller.navigateActiveTabHome() },
                            modifier = Modifier.testTag("adult_browser_home_button"),
                        ) {
                            Icon(Icons.Rounded.Home, contentDescription = "Adult Browser Home")
                        }
                        OutlinedTextField(
                            value = addressText,
                            onValueChange = { addressText = it },
                            placeholder = { Text("Search or enter HTTPS URL", maxLines = 1) },
                            singleLine = true,
                            leadingIcon = {
                                Icon(
                                    imageVector = if (activeTab.url.startsWith("https://")) Icons.Rounded.Lock else Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = if (activeTab.url.startsWith("https://")) AdultEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(
                                onGo = {
                                    controller.openUrlInActiveTab(addressText)
                                }
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("adult_browser_url_input"),
                        )
                        IconButton(
                            onClick = { controller.navigate(AdultModeRoute.TABS) },
                            modifier = Modifier.testTag("adult_browser_tabs_button"),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.onSurface),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.size(22.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = controller.tabs.size.coerceAtMost(99).toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.testTag("adult_browser_menu_button"),
                            ) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = "Browser menu")
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Website Directory") },
                                    leadingIcon = { Icon(Icons.Rounded.Language, contentDescription = null) },
                                    onClick = { menuExpanded = false; controller.navigate(AdultModeRoute.DIRECTORY) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Bookmarks") },
                                    leadingIcon = { Icon(Icons.Rounded.Bookmarks, contentDescription = null) },
                                    onClick = { menuExpanded = false; controller.navigate(AdultModeRoute.BOOKMARKS) },
                                )
                                DropdownMenuItem(
                                    text = { Text("History") },
                                    leadingIcon = { Icon(Icons.Rounded.History, contentDescription = null) },
                                    onClick = { menuExpanded = false; controller.navigate(AdultModeRoute.HISTORY) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Isolated Downloads") },
                                    leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                                    onClick = { menuExpanded = false; controller.navigate(AdultModeRoute.DOWNLOADS) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Adult Mode Settings") },
                                    leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                                    onClick = { menuExpanded = false; controller.navigate(AdultModeRoute.SETTINGS) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Lock & Exit") },
                                    leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                                    onClick = { menuExpanded = false; onLockAndClose() },
                                )
                            }
                        }
                    }
                    if (activeTab.isLoading && activeTab.url.isNotBlank()) {
                        LinearProgressIndicator(
                            progress = { (activeTab.progress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                        )
                    }
                }
            }
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { webViewRef?.goBack() },
                        enabled = activeTab.canGoBack && activeTab.url.isNotBlank(),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    IconButton(
                        onClick = { webViewRef?.goForward() },
                        enabled = activeTab.canGoForward && activeTab.url.isNotBlank(),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Forward")
                    }
                    IconButton(
                        onClick = {
                            if (activeTab.url.isNotBlank()) {
                                webViewRef?.reload()
                            } else {
                                controller.refreshAll()
                            }
                        },
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(
                        onClick = {
                            if (activeTab.url.isNotBlank()) {
                                controller.toggleBookmark(activeTab.title, activeTab.url)
                            } else {
                                controller.navigate(AdultModeRoute.BOOKMARKS)
                            }
                        },
                    ) {
                        Icon(
                            imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = if (isBookmarked) "Remove bookmark" else "Bookmark page",
                        )
                    }
                    IconButton(
                        onClick = onLockAndClose,
                        modifier = Modifier.testTag("adult_browser_lock_button"),
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = "Lock Adult Mode")
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Isolated WebView stays mounted in background for active navigation, hidden when showing Home dashboard
            AndroidView(
                modifier = if (activeTab.url.isBlank()) Modifier.size(0.dp) else Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        multiProfileApplied = AdultWebViewIsolation.attachIsolatedProfile(this)
                        this.settings.apply {
                            javaScriptEnabled = settings.javaScriptEnabled
                            domStorageEnabled = multiProfileApplied
                            databaseEnabled = false
                            cacheMode = if (multiProfileApplied) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_NO_CACHE
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            setSupportMultipleWindows(false)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                safeBrowsingEnabled = settings.safeBrowsingEnabled
                            }
                        }
                        val isolatedCookies = AdultWebViewIsolation.getIsolatedCookieManager()
                        if (isolatedCookies != null) {
                            isolatedCookies.setAcceptCookie(true)
                            isolatedCookies.setAcceptThirdPartyCookies(this, !settings.blockThirdPartyCookies)
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                controller.onTabProgress(controller.activeTabId, newProgress)
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val nextUrl = request?.url?.toString().orEmpty()
                                if (nextUrl == "about:blank") return false
                                return if (AdultIsolatedStore.isSafeDirectoryUrl(nextUrl)) {
                                    false
                                } else {
                                    onShowMessage("Blocked unsafe or non-HTTPS link.")
                                    true
                                }
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                if (!url.isNullOrBlank() && url != "about:blank") {
                                    controller.onTabPageStarted(controller.activeTabId, url)
                                    addressText = url
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank() && url != "about:blank") {
                                    controller.onTabPageFinished(
                                        tabId = controller.activeTabId,
                                        url = url,
                                        title = view?.title.orEmpty(),
                                        canBack = view?.canGoBack() == true,
                                        canFwd = view?.canGoForward() == true,
                                    )
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?,
                            ) {
                                if (request?.isForMainFrame == true) {
                                    controller.onTabError(
                                        controller.activeTabId,
                                        error?.description?.toString() ?: "Unable to load page.",
                                    )
                                }
                            }

                            override fun onReceivedSslError(
                                view: WebView?,
                                handler: SslErrorHandler?,
                                error: SslError?,
                            ) {
                                handler?.cancel()
                                controller.onTabError(controller.activeTabId, "Blocked insecure SSL certificate.")
                                onShowMessage("Blocked connection with an invalid SSL certificate.")
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?,
                            ): Boolean {
                                controller.onTabError(controller.activeTabId, "Isolated browser renderer restarted safely.")
                                onShowMessage("Browser tab restarted after a renderer crash.")
                                return true
                            }
                        }
                        setDownloadListener(DownloadListener { url, _, contentDisposition, mimeType, _ ->
                            val guessed = URLUtil.guessFileName(url, contentDisposition, mimeType)
                            pendingDownload = url to guessed
                        })
                        webViewRef = this
                        if (activeTab.url.isNotBlank()) {
                            loadUrl(activeTab.url)
                        }
                    }
                },
                update = { wv ->
                    webViewRef = wv
                    controller.updateTabNavState(activeTab.id, wv.canGoBack(), wv.canGoForward())
                },
            )

            // Adult Browser Home Dashboard (shown whenever tab URL is blank)
            if (activeTab.url.isBlank()) {
                val enabledSites = controller.directory.filter { it.enabled }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Shield,
                                        contentDescription = null,
                                        tint = if (isolation.multiProfileSupported) AdultEmerald else AdultAmber,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = "Adult Mode Browser",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                AdultBadgePill(
                                    label = isolation.modeLabel,
                                    containerColor = if (isolation.multiProfileSupported) AdultEmeraldContainer else AdultAmberContainer,
                                    contentColor = if (isolation.multiProfileSupported) AdultEmerald else AdultAmber,
                                )
                                Text(
                                    text = isolation.details,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    item {
                        Text(
                            text = "Isolated Workspace",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            QuickActionTile(
                                icon = Icons.Rounded.Language,
                                label = "Directory",
                                count = "${controller.directory.size}",
                                modifier = Modifier.weight(1f),
                                onClick = { controller.navigate(AdultModeRoute.DIRECTORY) },
                            )
                            QuickActionTile(
                                icon = Icons.Rounded.Bookmarks,
                                label = "Bookmarks",
                                count = "${controller.bookmarks.size}",
                                modifier = Modifier.weight(1f),
                                onClick = { controller.navigate(AdultModeRoute.BOOKMARKS) },
                            )
                            QuickActionTile(
                                icon = Icons.Rounded.History,
                                label = "History",
                                count = "${controller.history.size}",
                                modifier = Modifier.weight(1f),
                                onClick = { controller.navigate(AdultModeRoute.HISTORY) },
                            )
                            QuickActionTile(
                                icon = Icons.Rounded.Download,
                                label = "Downloads",
                                count = "${controller.downloads.size}",
                                modifier = Modifier.weight(1f),
                                onClick = { controller.navigate(AdultModeRoute.DOWNLOADS) },
                            )
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Your Website Directory",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            androidx.compose.material3.TextButton(
                                onClick = { controller.navigate(AdultModeRoute.DIRECTORY) },
                            ) {
                                Text("Manage")
                            }
                        }
                        if (enabledSites.isEmpty()) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.Rounded.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = "No websites added yet",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "KazisTube does not preload unverified adult websites. Add your own official HTTPS sites in the Directory.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }

                    if (enabledSites.isNotEmpty()) {
                        items(enabledSites, key = { it.id }) { site ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { controller.openUrlInActiveTab(site.url) },
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AdultSiteAvatar(site.title, site.url, site.logoUrl, size = 44.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(site.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            site.description.ifBlank { site.url },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    AdultBadgePill(
                                        label = site.category,
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDownload?.let { (dlUrl, dlName) ->
        AdultConfirmDialog(
            title = "Download to Isolated Storage?",
            message = "Save \"$dlName\" privately inside Adult Mode's isolated folder (.nomedia — hidden from Gallery and normal Downloads)?",
            confirmLabel = "Download",
            onConfirm = {
                pendingDownload = null
                controller.startIsolatedDownload(dlUrl, dlName)
            },
            onDismiss = { pendingDownload = null },
        )
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    count: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(count, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun AdultTabsScreen(
    controller: AdultModeController,
    onBack: () -> Unit,
) {
    var confirmCloseAll by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            AdultTopBar(
                title = "Isolated Browser Tabs",
                subtitle = "${controller.tabs.size} open tab(s)",
                onBack = onBack,
                actions = {
                    IconButton(onClick = { confirmCloseAll = true }) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Close all tabs")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { controller.createNewTab() },
                modifier = Modifier.testTag("adult_new_tab_fab"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "New isolated tab")
            }
        }
    ) { padding ->
        if (controller.tabs.isEmpty()) {
            AdultEmptyState(
                icon = Icons.Rounded.Tab,
                title = "No open tabs",
                description = "Create a new isolated browsing tab.",
                actionLabel = "New Tab",
                onAction = { controller.createNewTab() },
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                items(controller.tabs, key = { it.id }) { tab ->
                    val isActive = tab.id == controller.activeTabId
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clickable { controller.switchTab(tab.id) },
                        shape = RoundedCornerShape(16.dp),
                        border = if (isActive) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = tab.title.ifBlank { "New Tab" },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { controller.closeTab(tab.id) },
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close tab", modifier = Modifier.size(18.dp))
                                }
                            }
                            Column {
                                Text(
                                    text = tab.url.ifBlank { "Adult Browser Home" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (isActive) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Active",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmCloseAll) {
        AdultConfirmDialog(
            title = "Close All Isolated Tabs?",
            message = "This closes every open tab in Adult Mode and returns to a blank New Tab.",
            confirmLabel = "Close All",
            isDestructive = true,
            onConfirm = {
                confirmCloseAll = false
                val ids = controller.tabs.map { it.id }
                ids.forEach { controller.closeTab(it) }
            },
            onDismiss = { confirmCloseAll = false },
        )
    }
}
