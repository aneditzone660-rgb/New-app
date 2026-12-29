package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.R
import com.example.data.db.AppSettingsEntity
import com.example.data.db.BookmarkEntity
import com.example.data.db.DownloadLocation
import com.example.data.db.HistoryEntity
import com.example.data.db.SearchEngine
import com.example.gallery.GallerySortMode
import com.example.gallery.MediaStoreGalleryLoader
import com.example.ui.BackendTestState
import com.example.ui.DecryptedDiscoveryKeys
import com.example.ui.RemoteUpdateCheckState
import com.example.ui.StorageStats
import com.example.ui.components.ConfirmDeleteDialog
import com.example.ui.components.KazisBadgePill
import com.example.ui.components.KazisEmptyState
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.LocalKazisStrings
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberPaused
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.RoseError
import com.example.ui.theme.ThemeMode
import com.example.util.UrlAndFormatUtils
import com.example.vault.VaultCryptoManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    storageStats: StorageStats,
    backendTestState: BackendTestState,
    vaultCrypto: VaultCryptoManager,
    isVaultUnlocked: Boolean,
    bookmarksCount: Int,
    historyCount: Int,
    decryptedKeys: DecryptedDiscoveryKeys,
    onUpdateSettings: ((AppSettingsEntity) -> AppSettingsEntity) -> Unit,
    onSetTheme: (ThemeMode) -> Unit,
    onSetLanguage: (AppLanguage) -> Unit = {},
    onSetSearchEngine: (SearchEngine) -> Unit,
    onSaveDiscoveryKeys: (pexels: String, pixabay: String, youtube: String) -> Unit,
    onTestBackend: (String) -> Unit,
    remoteUpdateState: RemoteUpdateCheckState = RemoteUpdateCheckState.Idle,
    onCheckUpdates: (String) -> Unit = {},
    onLockVaultNow: () -> Unit,
    onClearCache: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenFileManager: () -> Unit,
    onOpenPrivateStore: () -> Unit,
    onOpenRestrictedMode: () -> Unit = {},
    onOpenAbout: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalKazisStrings.current
    val context = LocalContext.current
    var backendUrlInput by remember(settings.extractorBackendUrl) {
        mutableStateOf(settings.extractorBackendUrl)
    }
    var adminUrlInput by remember(settings.adminServerUrl) {
        mutableStateOf(settings.adminServerUrl)
    }
    var pexelsKey by remember(decryptedKeys.pexels) { mutableStateOf(decryptedKeys.pexels) }
    var pixabayKey by remember(decryptedKeys.pixabay) { mutableStateOf(decryptedKeys.pixabay) }
    var youtubeKey by remember(decryptedKeys.youtube) { mutableStateOf(decryptedKeys.youtube) }
    var showChangePinDialog by remember { mutableStateOf(false) }

    val currentTheme = runCatching { ThemeMode.valueOf(settings.themeMode) }.getOrDefault(ThemeMode.DARK)
    val currentLanguage = AppLanguage.fromCode(settings.appLanguage)
    val currentGallerySort = runCatching { GallerySortMode.valueOf(settings.gallerySortMode) }.getOrDefault(GallerySortMode.NEWEST)

    val notifGranted = remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
    }
    val mediaGranted = remember(context) { MediaStoreGalleryLoader.hasGalleryPermission(context) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(modifier = Modifier.padding(bottom = 4.dp)) {
                    Text(strings.settingsTitle, style = MaterialTheme.typography.headlineMedium)
                    Text(
                        strings.settingsSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Quick Library Links
            item {
                SettingsSectionCard(title = strings.sectionLibrary) {
                    NavRowItem("Bookmarks", "$bookmarksCount saved site(s)", Icons.Rounded.Bookmark, onOpenBookmarks)
                    NavRowItem("Browsing History", "$historyCount recent visit(s)", Icons.Rounded.History, onOpenHistory)
                    NavRowItem("File Manager (SAF)", "Manage user-granted folders", Icons.Rounded.Storage, onOpenFileManager)
                    NavRowItem("Private Store", if (isVaultUnlocked) "Unlocked — tap to open" else "Locked & encrypted", Icons.Rounded.Lock, onOpenPrivateStore)
                }
            }

            // 1. Appearance & Language
            item {
                SettingsSectionCard(title = strings.sectionAppearance) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = currentTheme == mode,
                                onClick = { onSetTheme(mode) },
                                label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                            )
                        }
                    }
                    Text(strings.languageLabel, style = MaterialTheme.typography.titleSmall)
                    Text(
                        strings.languageSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = currentLanguage == lang,
                                onClick = { onSetLanguage(lang) },
                                label = { Text(lang.displayLabel) },
                                modifier = Modifier.testTag("settings_lang_${lang.code.lowercase()}"),
                            )
                        }
                    }
                }
            }

            // 2. Browser Settings
            item {
                SettingsSectionCard(title = "Browser & Media Detection") {
                    ToggleRow(
                        title = "Automatic Video Detection",
                        subtitle = "Monitor HTML5 video elements and media streams while browsing",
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
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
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

            // 3. Download Settings + 4. Default Download Location
            item {
                SettingsSectionCard(title = "Downloads & Default Location") {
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
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DownloadLocation.entries.forEach { loc ->
                            FilterChip(
                                selected = settings.defaultLocationEnum == loc,
                                onClick = { onUpdateSettings { it.copy(defaultDownloadLocation = loc.name) } },
                                label = {
                                    Text(
                                        when (loc) {
                                            DownloadLocation.PUBLIC_DOWNLOADS -> "Downloads"
                                            DownloadLocation.APP_PRIVATE -> "Private"
                                            DownloadLocation.SAF_TREE -> "Custom Folder"
                                        }
                                    )
                                },
                            )
                        }
                    }
                    if (settings.defaultTreeUri.isNotBlank()) {
                        Text(
                            text = "Custom SAF folder configured. Manage or change it from File Manager.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 5. Notifications
            item {
                SettingsSectionCard(title = "Notifications") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Download Notifications", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (notifGranted) "Allowed — progress & completion alerts enabled"
                                else "Disabled — enable in Android Settings",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        KazisBadgePill(
                            text = if (notifGranted) "Active" else "Off",
                            containerColor = if (notifGranted) EmeraldContainer else AmberContainer,
                            contentColor = if (notifGranted) EmeraldSuccess else AmberPaused,
                        )
                    }
                    OutlinedButton(
                        onClick = { openNotificationSettings(context) },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("System Notification Settings")
                    }
                }
            }

            // 6. Gallery Settings
            item {
                SettingsSectionCard(title = "Gallery") {
                    Text("Default Sort Order", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GallerySortMode.entries.forEach { mode ->
                            FilterChip(
                                selected = currentGallerySort == mode,
                                onClick = { onUpdateSettings { it.copy(gallerySortMode = mode.name) } },
                                label = { Text(mode.label) },
                            )
                        }
                    }
                    Text(
                        "Private Store vault files are always excluded from the Gallery.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 7. Private Store Security
            item {
                SettingsSectionCard(title = "Private Store Security") {
                    Text(
                        text = if (vaultCrypto.isPinConfigured()) {
                            "PIN protection active (salted PBKDF2 hash). Files encrypted with Android Keystore AES-256-GCM."
                        } else {
                            "No vault PIN configured yet. Set a PIN below or when opening Private Store."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ToggleRow(
                        title = "Biometric Unlock",
                        subtitle = "Allow fingerprint/face unlock alongside your vault PIN",
                        checked = settings.biometricEnabled,
                        onCheckedChange = { enabled -> onUpdateSettings { it.copy(biometricEnabled = enabled) } },
                    )
                    Text("Auto-Lock Timeout", style = MaterialTheme.typography.titleSmall)
                    val timeouts = listOf(0 to "Immediate", 30 to "30s", 60 to "1 min", 300 to "5 min")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        timeouts.forEach { (sec, label) ->
                            FilterChip(
                                selected = settings.autoLockTimeoutSec == sec,
                                onClick = { onUpdateSettings { it.copy(autoLockTimeoutSec = sec) } },
                                label = { Text(label) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { showChangePinDialog = true },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(if (vaultCrypto.isPinConfigured()) "Change PIN" else "Set PIN")
                        }
                        if (isVaultUnlocked) {
                            OutlinedButton(
                                onClick = {
                                    onLockVaultNow()
                                    onShowMessage("Private Store locked")
                                },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("Lock Now")
                            }
                        }
                    }
                }
            }

            // 7b. Optional Restricted Mode (18+) — hidden from Home/nav, fail-closed, disabled by default
            item {
                SettingsSectionCard(title = "Restricted Access (18+)") {
                    Text(
                        text = "Disabled by default and hidden from the Home Page, Gallery, Downloads, and normal browser. Activation requires separate strong authentication, parental-control checks, and a verified external HTTPS age-assurance provider (self-declared birthdays and PINs alone are never accepted).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onOpenRestrictedMode,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("settings_open_restricted_mode"),
                    ) {
                        Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Manage Restricted Access")
                    }
                }
            }

            // 8. App Permissions
            item {
                SettingsSectionCard(title = "App Permissions") {
                    PermissionRow("Photos & Videos", mediaGranted)
                    PermissionRow("Notifications", notifGranted)
                    OutlinedButton(
                        onClick = { openAppDetailsSettings(context) },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Manage in Android Settings")
                    }
                }
            }

            // 9. Storage Information
            item {
                SettingsSectionCard(title = "Storage Information") {
                    StorageStatRow("Available Device Space", UrlAndFormatUtils.formatBytes(storageStats.freeDeviceBytes))
                    StorageStatRow("App Downloads Folder", UrlAndFormatUtils.formatBytes(storageStats.downloadsBytes))
                    StorageStatRow("Private Store (Encrypted)", UrlAndFormatUtils.formatBytes(storageStats.vaultEncryptedBytes))
                    StorageStatRow("Browser & Temp Cache", UrlAndFormatUtils.formatBytes(storageStats.cacheBytes))
                    TextButton(onClick = onClearCache) {
                        Text("Clear WebView Cache & Temporary Files")
                    }
                }
            }

            // Optional Free Discovery API Keys (Keystore Encrypted)
            item {
                SettingsSectionCard(title = "Optional Free Video Discovery Keys") {
                    Text(
                        "Internet Archive and Wikimedia Commons work out-of-the-box with NO API key. Optional keys below are encrypted locally with Android Keystore before saving.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = pexelsKey,
                        onValueChange = { pexelsKey = it },
                        label = { Text("Pexels API Key (optional)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = pixabayKey,
                        onValueChange = { pixabayKey = it },
                        label = { Text("Pixabay API Key (optional)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = youtubeKey,
                        onValueChange = { youtubeKey = it },
                        label = { Text("YouTube Data API v3 Key (optional)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { onSaveDiscoveryKeys(pexelsKey, pixabayKey, youtubeKey) },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Save Encrypted Keys")
                    }
                }
            }

            // Optional Self-Hosted yt-dlp Backend
            item {
                SettingsSectionCard(title = "Optional Self-Hosted Extractor (yt-dlp)") {
                    Text(
                        "Direct MP4, WebM, audio, and VOD HLS streams work on-device. For protected/dynamic sites, optionally connect your own self-hosted yt-dlp server (see /backend).",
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
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_backend_url_input"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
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

            // 9b. Optional Remote Update & Config Server
            item {
                SettingsSectionCard(title = strings.sectionUpdates) {
                    Text(
                        "Optionally connect your KazisTube Admin HTTPS server to check for new releases, maintenance notices, and recommended config. No credentials are stored in this app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = adminUrlInput,
                        onValueChange = { adminUrlInput = it },
                        label = { Text(strings.adminServerUrlLabel) },
                        placeholder = { Text("https://admin.yourdomain.com") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.CloudSync, contentDescription = null) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_admin_url_input"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = {
                                onUpdateSettings { it.copy(adminServerUrl = adminUrlInput.trim()) }
                                onCheckUpdates(adminUrlInput.trim())
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("settings_check_updates_button"),
                        ) {
                            Text(strings.checkUpdatesNow)
                        }
                        if (adminUrlInput.isNotBlank()) {
                            TextButton(onClick = {
                                adminUrlInput = ""
                                onUpdateSettings { it.copy(adminServerUrl = "") }
                            }) {
                                Text("Clear")
                            }
                        }
                    }
                    when (remoteUpdateState) {
                        RemoteUpdateCheckState.Idle -> Unit
                        RemoteUpdateCheckState.Checking -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("Checking update server…", style = MaterialTheme.typography.bodySmall)
                        }
                        is RemoteUpdateCheckState.UpToDate -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EmeraldSuccess, modifier = Modifier.size(16.dp))
                            Text(remoteUpdateState.message, style = MaterialTheme.typography.bodySmall, color = EmeraldSuccess)
                        }
                        is RemoteUpdateCheckState.UpdateFound -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Text(
                                "v${remoteUpdateState.config.latestVersionName} available",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        is RemoteUpdateCheckState.Error -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = RoseError, modifier = Modifier.size(16.dp))
                            Text(remoteUpdateState.message, style = MaterialTheme.typography.bodySmall, color = RoseError)
                        }
                    }
                }
            }

            // 10. About KazisTube
            item {
                SettingsSectionCard(title = "About") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenAbout)
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        com.example.ui.components.KazisBrandLogo(
                            size = 44.dp,
                            cornerRadius = 11.dp,
                            contentDescription = "KazisTube official logo",
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("About KazisTube", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "KazisTube by KazisMods • v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(20.dp)) }
        }
    }

    if (showChangePinDialog) {
        ChangePinDialog(
            isChange = vaultCrypto.isPinConfigured(),
            onSave = { pin ->
                vaultCrypto.setupOrChangePin(pin)
                showChangePinDialog = false
                onShowMessage("Private Store PIN updated")
            },
            onDismiss = { showChangePinDialog = false },
        )
    }
}

@Composable
private fun ChangePinDialog(
    isChange: Boolean,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var pin1 by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isChange) "Change Vault PIN" else "Set Vault PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = pin1,
                    onValueChange = { pin1 = it.take(16) },
                    label = { Text("New PIN (4+ digits)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                OutlinedTextField(
                    value = pin2,
                    onValueChange = { pin2 = it.take(16) },
                    label = { Text("Confirm PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = RoseError)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    pin1.length < 4 -> error = "PIN must be at least 4 characters."
                    pin1 != pin2 -> error = "PINs do not match."
                    else -> onSave(pin1)
                }
            }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun NavRowItem(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        KazisBadgePill(
            text = if (granted) "Granted" else "Not Granted",
            containerColor = if (granted) EmeraldContainer else AmberContainer,
            contentColor = if (granted) EmeraldSuccess else AmberPaused,
        )
    }
}

@Composable
private fun StorageStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelLarge)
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
    onOpenRestrictedGate: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    var versionTapCount by remember { mutableStateOf(0) }
    var lastTapMs by remember { mutableStateOf(0L) }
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
                            com.example.ui.components.KazisBrandLogo(
                                size = 84.dp,
                                cornerRadius = 22.dp,
                                contentDescription = "KazisTube official logo",
                            )
                            Text("KazisTube", style = MaterialTheme.typography.headlineMedium)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        val now = System.currentTimeMillis()
                                        if (now - lastTapMs > 2500L) {
                                            versionTapCount = 1
                                        } else {
                                            versionTapCount++
                                        }
                                        lastTapMs = now
                                        if (versionTapCount >= 7) {
                                            versionTapCount = 0
                                            onOpenRestrictedGate?.invoke()
                                        }
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                            ) {
                                KazisBadgePill(text = "by KazisMods • v${BuildConfig.VERSION_NAME}")
                            }
                            Text(
                                text = "Free video discovery, hardened multi-tab browser, automatic & manual media detection, resumable download manager, in-app Media Gallery, SAF File Manager, and encrypted Private Store.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item {
                    SettingsSectionCard(title = "Security & Privacy") {
                        BulletLine(Icons.Rounded.Security, "Strict HTTPS verification — SSL certificates are never bypassed.")
                        BulletLine(Icons.Rounded.Security, "Private Store files are AES-256-GCM encrypted using Android Keystore keys.")
                        BulletLine(Icons.Rounded.Security, "Vault PINs are hashed with salted PBKDF2 and protected by attempt rate limiting.")
                        BulletLine(Icons.Rounded.Security, "Optional API keys are encrypted locally — zero keys bundled in the APK.")
                    }
                }
                item {
                    SettingsSectionCard(title = "Architecture") {
                        Text(
                            "Kotlin • Jetpack Compose • Material 3 • Room Database (v3) • OkHttp • Media3 ExoPlayer • Storage Access Framework • Android Keystore & BiometricPrompt",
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

private fun openNotificationSettings(context: Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }
    }
    runCatching { context.startActivity(intent) }
}

private fun openAppDetailsSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
    }
    runCatching { context.startActivity(intent) }
}
