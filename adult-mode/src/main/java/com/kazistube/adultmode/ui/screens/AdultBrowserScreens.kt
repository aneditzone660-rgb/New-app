package com.kazistube.adultmode.ui.screens

import android.annotation.SuppressLint
import android.content.Context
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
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
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.kazistube.adultmode.browser.AdultWebViewIsolation
import com.kazistube.adultmode.data.AdultDirectorySite
import com.kazistube.adultmode.data.AdultIsolatedStore
import com.kazistube.adultmode.data.AdultModeRoute
import com.kazistube.adultmode.data.AdultModeSettings
import com.kazistube.adultmode.data.AdultSiteAvailability
import java.net.URI
import com.kazistube.adultmode.ui.AdultAmber
import com.kazistube.adultmode.ui.AdultAmberContainer
import com.kazistube.adultmode.ui.AdultEmerald
import com.kazistube.adultmode.ui.AdultEmeraldContainer
import com.kazistube.adultmode.ui.AdultModeController
import com.kazistube.adultmode.ui.AdultRose
import com.kazistube.adultmode.ui.AdultRoseContainer
import com.kazistube.adultmode.ui.components.AdultBadgePill
import com.kazistube.adultmode.ui.components.AdultConfirmDialog
import com.kazistube.adultmode.ui.components.AdultEmptyState
import com.kazistube.adultmode.ui.components.AdultSiteAvatar
import com.kazistube.adultmode.ui.components.AdultTopBar

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun AdultBrowserHomeScreen(
    controller: AdultModeController,
    webViewPool: MutableMap<String, WebView>,
    onLockAndClose: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val activeTab = controller.activeTab
    val settings = controller.settings
    val isolation = controller.isolationStatus
    val focusManager = LocalFocusManager.current
    val isBookmarked = activeTab.url.isNotBlank() &&
        controller.bookmarks.any { it.url.equals(activeTab.url, ignoreCase = true) }

    var addressText by remember(activeTab.id) { mutableStateOf(activeTab.url) }
    var isAddressFocused by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var showDownloadUrlDialog by remember { mutableStateOf(false) }
    var pendingDownload by remember { mutableStateOf<Triple<String, String, String?>?>(null) }

    // Adult Websites homepage shortcut directory state
    var shortcutSearchQuery by remember { mutableStateOf("") }
    var selectedShortcutCategory by remember { mutableStateOf("All") }
    var showAddShortcutDialog by remember { mutableStateOf(false) }
    var editingShortcut by remember { mutableStateOf<AdultDirectorySite?>(null) }
    var deleteShortcutCandidate by remember { mutableStateOf<AdultDirectorySite?>(null) }

    LaunchedEffect(activeTab.id, activeTab.url, isAddressFocused) {
        if (!isAddressFocused) {
            addressText = activeTab.url
        }
    }

    // Consume forced navigation commands strictly for the targeted tab
    LaunchedEffect(controller.webLoadCommandId, activeTab.id) {
        val cmdId = controller.webLoadCommandId
        val targetTabId = controller.webLoadCommandTabId
        val targetUrl = controller.webLoadCommandUrl
        if (targetTabId == activeTab.id && targetUrl != null) {
            val wv = webViewPool[targetTabId]
            if (wv != null) {
                if (targetUrl.isBlank()) {
                    wv.stopLoading()
                    wv.loadUrl("about:blank")
                } else {
                    wv.loadUrl(targetUrl)
                }
                controller.consumeWebLoadCommand(cmdId)
            }
        }
    }

    // Keep security & privacy settings synchronized across every open isolated tab WebView
    LaunchedEffect(settings.javaScriptEnabled, settings.blockThirdPartyCookies, settings.safeBrowsingEnabled, webViewPool.size) {
        webViewPool.values.forEach { wv ->
            applyIsolatedWebViewSettings(wv, settings)
        }
    }

    val submitAddress: () -> Unit = {
        focusManager.clearFocus()
        controller.openUrlInActiveTab(addressText)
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
                            onClick = {
                                focusManager.clearFocus()
                                controller.navigateActiveTabHome()
                            },
                            modifier = Modifier.testTag("adult_browser_home_button"),
                        ) {
                            Icon(Icons.Rounded.Home, contentDescription = "Adult Browser Home")
                        }
                        OutlinedTextField(
                            value = addressText,
                            onValueChange = { addressText = it },
                            placeholder = { Text("Search or HTTPS URL", maxLines = 1) },
                            singleLine = true,
                            leadingIcon = {
                                Icon(
                                    imageVector = if (activeTab.url.startsWith("https://")) Icons.Rounded.Lock else Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = if (activeTab.url.startsWith("https://")) AdultEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (addressText.isNotEmpty() && isAddressFocused) {
                                        IconButton(
                                            onClick = { addressText = "" },
                                            modifier = Modifier.testTag("adult_browser_clear_url_button"),
                                        ) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = "Clear URL",
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = submitAddress,
                                        modifier = Modifier.testTag("adult_browser_go_button"),
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.ArrowForward,
                                            contentDescription = "Open URL or search",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { submitAddress() }),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .onFocusChanged { isAddressFocused = it.isFocused }
                                .testTag("adult_browser_url_input"),
                        )
                        IconButton(
                            onClick = {
                                focusManager.clearFocus()
                                controller.navigate(AdultModeRoute.TABS)
                            },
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
                                        modifier = Modifier.testTag("adult_browser_tab_count"),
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
                                    text = { Text("New Tab") },
                                    leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                                    onClick = { menuExpanded = false; controller.createNewTab() },
                                )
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
                                    text = { Text("Download HTTPS Link") },
                                    leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                                    onClick = { menuExpanded = false; showDownloadUrlDialog = true },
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
                        onClick = {
                            val wv = webViewPool[activeTab.id]
                            if (wv?.canGoBack() == true) wv.goBack()
                        },
                        enabled = activeTab.canGoBack && activeTab.url.isNotBlank(),
                        modifier = Modifier.testTag("adult_browser_back_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    IconButton(
                        onClick = {
                            val wv = webViewPool[activeTab.id]
                            if (wv?.canGoForward() == true) wv.goForward()
                        },
                        enabled = activeTab.canGoForward && activeTab.url.isNotBlank(),
                        modifier = Modifier.testTag("adult_browser_forward_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Forward")
                    }
                    IconButton(
                        onClick = {
                            val wv = webViewPool[activeTab.id]
                            if (activeTab.isLoading && activeTab.url.isNotBlank()) {
                                wv?.stopLoading()
                                controller.onTabProgress(activeTab.id, 100)
                            } else if (activeTab.url.isNotBlank()) {
                                controller.retryActiveTab()
                            } else {
                                controller.refreshAll()
                            }
                        },
                        modifier = Modifier.testTag("adult_browser_reload_button"),
                    ) {
                        Icon(
                            imageVector = if (activeTab.isLoading && activeTab.url.isNotBlank()) Icons.Rounded.Close else Icons.Rounded.Refresh,
                            contentDescription = if (activeTab.isLoading && activeTab.url.isNotBlank()) "Stop loading" else "Reload",
                        )
                    }
                    IconButton(
                        onClick = {
                            if (activeTab.url.isNotBlank()) {
                                controller.toggleBookmark(activeTab.title, activeTab.url)
                            } else {
                                controller.navigate(AdultModeRoute.BOOKMARKS)
                            }
                        },
                        modifier = Modifier.testTag("adult_browser_bookmark_button"),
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
            // Each open tab owns a dedicated isolated WebView retained inside AdultModeFeature's webViewPool
            key(activeTab.id) {
                val tabId = activeTab.id
                AndroidView(
                    modifier = if (activeTab.url.isBlank() || activeTab.lastError != null) {
                        Modifier.size(0.dp)
                    } else {
                        Modifier.fillMaxSize()
                    },
                    factory = { ctx ->
                        obtainOrCreateIsolatedTabWebView(
                            context = ctx,
                            tabId = tabId,
                            initialUrl = activeTab.url,
                            settings = settings,
                            webViewPool = webViewPool,
                            controller = controller,
                            onDownloadRequested = { dlUrl, guessedName, referer ->
                                pendingDownload = Triple(dlUrl, guessedName, referer)
                            },
                            onShowMessage = onShowMessage,
                        ).also { wv ->
                            if (controller.webLoadCommandTabId == tabId && controller.webLoadCommandUrl != null) {
                                val cmdUrl = controller.webLoadCommandUrl.orEmpty()
                                if (cmdUrl.isNotBlank()) {
                                    wv.loadUrl(cmdUrl)
                                } else {
                                    wv.loadUrl("about:blank")
                                }
                                controller.consumeWebLoadCommand(controller.webLoadCommandId)
                            }
                        }
                    },
                    update = { wv ->
                        controller.updateTabNavState(tabId, wv.canGoBack(), wv.canGoForward())
                    },
                )
            }

            // Full error / SSL blocked page when a loaded URL fails
            if (activeTab.url.isNotBlank() && activeTab.lastError != null) {
                BrowserErrorState(
                    url = activeTab.url,
                    errorMessage = activeTab.lastError,
                    onRetry = { controller.retryActiveTab() },
                    onBackHome = { controller.navigateActiveTabHome() },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Adult Browser Home Dashboard (shown whenever tab URL is blank)
            if (activeTab.url.isBlank()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("adult_browser_home_list"),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (activeTab.lastError != null) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = AdultRoseContainer),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("adult_browser_error_banner"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = AdultRose,
                                    )
                                    Text(
                                        text = activeTab.lastError,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(onClick = { controller.clearActiveTabError() }) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Dismiss error",
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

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

                    val enabledSites = controller.directory.filter { it.enabled }
                    val filterCategories = listOf("All", "Favorites") + controller.categories
                    val filteredShortcuts = enabledSites.filter { site ->
                        val matchesCat = when (selectedShortcutCategory) {
                            "All" -> true
                            "Favorites" -> site.isFavorite
                            else -> site.category.equals(selectedShortcutCategory, ignoreCase = true)
                        }
                        val q = shortcutSearchQuery.trim()
                        val matchesQuery = q.isEmpty() ||
                            site.title.contains(q, ignoreCase = true) ||
                            site.url.contains(q, ignoreCase = true) ||
                            site.description.contains(q, ignoreCase = true) ||
                            site.category.contains(q, ignoreCase = true)
                        matchesCat && matchesQuery
                    }

                    item {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.testTag("adult_websites_section"),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Adult Websites",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    AdultBadgePill(
                                        label = "${filteredShortcuts.size}",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = { showAddShortcutDialog = true },
                                        modifier = Modifier.testTag("adult_websites_add_button"),
                                    ) {
                                        Icon(
                                            Icons.Rounded.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(" Add")
                                    }
                                    TextButton(
                                        onClick = { controller.navigate(AdultModeRoute.DIRECTORY) },
                                        modifier = Modifier.testTag("adult_websites_manage_button"),
                                    ) {
                                        Text("Manage")
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Safe HTTPS starter shortcuts — star favorites, verify availability on demand, or add your own HTTPS links privately.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = { controller.verifyAllSitesAvailability() },
                                    enabled = !controller.isVerifyingAllSites && enabledSites.isNotEmpty(),
                                    modifier = Modifier.testTag("adult_websites_verify_all"),
                                ) {
                                    Icon(
                                        Icons.Rounded.VerifiedUser,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(if (controller.isVerifyingAllSites) " Checking…" else " Verify")
                                }
                            }
                            OutlinedTextField(
                                value = shortcutSearchQuery,
                                onValueChange = { shortcutSearchQuery = it },
                                placeholder = { Text("Search website shortcuts…") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = if (shortcutSearchQuery.isNotEmpty()) {
                                    {
                                        IconButton(
                                            onClick = { shortcutSearchQuery = "" },
                                            modifier = Modifier.testTag("adult_websites_search_clear"),
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Clear shortcut search")
                                        }
                                    }
                                } else null,
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("adult_websites_search"),
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(filterCategories) { cat ->
                                    FilterChip(
                                        selected = selectedShortcutCategory == cat,
                                        onClick = { selectedShortcutCategory = cat },
                                        leadingIcon = if (cat == "Favorites") {
                                            { Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                        } else null,
                                        label = { Text(cat) },
                                        modifier = Modifier.testTag("adult_websites_cat_${cat.lowercase()}"),
                                    )
                                }
                            }
                        }
                    }

                    if (filteredShortcuts.isEmpty()) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Rounded.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = if (enabledSites.isEmpty()) "No website shortcuts yet" else "No matching shortcuts",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = if (enabledSites.isEmpty()) {
                                            "Add your own official HTTPS sites or restore starter shortcuts."
                                        } else {
                                            "Try clearing your search or choosing another category."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (enabledSites.isEmpty()) {
                                            OutlinedButton(onClick = { controller.restoreDefaultShortcuts() }) {
                                                Text("Restore Starters")
                                            }
                                        }
                                        Button(onClick = { showAddShortcutDialog = true }) {
                                            Text("Add Shortcut")
                                        }
                                    }
                                }
                            }
                        }
                    } else if (selectedShortcutCategory == "All" && shortcutSearchQuery.isBlank()) {
                        val favorites = filteredShortcuts.filter { it.isFavorite }
                        if (favorites.isNotEmpty()) {
                            item(key = "cat_header_favorites_pinned") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.Star,
                                            contentDescription = null,
                                            tint = AdultAmber,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = "Favorites",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = AdultAmber,
                                        )
                                    }
                                    Text(
                                        text = "${favorites.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            items(favorites.chunked(2), key = { row -> "fav_${row.joinToString("_") { it.id }}" }) { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    pair.forEach { site ->
                                        AdultWebsiteShortcutTile(
                                            site = site,
                                            availability = controller.getSiteAvailability(site.id),
                                            modifier = Modifier.weight(1f),
                                            testTagPrefix = "adult_fav_shortcut",
                                            onOpen = { controller.openUrlInActiveTab(site.url) },
                                            onOpenNewTab = { controller.createNewTab(site.url) },
                                            onToggleFavorite = { controller.toggleSiteFavorite(site.id) },
                                            onVerify = { controller.verifySiteAvailability(site) },
                                            onEdit = { editingShortcut = site },
                                            onRemove = { deleteShortcutCandidate = site },
                                        )
                                    }
                                    if (pair.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        val grouped = filteredShortcuts.groupBy { it.category }
                        grouped.forEach { (categoryName, sitesInCategory) ->
                            item(key = "cat_header_$categoryName") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = categoryName,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = "${sitesInCategory.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            items(sitesInCategory.chunked(2), key = { row -> "row_${categoryName}_${row.joinToString("_") { it.id }}" }) { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    pair.forEach { site ->
                                        AdultWebsiteShortcutTile(
                                            site = site,
                                            availability = controller.getSiteAvailability(site.id),
                                            modifier = Modifier.weight(1f),
                                            onOpen = { controller.openUrlInActiveTab(site.url) },
                                            onOpenNewTab = { controller.createNewTab(site.url) },
                                            onToggleFavorite = { controller.toggleSiteFavorite(site.id) },
                                            onVerify = { controller.verifySiteAvailability(site) },
                                            onEdit = { editingShortcut = site },
                                            onRemove = { deleteShortcutCandidate = site },
                                        )
                                    }
                                    if (pair.size == 1) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    } else {
                        items(filteredShortcuts.chunked(2), key = { row -> "flt_${row.joinToString("_") { it.id }}" }) { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { site ->
                                    AdultWebsiteShortcutTile(
                                        site = site,
                                        availability = controller.getSiteAvailability(site.id),
                                        modifier = Modifier.weight(1f),
                                        onOpen = { controller.openUrlInActiveTab(site.url) },
                                        onOpenNewTab = { controller.createNewTab(site.url) },
                                        onToggleFavorite = { controller.toggleSiteFavorite(site.id) },
                                        onVerify = { controller.verifySiteAvailability(site) },
                                        onEdit = { editingShortcut = site },
                                        onRemove = { deleteShortcutCandidate = site },
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddShortcutDialog || editingShortcut != null) {
        DirectorySiteEditorDialog(
            existing = editingShortcut,
            categories = controller.categories,
            onDismiss = {
                showAddShortcutDialog = false
                editingShortcut = null
            },
            onSave = { title, url, cat, desc, logoUrl, enabled ->
                controller.saveDirectorySite(editingShortcut?.id, title, url, cat, desc, logoUrl, enabled)
                    .onSuccess {
                        showAddShortcutDialog = false
                        editingShortcut = null
                        onShowMessage("Website shortcut saved securely.")
                    }
                    .onFailure { onShowMessage(it.message ?: "Could not save shortcut.") }
            },
        )
    }

    deleteShortcutCandidate?.let { site ->
        AdultConfirmDialog(
            title = "Remove Shortcut?",
            message = "Remove \"${site.title}\" from your Adult Websites shortcuts?",
            confirmLabel = "Remove",
            isDestructive = true,
            onConfirm = {
                deleteShortcutCandidate = null
                controller.removeDirectorySite(site.id)
            },
            onDismiss = { deleteShortcutCandidate = null },
        )
    }

    if (showDownloadUrlDialog) {
        DirectIsolatedDownloadDialog(
            defaultUrl = activeTab.url,
            onDownload = { dlUrl, customName ->
                showDownloadUrlDialog = false
                controller.startIsolatedDownload(
                    url = dlUrl,
                    suggestedName = customName,
                    referer = activeTab.url.takeIf { it.startsWith("https://") },
                )
            },
            onDismiss = { showDownloadUrlDialog = false },
        )
    }

    pendingDownload?.let { (dlUrl, dlName, referer) ->
        AdultConfirmDialog(
            title = "Download to Isolated Storage?",
            message = "Save \"$dlName\" privately inside Adult Mode's isolated folder (.nomedia — hidden from Gallery and normal Downloads)?",
            confirmLabel = "Download",
            onConfirm = {
                pendingDownload = null
                controller.startIsolatedDownload(dlUrl, dlName, referer)
            },
            onDismiss = { pendingDownload = null },
        )
    }
}

@Composable
internal fun SiteAvailabilityPill(
    status: AdultSiteAvailability,
    modifier: Modifier = Modifier,
) {
    when (status) {
        AdultSiteAvailability.Unchecked -> AdultBadgePill(
            label = "Not verified",
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier,
        )
        AdultSiteAvailability.Checking -> AdultBadgePill(
            label = "Checking…",
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = modifier,
        )
        is AdultSiteAvailability.Reachable -> AdultBadgePill(
            label = "Online (${status.httpCode})",
            containerColor = AdultEmeraldContainer,
            contentColor = AdultEmerald,
            modifier = modifier,
        )
        is AdultSiteAvailability.Restricted -> AdultBadgePill(
            label = "Restricted (${status.httpCode})",
            containerColor = AdultAmberContainer,
            contentColor = AdultAmber,
            modifier = modifier,
        )
        is AdultSiteAvailability.Unavailable -> AdultBadgePill(
            label = "Unavailable",
            containerColor = AdultRoseContainer,
            contentColor = AdultRose,
            modifier = modifier,
        )
    }
}

@Composable
private fun AdultWebsiteShortcutTile(
    site: AdultDirectorySite,
    availability: AdultSiteAvailability,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "adult_shortcut",
    onOpen: () -> Unit,
    onOpenNewTab: () -> Unit,
    onToggleFavorite: () -> Unit,
    onVerify: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val hostLabel = remember(site.url) {
        runCatching { URI(site.url).host.orEmpty().removePrefix("www.") }.getOrDefault(site.url)
    }
    Card(
        modifier = modifier
            .clickable(onClick = onOpen)
            .testTag("${testTagPrefix}_card_${site.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 6.dp, end = 0.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AdultSiteAvatar(site.title, site.url, site.logoUrl, size = 38.dp)
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.testTag("${testTagPrefix}_menu_${site.id}"),
                    ) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = "Shortcut options for ${site.title}",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Open") },
                            leadingIcon = { Icon(Icons.Rounded.Language, contentDescription = null) },
                            onClick = { menuOpen = false; onOpen() },
                        )
                        DropdownMenuItem(
                            text = { Text("Open in New Tab") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null) },
                            onClick = { menuOpen = false; onOpenNewTab() },
                        )
                        DropdownMenuItem(
                            text = { Text("Verify Availability") },
                            leadingIcon = { Icon(Icons.Rounded.VerifiedUser, contentDescription = null) },
                            onClick = { menuOpen = false; onVerify() },
                        )
                        DropdownMenuItem(
                            text = { Text("Edit Shortcut") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                            onClick = { menuOpen = false; onEdit() },
                        )
                        DropdownMenuItem(
                            text = { Text("Remove") },
                            leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = AdultRose) },
                            onClick = { menuOpen = false; onRemove() },
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = site.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = hostLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag("${testTagPrefix}_fav_${site.id}"),
                ) {
                    Icon(
                        imageVector = if (site.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = if (site.isFavorite) "Remove ${site.title} from favorites" else "Favorite ${site.title}",
                        tint = if (site.isFavorite) AdultAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Box(modifier = Modifier.padding(end = 12.dp)) {
                SiteAvailabilityPill(status = availability)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun applyIsolatedWebViewSettings(webView: WebView, settings: AdultModeSettings) {
    val multiProfile = AdultWebViewIsolation.isMultiProfileSupported()
    webView.settings.apply {
        javaScriptEnabled = settings.javaScriptEnabled
        domStorageEnabled = multiProfile
        databaseEnabled = false
        cacheMode = if (multiProfile) WebSettings.LOAD_DEFAULT else WebSettings.LOAD_NO_CACHE
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        setSupportMultipleWindows(false)
        userAgentString = AdultWebViewIsolation.ISOLATED_USER_AGENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            safeBrowsingEnabled = settings.safeBrowsingEnabled
        }
    }
    val isolatedCookies = AdultWebViewIsolation.getIsolatedCookieManager()
    if (isolatedCookies != null) {
        isolatedCookies.setAcceptCookie(true)
        isolatedCookies.setAcceptThirdPartyCookies(webView, !settings.blockThirdPartyCookies)
    } else {
        // Fallback mode: disable third-party cookies on this WebView instance without wiping normal cookies
        runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false) }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun obtainOrCreateIsolatedTabWebView(
    context: Context,
    tabId: String,
    initialUrl: String,
    settings: AdultModeSettings,
    webViewPool: MutableMap<String, WebView>,
    controller: AdultModeController,
    onDownloadRequested: (url: String, fileName: String, referer: String?) -> Unit,
    onShowMessage: (String) -> Unit,
): WebView {
    val existing = webViewPool[tabId]
    if (existing != null) {
        (existing.parent as? ViewGroup)?.removeView(existing)
        applyIsolatedWebViewSettings(existing, settings)
        return existing
    }
    val wv = WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        AdultWebViewIsolation.attachIsolatedProfile(this)
        applyIsolatedWebViewSettings(this, settings)
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                controller.onTabProgress(tabId, newProgress)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    controller.onTabTitleChanged(tabId, title)
                }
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
                    controller.onTabPageStarted(tabId, url)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (!url.isNullOrBlank() && url != "about:blank") {
                    controller.onTabPageFinished(
                        tabId = tabId,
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
                        tabId,
                        error?.description?.toString() ?: "Unable to load page.",
                    )
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?,
            ) {
                // NEVER bypass SSL certificate validation
                handler?.cancel()
                controller.onTabError(tabId, "Blocked insecure SSL certificate. Connection cancelled for your safety.")
                onShowMessage("Blocked connection with an invalid SSL certificate.")
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?,
            ): Boolean {
                webViewPool.remove(tabId)
                controller.onTabError(tabId, "Isolated browser renderer stopped safely. Tap Retry to reload.")
                onShowMessage("Browser tab renderer stopped safely.")
                return true
            }
        }
        setDownloadListener(DownloadListener { url, _, contentDisposition, mimeType, _ ->
            val guessed = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val referer = this.url?.takeIf { it.startsWith("https://") }
            onDownloadRequested(url, guessed, referer)
        })
        if (initialUrl.isNotBlank() && AdultIsolatedStore.isSafeDirectoryUrl(initialUrl)) {
            loadUrl(initialUrl)
        }
    }
    webViewPool[tabId] = wv
    return wv
}

@Composable
private fun BrowserErrorState(
    url: String,
    errorMessage: String,
    onRetry: () -> Unit,
    onBackHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = AdultRose,
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Page Could Not Load",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = url,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onBackHome) {
                    Text("Back Home")
                }
                Button(onClick = onRetry) {
                    Text("Retry")
                }
            }
        }
    }
}

@Composable
private fun DirectIsolatedDownloadDialog(
    defaultUrl: String,
    onDownload: (url: String, fileName: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var urlInput by remember { mutableStateOf(defaultUrl) }
    var nameInput by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Download HTTPS Link", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Saves directly into Adult Mode's isolated .nomedia folder. Only safe HTTPS links are accepted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("HTTPS file or media URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("File name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onDownload(urlInput.trim(), nameInput.trim()) },
                enabled = urlInput.isNotBlank(),
            ) {
                Text("Download")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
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
                itemsIndexed(controller.tabs, key = { _, tab -> tab.id }) { index, tab ->
                    val isActive = tab.id == controller.activeTabId
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clickable { controller.switchTab(tab.id) }
                            .testTag("adult_tab_card_$index"),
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
                                    modifier = Modifier.testTag("adult_tab_close_$index"),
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
                controller.closeAllTabs()
            },
            onDismiss = { confirmCloseAll = false },
        )
    }
}
