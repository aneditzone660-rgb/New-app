package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.media.MediaExtractorEngine
import com.example.media.WebMediaDetectorScripts
import com.example.model.BrowserTab
import com.example.util.NetworkConnectivityHelper
import com.example.util.UrlAndFormatUtils
import android.util.Log
import kotlinx.coroutines.flow.SharedFlow
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

private class ValidatedMediaBridge(
    private val expectedTabId: String,
    private val onPayload: (tabId: String, json: String) -> Unit,
) {
    /**
     * Strictly validates payload length and JSON structure before forwarding.
     * Exposes NO file access, reflection, or command execution capabilities.
     */
    @JavascriptInterface
    fun onMediaCandidate(rawJson: String?) {
        if (rawJson.isNullOrBlank() || rawJson.length > 16_384) return
        val isValid = runCatching {
            val obj = JSONObject(rawJson)
            val url = obj.optString("url")
            UrlAndFormatUtils.isSafeWebUrl(url)
        }.getOrDefault(false)
        if (isValid) {
            onPayload(expectedTabId, rawJson)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    tabs: List<BrowserTab>,
    activeTabId: String,
    homeUrl: String,
    isOnline: Boolean,
    isCurrentBookmarked: Boolean,
    autoDetectEnabled: Boolean,
    navigationCommand: SharedFlow<Pair<String, String>>,
    manualScanRequest: SharedFlow<String>,
    onNavigateInput: (String) -> Unit,
    onCreateTab: () -> Unit,
    onSwitchTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onPageStarted: (String, String) -> Unit,
    onProgressChanged: (String, Int) -> Unit,
    onPageFinished: (String, String, String?, Boolean, Boolean) -> Unit,
    onPageError: (tabId: String, title: String, message: String, isOffline: Boolean, httpCode: Int) -> Unit,
    onAutoNetworkMedia: (String, String) -> Unit,
    onDomMediaPayload: (String, String) -> Unit,
    onManualScanTrigger: () -> Unit,
    onManualScanResult: (String, String) -> Unit,
    onOpenDetectedSheet: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleDesktopMode: (String) -> Unit,
    onToggleAutoDetect: () -> Unit,
    onClearCache: () -> Unit,
    onGoHomeScreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()

    var addressInput by remember(activeTab.id, activeTab.url) { mutableStateOf(activeTab.url) }
    var showTabSwitcher by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var fullscreenView by remember { mutableStateOf<View?>(null) }
    var fullscreenCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    // Cache live WebView instances (capped to reduce renderer memory pressure)
    val webViewCache = remember { mutableStateMapOf<String, WebView>() }
    val webViewDisposedFlags = remember { mutableMapOf<String, AtomicBoolean>() }
    val webViewLastUsed = remember { mutableMapOf<String, Long>() }
    // Track tabs whose renderer crashed so we don't spin-loop recreating a dead WebView
    val crashedTabIds = remember { mutableStateMapOf<String, Boolean>() }

    fun evictAndDestroyTab(tabId: String) {
        webViewDisposedFlags.remove(tabId)?.set(true)
        webViewLastUsed.remove(tabId)
        webViewCache.remove(tabId)?.let { destroyWebViewSafely(it) }
    }

    fun reloadOrRecreateActiveTab() {
        val tabId = activeTab.id
        val wasCrashed = crashedTabIds.remove(tabId) == true
        val existing = webViewCache[tabId]
        if (wasCrashed || existing == null) {
            evictAndDestroyTab(tabId)
            onPageStarted(tabId, activeTab.url)
        } else {
            existing.reload()
        }
    }

    // Track most recently used timestamp for LRU eviction
    LaunchedEffect(activeTab.id) {
        webViewLastUsed[activeTab.id] = System.currentTimeMillis()
        // Keep active tab resumed and high priority; pause/waive inactive background tabs
        webViewCache.forEach { (id, wv) ->
            if (id == activeTab.id) {
                runCatching {
                    wv.onResume()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
                    }
                }
            } else {
                runCatching {
                    wv.onPause()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
                    }
                }
            }
        }
    }

    // Clean up closed tabs' WebViews and cap total live renderers to prevent OOM kills
    LaunchedEffect(tabs.map { it.id }, activeTab.id) {
        val aliveIds = tabs.map { it.id }.toSet()
        val deadIds = webViewCache.keys.filter { it !in aliveIds }
        deadIds.forEach { id ->
            crashedTabIds.remove(id)
            evictAndDestroyTab(id)
        }
        crashedTabIds.keys.filter { it !in aliveIds }.forEach { crashedTabIds.remove(it) }

        val maxLiveWebViews = 3
        if (webViewCache.size > maxLiveWebViews) {
            val evictCandidates = webViewCache.keys
                .filter { it != activeTab.id }
                .sortedBy { webViewLastUsed[it] ?: 0L }
                .take(webViewCache.size - maxLiveWebViews)
            evictCandidates.forEach { evictAndDestroyTab(it) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { fullscreenCallback?.onCustomViewHidden() }
            fullscreenView = null
            fullscreenCallback = null
            val allIds = webViewCache.keys.toList()
            allIds.forEach { evictAndDestroyTab(it) }
            webViewDisposedFlags.values.forEach { it.set(true) }
            webViewDisposedFlags.clear()
            webViewLastUsed.clear()
            crashedTabIds.clear()
        }
    }

    // Handle external navigation commands from ViewModel
    LaunchedEffect(navigationCommand) {
        navigationCommand.collect { (tabId, url) ->
            // Clear crash flag so AndroidView.update creates a fresh WebView at the new URL
            crashedTabIds.remove(tabId)
            val wv = webViewCache[tabId]
            if (wv != null && webViewDisposedFlags[tabId]?.get() != true) {
                wv.loadUrl(url)
            }
        }
    }

    // Handle manual detection requests from toolbar
    LaunchedEffect(manualScanRequest) {
        manualScanRequest.collect { tabId ->
            val wv = webViewCache[tabId]
            if (wv == null || crashedTabIds[tabId] == true || webViewDisposedFlags[tabId]?.get() == true) {
                onManualScanResult(tabId, "{}")
            } else {
                wv.evaluateJavascript(WebMediaDetectorScripts.MANUAL_SCAN_JS) { value ->
                    // evaluateJavascript returns a JSON-encoded string literal
                    val unwrapped = runCatching {
                        if (value.isNullOrBlank() || value == "null") "{}"
                        else org.json.JSONTokener(value).nextValue().toString()
                    }.getOrDefault("{}")
                    onManualScanResult(tabId, unwrapped)
                }
            }
        }
    }

    // Sync desktop user-agent dynamically when toggled (clean standard Chrome UA)
    LaunchedEffect(activeTab.id, activeTab.isDesktopMode) {
        val wv = webViewCache[activeTab.id] ?: return@LaunchedEffect
        if (webViewDisposedFlags[activeTab.id]?.get() == true) return@LaunchedEffect
        val targetUa = if (activeTab.isDesktopMode) {
            DESKTOP_CHROME_UA
        } else {
            MediaExtractorEngine.USER_AGENT
        }
        if (wv.settings.userAgentString != targetUa) {
            wv.settings.userAgentString = targetUa
            wv.reload()
        }
    }

    // Auto-clear offline error and offer seamless refresh when network reconnects
    var wasOffline by remember { mutableStateOf(!isOnline) }
    LaunchedEffect(isOnline) {
        if (isOnline && wasOffline && activeTab.errorIsOffline) {
            reloadOrRecreateActiveTab()
        }
        wasOffline = !isOnline
    }

    // System back handling: exit fullscreen first, then WebView history, then Home
    BackHandler {
        when {
            fullscreenView != null -> {
                fullscreenCallback?.onCustomViewHidden()
                fullscreenView = null
                fullscreenCallback = null
            }
            webViewCache[activeTab.id]?.canGoBack() == true -> {
                webViewCache[activeTab.id]?.goBack()
            }
            else -> onGoHomeScreen()
        }
    }

    // Fullscreen HTML5 video container overlay
    if (fullscreenView != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            AndroidView(
                factory = {
                    FrameLayout(it).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    }
                },
                update = { container ->
                    container.removeAllViews()
                    (fullscreenView?.parent as? ViewGroup)?.removeView(fullscreenView)
                    fullscreenView?.let { container.addView(it) }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Top Address & Action Bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // Address pill
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val isHttps = activeTab.url.startsWith("https://", ignoreCase = true)
                            Icon(
                                imageVector = if (isHttps) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                contentDescription = if (isHttps) "Secure connection" else "Unencrypted connection",
                                tint = if (isHttps) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
                            )
                            BasicTextField(
                                value = addressInput,
                                onValueChange = { addressInput = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(
                                    onGo = {
                                        focusManager.clearFocus()
                                        onNavigateInput(addressInput)
                                    }
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("browser_address_input"),
                            )
                        }
                    }

                    // Dedicated Manual Detect Button (48.dp touch target)
                    IconButton(
                        onClick = onManualScanTrigger,
                        modifier = Modifier.testTag("browser_manual_detect_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Radar,
                            contentDescription = "Scan page for videos",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }

                    // Overflow menu
                    Box {
                        IconButton(
                            onClick = { showMenu = true },
                            modifier = Modifier.testTag("browser_menu_button"),
                        ) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "More browser options")
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (isCurrentBookmarked) "Remove Bookmark" else "Add Bookmark") },
                                leadingIcon = {
                                    Icon(
                                        if (isCurrentBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    onToggleBookmark()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(if (activeTab.isDesktopMode) "Mobile Site" else "Desktop Site") },
                                leadingIcon = { Icon(Icons.Rounded.Computer, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onToggleDesktopMode(activeTab.id)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(if (autoDetectEnabled) "Auto-Detect: ON" else "Auto-Detect: OFF") },
                                leadingIcon = { Icon(Icons.Rounded.Radar, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onToggleAutoDetect()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Share URL") },
                                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, activeTab.url)
                                    }
                                    runCatching { context.startActivity(Intent.createChooser(shareIntent, "Share Link")) }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Open in External Browser") },
                                leadingIcon = { Icon(Icons.Rounded.OpenInBrowser, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    if (UrlAndFormatUtils.isSafeWebUrl(activeTab.url)) {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(activeTab.url)))
                                        }
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Clear Browser Cache") },
                                leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onClearCache()
                                },
                            )
                        }
                    }
                }

                // Loading progress bar
                if (activeTab.isLoading && activeTab.progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { activeTab.progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                }

                // Subtle non-blocking offline indicator strip
                AnimatedVisibility(visible = !isOnline) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Rounded.WifiOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Offline — reconnect to load new pages",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }
        }

        // Main WebView viewport + non-blocking floating Download Pill
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    }
                },
                update = { container ->
                    val tabId = activeTab.id
                    if (crashedTabIds[tabId] == true) {
                        // Renderer crashed — keep viewport empty until user taps Retry or navigates
                        container.removeAllViews()
                        return@AndroidView
                    }
                    val webView = webViewCache.getOrPut(tabId) {
                        val disposedFlag = AtomicBoolean(false)
                        webViewDisposedFlags[tabId] = disposedFlag
                        webViewLastUsed[tabId] = System.currentTimeMillis()
                        createConfiguredWebView(
                            context = container.context,
                            tabId = tabId,
                            initialUrl = activeTab.url,
                            desktopMode = activeTab.isDesktopMode,
                            isDisposed = { disposedFlag.get() },
                            onPageStarted = { url -> onPageStarted(tabId, url) },
                            onProgress = { pct -> onProgressChanged(tabId, pct) },
                            onPageFinished = { url, title, canBack, canFwd ->
                                onPageFinished(tabId, url, title, canBack, canFwd)
                            },
                            onPageError = { title, message, offline, httpCode ->
                                onPageError(tabId, title, message, offline, httpCode)
                            },
                            onMediaRequest = { url -> onAutoNetworkMedia(tabId, url) },
                            onDomMedia = { json -> onDomMediaPayload(tabId, json) },
                            onShowFullscreen = { view, cb ->
                                fullscreenView = view
                                fullscreenCallback = cb
                            },
                            onHideFullscreen = {
                                fullscreenView = null
                                fullscreenCallback = null
                            },
                            onRendererGone = { deadView, didCrash ->
                                if (webViewCache[tabId] === deadView) {
                                    disposedFlag.set(true)
                                    webViewDisposedFlags.remove(tabId)
                                    webViewLastUsed.remove(tabId)
                                    webViewCache.remove(tabId)
                                } else {
                                    disposedFlag.set(true)
                                }
                                crashedTabIds[tabId] = true
                                runCatching { fullscreenCallback?.onCustomViewHidden() }
                                fullscreenView = null
                                fullscreenCallback = null
                                destroyWebViewSafely(deadView)
                                val msg = if (didCrash) {
                                    "The browser renderer stopped unexpectedly. Tap Retry to reload this page in a fresh tab."
                                } else {
                                    "The system closed this tab's renderer to free memory. Tap Retry to reload it safely."
                                }
                                onPageError(tabId, "Tab Reload Needed", msg, false, 0)
                            },
                        )
                    }
                    if (container.childCount != 1 || container.getChildAt(0) !== webView) {
                        container.removeAllViews()
                        (webView.parent as? ViewGroup)?.removeView(webView)
                        container.addView(
                            webView,
                            FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            ),
                        )
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Honest classified error overlay (never mislabels HTTP/DNS/SSL as "No Internet")
            if (activeTab.errorDescription != null) {
                val errorIcon = when {
                    activeTab.errorIsOffline -> Icons.Rounded.WifiOff
                    activeTab.errorTitle?.contains("Secure", ignoreCase = true) == true ||
                        activeTab.errorTitle?.contains("SSL", ignoreCase = true) == true -> Icons.Rounded.Lock
                    else -> Icons.Rounded.ErrorOutline
                }
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = errorIcon,
                            contentDescription = null,
                            tint = if (activeTab.errorIsOffline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(56.dp),
                        )
                        Spacer(Modifier.height(16.dp))
                        if (activeTab.errorHttpCode >= 400) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    text = "HTTP ${activeTab.errorHttpCode}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        Text(
                            text = activeTab.errorTitle ?: if (activeTab.errorIsOffline) "No Internet Connection" else "Could Not Load Page",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = activeTab.errorDescription,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { reloadOrRecreateActiveTab() },
                                modifier = Modifier.testTag("browser_error_retry_button"),
                            ) {
                                Text("Retry")
                            }
                            Button(onClick = { onNavigateInput(homeUrl) }) {
                                Text("Home")
                            }
                        }
                        if (UrlAndFormatUtils.isSafeWebUrl(activeTab.url)) {
                            Spacer(Modifier.height(8.dp))
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(activeTab.url)))
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open in External Browser")
                            }
                        }
                    }
                }
            }

            // Floating Download Pill placed in upper-right safe margin so it never blocks video player controls
            val count = activeTab.detectedMedia.size
            androidx.compose.animation.AnimatedVisibility(
                visible = count > 0,
                enter = fadeIn() + scaleIn(initialScale = 0.8f),
                exit = fadeOut() + scaleOut(targetScale = 0.8f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 14.dp, end = 14.dp),
            ) {
                Surface(
                    onClick = onOpenDetectedSheet,
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
                    shadowElevation = FloatingActionButtonDefaults.elevation().let { 8.dp },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("browser_floating_download_pill"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = "View detected media", modifier = Modifier.size(20.dp))
                        Text(
                            text = if (count == 1) "1 Video" else "$count Media",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }

        // Bottom Browser Controls Strip
        Surface(
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { webViewCache[activeTab.id]?.goBack() },
                    enabled = activeTab.canGoBack,
                    modifier = Modifier.testTag("browser_back_button"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                IconButton(
                    onClick = { webViewCache[activeTab.id]?.goForward() },
                    enabled = activeTab.canGoForward,
                    modifier = Modifier.testTag("browser_forward_button"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Forward")
                }
                IconButton(
                    onClick = { reloadOrRecreateActiveTab() },
                    modifier = Modifier.testTag("browser_refresh_button"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                }
                IconButton(
                    onClick = { onNavigateInput(homeUrl) },
                    modifier = Modifier.testTag("browser_home_button"),
                ) {
                    Icon(Icons.Rounded.Home, contentDescription = "Browser home")
                }
                // Tab counter button with 48.dp touch target
                IconButton(
                    onClick = { showTabSwitcher = true },
                    modifier = Modifier.testTag("browser_tabs_button"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${tabs.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }
    }

    // Tab Switcher Bottom Sheet
    if (showTabSwitcher) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showTabSwitcher = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Open Tabs (${tabs.size})",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Button(
                        onClick = {
                            onCreateTab()
                            showTabSwitcher = false
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("tabs_new_tab_button"),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New Tab")
                    }
                }
                Spacer(Modifier.height(12.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(tabs, key = { it.id }) { tab ->
                        val isActive = tab.id == activeTabId
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            else MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(
                                if (isActive) 1.5.dp else 1.dp,
                                if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable {
                                    onSwitchTab(tab.id)
                                    showTabSwitcher = false
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = tab.title.ifBlank { "New Tab" },
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = tab.url,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (tab.detectedMedia.isNotEmpty()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = RoundedCornerShape(999.dp),
                                    ) {
                                        Text(
                                            text = "${tab.detectedMedia.size}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                IconButton(onClick = { onCloseTab(tab.id) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close tab")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val DESKTOP_CHROME_UA =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private const val BROWSER_LOG_TAG = "KazisBrowser"

/**
 * Safely detaches and destroys a WebView instance following Android's lifecycle contract
 * so Chromium never crashes on a still-attached or already-destroyed view.
 */
private fun destroyWebViewSafely(webView: WebView) {
    runCatching {
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.onPause()
        webView.removeJavascriptInterface("KazisMediaBridge")
        webView.webChromeClient = null
        webView.webViewClient = WebViewClient()
        webView.clearHistory()
        webView.removeAllViews()
        webView.destroy()
    }.onFailure { err ->
        Log.w(BROWSER_LOG_TAG, "Non-fatal error while disposing WebView: ${err.message}")
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createConfiguredWebView(
    context: android.content.Context,
    tabId: String,
    initialUrl: String,
    desktopMode: Boolean,
    isDisposed: () -> Boolean,
    onPageStarted: (String) -> Unit,
    onProgress: (Int) -> Unit,
    onPageFinished: (String, String?, Boolean, Boolean) -> Unit,
    onPageError: (title: String, message: String, isOffline: Boolean, httpCode: Int) -> Unit,
    onMediaRequest: (String) -> Unit,
    onDomMedia: (String) -> Unit,
    onShowFullscreen: (View, WebChromeClient.CustomViewCallback) -> Unit,
    onHideFullscreen: () -> Unit,
    onRendererGone: (WebView, Boolean) -> Unit,
): WebView {
    return WebView(context).apply {
        // Keep the active tab's renderer important while visible, but allow OS reclamation in background
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
            }
        }

        // Enable cookies & third-party cookies so modern sites, sessions & media CDNs function properly
        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(this, true)
        }

        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = true
            loadsImagesAutomatically = true
            blockNetworkImage = false
            javaScriptCanOpenWindowsAutomatically = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
            userAgentString = if (desktopMode) {
                DESKTOP_CHROME_UA
            } else {
                MediaExtractorEngine.USER_AGENT
            }
        }

        addJavascriptInterface(
            ValidatedMediaBridge(tabId) { _, payload ->
                if (!isDisposed()) {
                    post { if (!isDisposed()) onDomMedia(payload) }
                }
            },
            "KazisMediaBridge",
        )

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                if (isDisposed()) return true
                val url = request?.url?.toString() ?: return false
                // Block unsafe schemes like file://, javascript:, or intent hijacking
                return !UrlAndFormatUtils.isSafeWebUrl(url)
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                if (isDisposed()) return null
                val url = request?.url?.toString()
                if (!url.isNullOrBlank() && UrlAndFormatUtils.isCandidateMediaUrl(url)) {
                    post { if (!isDisposed()) onMediaRequest(url) }
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (isDisposed()) return
                if (!url.isNullOrBlank()) onPageStarted(url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (isDisposed() || view == null) return
                runCatching { CookieManager.getInstance().flush() }
                val safeUrl = url.orEmpty()
                onPageFinished(safeUrl, view.title, view.canGoBack(), view.canGoForward())
                // Install hardened passive DOM observer for dynamically loaded <video>/<audio>
                if (UrlAndFormatUtils.isSafeWebUrl(safeUrl)) {
                    runCatching {
                        view.evaluateJavascript(WebMediaDetectorScripts.AUTO_OBSERVER_JS, null)
                    }
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                super.onReceivedError(view, request, error)
                if (isDisposed()) return
                if (request?.isForMainFrame == true) {
                    val code = error?.errorCode ?: WebViewClient.ERROR_UNKNOWN
                    val rawDesc = error?.description?.toString().orEmpty()
                    // Ignore transient navigation cancellations during redirects (ERR_ABORTED)
                    if (rawDesc.contains("ERR_ABORTED", ignoreCase = true) ||
                        (code == WebViewClient.ERROR_REDIRECT_LOOP && rawDesc.isBlank())
                    ) {
                        return
                    }
                    // On transient network switch, retry once automatically after short delay
                    if (rawDesc.contains("ERR_NETWORK_CHANGED", ignoreCase = true) && view != null) {
                        val key = request.url.toString()
                        if (view.tag != key) {
                            view.tag = key
                            view.postDelayed({ if (!isDisposed()) view.reload() }, 600L)
                            return
                        }
                    }
                    val online = NetworkConnectivityHelper.isInternetAvailable(context)
                    val (title, message) = NetworkConnectivityHelper.describeWebViewError(code, rawDesc, online)
                    onPageError(title, message, !online || rawDesc.contains("ERR_INTERNET_DISCONNECTED", true), 0)
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?,
            ) {
                super.onReceivedHttpError(view, request, errorResponse)
                if (isDisposed()) return
                val status = errorResponse?.statusCode ?: 0
                if (request?.isForMainFrame == true && status >= 400) {
                    val reason = errorResponse?.reasonPhrase?.takeIf { it.isNotBlank() } ?: "Server error"
                    val message = when (status) {
                        401 -> "This website requires sign-in (HTTP 401)."
                        403 -> "Access denied by website (HTTP 403). It may block automated requests or require login."
                        404 -> "The requested page could not be found (HTTP 404)."
                        429 -> "Too many requests sent to this site (HTTP 429). Wait a moment and retry."
                        in 500..599 -> "The website is experiencing server trouble (HTTP $status — $reason)."
                        else -> "The website returned HTTP $status ($reason)."
                    }
                    onPageError("HTTP Error $status", message, false, status)
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?,
            ) {
                // Security requirement: NEVER bypass or ignore SSL certificate verification errors.
                handler?.cancel()
                if (isDisposed()) return
                onPageError(
                    "Secure Connection Blocked",
                    "SSL certificate verification failed. KazisTube strictly blocks untrusted certificates.",
                    false,
                    0,
                )
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?,
            ): Boolean {
                val didCrash = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    detail?.didCrash() == true
                } else {
                    false
                }
                val priority = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    detail?.rendererPriorityAtExit() ?: -1
                } else {
                    -1
                }
                Log.w(
                    BROWSER_LOG_TAG,
                    "WebView renderer gone for tab=$tabId didCrash=$didCrash priority=$priority",
                )
                if (view != null) {
                    onRendererGone(view, didCrash)
                } else if (!isDisposed()) {
                    onPageError(
                        "Tab Reload Needed",
                        "The browser renderer stopped unexpectedly. Tap Retry to reload this page safely.",
                        false,
                        0,
                    )
                }
                return true
            }
        }

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                if (!isDisposed()) onProgress(newProgress)
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (!isDisposed() && view != null && callback != null) {
                    onShowFullscreen(view, callback)
                }
            }

            override fun onHideCustomView() {
                if (!isDisposed()) onHideFullscreen()
            }
        }

        if (UrlAndFormatUtils.isSafeWebUrl(initialUrl)) {
            loadUrl(initialUrl)
        }
    }
}
