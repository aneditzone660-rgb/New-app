package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.db.AppSettingsEntity
import com.example.data.db.BookmarkEntity
import com.example.data.db.DownloadLocation
import com.example.data.db.HistoryEntity
import com.example.data.db.SearchEngine
import com.example.ui.BackendTestState
import com.example.ui.LibrarySubScreen
import com.example.ui.components.ConfirmDeleteDialog
import com.example.ui.components.KazisBadgePill
import com.example.ui.components.KazisEmptyState
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.RoseError
import com.example.ui.theme.ThemeMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LibraryHubScreen(
    bookmarksCount: Int,
    historyCount: Int,
    onNavigate: (LibrarySubScreen) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(modifier = Modifier.padding(bottom = 6.dp)) {
                    Text("Library", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "Bookmarks, browsing history, engine settings & info",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                HubRowCard(
                    title = "Bookmarks",
                    subtitle = "$bookmarksCount saved site(s)",
                    icon = Icons.Rounded.Bookmark,
                    onClick = { onNavigate(LibrarySubScreen.BOOKMARKS) },
                    testTag = "library_bookmarks_card",
                )
            }
            item {
                HubRowCard(
                    title = "Browsing History",
                    subtitle = "$historyCount recent visit(s)",
                    icon = Icons.Rounded.History,
                    onClick = { onNavigate(LibrarySubScreen.HISTORY) },
                    testTag = "library_history_card",
                )
            }
            item {
                HubRowCard(
                    title = "Settings",
                    subtitle = "Detection, storage, search engine & optional yt-dlp backend",
                    icon = Icons.Rounded.Settings,
                    onClick = { onNavigate(LibrarySubScreen.SETTINGS) },
                    testTag = "library_settings_card",
                )
            }
            item {
                HubRowCard(
                    title = "About KazisTube",
                    subtitle = "KazisTube by KazisMods • v${BuildConfig.VERSION_NAME}",
                    icon = Icons.Rounded.Info,
                    onClick = { onNavigate(LibrarySubScreen.ABOUT) },
                    testTag = "library_about_card",
                )
            }
        }
    }
}

@Composable
private fun HubRowCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SubScreenTopBar(
    title: String,
    onBack: () -> Unit,
    actionIcon: ImageVector? = null,
    actionDescription: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.weight(1f),
        )
        if (actionIcon != null && onAction != null) {
            IconButton(onClick = onAction) {
                Icon(actionIcon, contentDescription = actionDescription, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun BookmarksScreen(
    bookmarks: List<BookmarkEntity>,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDelete: (BookmarkEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(modifier = Modifier.fillMaxSize().widthIn(max = 680.dp)) {
            SubScreenTopBar(title = "Bookmarks", onBack = onBack)
            if (bookmarks.isEmpty()) {
                KazisEmptyState(
                    icon = Icons.Rounded.Bookmark,
                    title = "No bookmarks saved",
                    body = "Open the browser overflow menu on any site to save it here.",
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(bookmarks, key = { it.id }) { item ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable { onOpenUrl(item.url) },
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(item.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = { onDelete(item) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove bookmark")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BrowsingHistoryScreen(
    history: List<HistoryEntity>,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    var showConfirm by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.US) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(modifier = Modifier.fillMaxSize().widthIn(max = 680.dp)) {
            SubScreenTopBar(
                title = "Browsing History",
                onBack = onBack,
                actionIcon = if (history.isNotEmpty()) Icons.Rounded.DeleteSweep else null,
                actionDescription = "Clear browsing history",
                onAction = { showConfirm = true },
            )
            if (history.isEmpty()) {
                KazisEmptyState(
                    icon = Icons.Rounded.History,
                    title = "History is empty",
                    body = "Pages you visit inside KazisTube are recorded locally on this device.",
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(history, key = { it.id }) { item ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable { onOpenUrl(item.url) },
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Language, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${fmt.format(Date(item.visitedAt))} • ${item.url}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { onDeleteItem(item.id) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete entry")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showConfirm) {
        ConfirmDeleteDialog(
            title = "Clear Browsing History?",
            message = "All locally stored browsing history entries will be deleted.",
            confirmLabel = "Clear",
            onConfirm = {
                showConfirm = false
                onClearAll()
            },
            onDismiss = { showConfirm = false },
        )
    }
}

@Composable
fun SettingsScreen(
    settings: AppSettingsEntity,
    backendTestState: BackendTestState,
    onBack: () -> Unit,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onSetTheme: (ThemeMode) -> Unit,
    onSetSearchEngine: (SearchEngine) -> Unit,
    onTestBackend: (String) -> Unit,
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    var backendUrlInput by remember(settings.extractorBackendUrl) {
        mutableStateOf(settings.extractorBackendUrl)
    }
    val currentTheme = runCatching { ThemeMode.valueOf(settings.themeMode) }.getOrDefault(ThemeMode.DARK)

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(modifier = Modifier.fillMaxSize().widthIn(max = 680.dp)) {
            SubScreenTopBar(title = "Settings", onBack = onBack)

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Appearance
                item {
                    SettingsSectionCard(title = "Appearance") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = currentTheme == mode,
                                    onClick = { onSetTheme(mode) },
                                    label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                )
                            }
                        }
                    }
                }

                // Browser & Detection
                item {
                    SettingsSectionCard(title = "Browser & Media Detection") {
                        ToggleRow(
                            title = "Automatic Video Detection",
                            subtitle = "Monitor HTML5 video tags and media requests while browsing",
                            checked = settings.autoDetectMedia,
                            onCheckedChange = { enabled -> onUpdateSettings { it.copy(autoDetectMedia = enabled) } },
                        )
                        ToggleRow(
                            title = "Desktop Mode by Default",
                            subtitle = "Request desktop layouts for newly opened tabs",
                            checked = settings.desktopModeDefault,
                            onCheckedChange = { enabled -> onUpdateSettings { it.copy(desktopModeDefault = enabled) } },
                        )
                        Text("Default Search Engine", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SearchEngine.entries.forEach { engine ->
                                FilterChip(
                                    selected = settings.searchEngineEnum == engine,
                                    onClick = { onSetSearchEngine(engine) },
                                    label = { Text(engine.label) },
                                )
                            }
                        }
                    }
                }

                // Download Engine
                item {
                    SettingsSectionCard(title = "Download Manager") {
                        ToggleRow(
                            title = "Wi-Fi Only Downloads",
                            subtitle = "Prevent new downloads over mobile data",
                            checked = settings.wifiOnly,
                            onCheckedChange = { enabled -> onUpdateSettings { it.copy(wifiOnly = enabled) } },
                        )
                        Text(
                            "Max Concurrent Downloads: ${settings.maxConcurrentDownloads}",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Slider(
                            value = settings.maxConcurrentDownloads.toFloat(),
                            onValueChange = { v ->
                                onUpdateSettings { it.copy(maxConcurrentDownloads = v.toInt().coerceIn(1, 3)) }
                            },
                            valueRange = 1f..3f,
                            steps = 1,
                        )
                        Text("Default Storage Location", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DownloadLocation.entries.forEach { loc ->
                                FilterChip(
                                    selected = settings.defaultLocationEnum == loc,
                                    onClick = { onUpdateSettings { it.copy(defaultDownloadLocation = loc.name) } },
                                    label = { Text(if (loc == DownloadLocation.PUBLIC_DOWNLOADS) "Downloads" else "Private") },
                                )
                            }
                        }
                    }
                }

                // Optional Self-Hosted yt-dlp Backend
                item {
                    SettingsSectionCard(title = "Optional Self-Hosted Extractor (yt-dlp)") {
                        Text(
                            "Direct MP4, WebM, audio, and VOD HLS streams work fully on-device. For protected/dynamic sites (like YouTube, TikTok, Instagram), you can connect your own self-hosted yt-dlp server (see /backend in source repo). Zero paid API keys required.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = backendUrlInput,
                            onValueChange = { backendUrlInput = it },
                            label = { Text("Self-hosted backend URL") },
                            placeholder = { Text("https://ytdlp.yourdomain.com") },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Rounded.CloudSync, contentDescription = null) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_backend_url_input"),
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Button(
                                onClick = {
                                    onUpdateSettings { it.copy(extractorBackendUrl = backendUrlInput.trim()) }
                                    if (backendUrlInput.isNotBlank()) onTestBackend(backendUrlInput.trim())
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("settings_save_backend_button"),
                            ) {
                                Text("Save & Test")
                            }
                            if (backendUrlInput.isNotBlank()) {
                                TextButton(onClick = {
                                    backendUrlInput = ""
                                    onUpdateSettings { it.copy(extractorBackendUrl = "") }
                                }) {
                                    Text("Clear")
                                }
                            }
                        }
                        when (backendTestState) {
                            BackendTestState.Idle -> Unit
                            BackendTestState.Testing -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text("Testing connection…", style = MaterialTheme.typography.bodySmall)
                            }
                            is BackendTestState.Success -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EmeraldSuccess, modifier = Modifier.size(16.dp))
                                Text(backendTestState.message, style = MaterialTheme.typography.bodySmall, color = EmeraldSuccess)
                            }
                            is BackendTestState.Error -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = RoseError, modifier = Modifier.size(16.dp))
                                Text(backendTestState.message, style = MaterialTheme.typography.bodySmall, color = RoseError)
                            }
                        }
                    }
                }

                // Storage maintenance
                item {
                    SettingsSectionCard(title = "Maintenance") {
                        TextButton(onClick = onClearCache) {
                            Text("Clear WebView Cache & Temporary Data")
                        }
                    }
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun AboutScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(modifier = Modifier.fillMaxSize().widthIn(max = 680.dp)) {
            SubScreenTopBar(title = "About KazisTube", onBack = onBack)
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.kazistube_icon_fg),
                                contentDescription = "KazisTube emblem",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(RoundedCornerShape(18.dp)),
                            )
                            Text("KazisTube", style = MaterialTheme.typography.headlineMedium)
                            KazisBadgePill(text = "by KazisMods • v${BuildConfig.VERSION_NAME}")
                            Text(
                                text = "A privacy-first Android browser featuring automatic & manual media detection, HLS playlist parsing, real-time resumable downloads, and an optional self-hosted yt-dlp extractor bridge.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item {
                    SettingsSectionCard(title = "Security & Compliance") {
                        BulletLine(Icons.Rounded.Security, "Strict HTTPS verification — SSL certificates are never bypassed.")
                        BulletLine(Icons.Rounded.Security, "DRM & encrypted streams are detected and never circumvented.")
                        BulletLine(Icons.Rounded.Security, "Zero hidden tracking, zero hardcoded API keys, zero broad media storage permissions on Android 10+.")
                        BulletLine(Icons.Rounded.Security, "Room database with non-destructive migration scaffold keeps downloads, bookmarks & history local.")
                    }
                }
                item {
                    SettingsSectionCard(title = "Architecture") {
                        Text(
                            "Kotlin • Jetpack Compose • Material 3 • Room Database • OkHttp • Scoped MediaStore Downloads • Hardened WebView JS Observer",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BulletLine(icon: ImageVector, text: String) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp).padding(top = 2.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
