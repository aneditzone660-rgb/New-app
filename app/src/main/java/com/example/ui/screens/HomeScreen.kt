package com.example.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadStatus
import com.example.data.db.HistoryEntity
import com.example.data.db.RecentlyWatchedEntity
import com.example.discovery.DiscoveredVideo
import com.example.discovery.DiscoveryCategory
import com.example.ui.components.KazisBadgePill
import com.example.ui.components.KazisEmptyState
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.util.UrlAndFormatUtils

data class VideoSiteShortcut(
    val id: String,
    val label: String,
    val url: String,
    @DrawableRes val logoRes: Int,
    val badgeBg: Color,
)

private val VIDEO_SITE_SHORTCUTS = listOf(
    VideoSiteShortcut("youtube", "YouTube", "https://m.youtube.com", R.drawable.ic_site_youtube, Color(0xFF1F1416)),
    VideoSiteShortcut("moviebox", "MovieBox", "https://moviebox.ng", R.drawable.ic_site_moviebox, Color(0xFF1D142E)),
    VideoSiteShortcut("vimeo", "Vimeo", "https://vimeo.com/watch", R.drawable.ic_site_vimeo, Color(0xFF102029)),
    VideoSiteShortcut("archive", "Archive", "https://archive.org/details/movies", R.drawable.ic_site_archive, Color(0xFF1B1B22)),
    VideoSiteShortcut("pexels", "Pexels", "https://www.pexels.com/videos/", R.drawable.ic_site_pexels, Color(0xFF0E231E)),
    VideoSiteShortcut("pixabay", "Pixabay", "https://pixabay.com/videos/", R.drawable.ic_site_pixabay, Color(0xFF12211C)),
)

@Composable
fun HomeScreen(
    recentDownloads: List<DownloadEntity>,
    recentlyWatched: List<RecentlyWatchedEntity>,
    browserHistory: List<HistoryEntity>,
    activeCount: Int,
    selectedCategory: DiscoveryCategory,
    discoveryVideos: List<DiscoveredVideo>,
    discoveryLoading: Boolean,
    discoveryError: String?,
    discoveryHasMore: Boolean,
    discoveryActiveSources: List<String>,
    onSelectCategory: (DiscoveryCategory) -> Unit,
    onSearchVideos: (String) -> Unit,
    onRefreshDiscovery: () -> Unit,
    onLoadMoreDiscovery: () -> Unit,
    onWatchDiscovered: (DiscoveredVideo) -> Unit,
    onDownloadDiscovered: (DiscoveredVideo) -> Unit,
    onOpenRecentlyWatched: (RecentlyWatchedEntity) -> Unit,
    onOpenUrlInBrowser: (String) -> Unit,
    onDetectDirectLink: (String) -> Unit,
    onOpenBrowserTab: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenFileManager: () -> Unit,
    onOpenPrivateStore: () -> Unit,
    onOpenBookmarks: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenFile: (DownloadEntity) -> Unit,
    onShareFile: (DownloadEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    var query by remember { mutableStateOf("") }
    var showDiscover by remember { mutableStateOf(true) }

    // Strictly show ONLY verified COMPLETED downloads under Recent Downloads (never failed/cancelled)
    val completedRecent = remember(recentDownloads) {
        recentDownloads.filter { it.statusEnum == DownloadStatus.COMPLETED }.take(5)
    }

    val trimmedQuery = query.trim()
    val looksLikeUrl = remember(trimmedQuery) {
        trimmedQuery.startsWith("http://", true) ||
            trimmedQuery.startsWith("https://", true) ||
            (!trimmedQuery.contains(" ") && trimmedQuery.contains(".") && trimmedQuery.length >= 4)
    }

    val suggestions = remember(trimmedQuery, browserHistory) {
        if (trimmedQuery.isBlank()) {
            emptyList()
        } else {
            val fromHistory = browserHistory
                .filter {
                    it.title.contains(trimmedQuery, ignoreCase = true) ||
                        it.url.contains(trimmedQuery, ignoreCase = true)
                }
                .distinctBy { it.url }
                .take(3)
            fromHistory
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Clean Obsidian + Violet Brand Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF7C3AED), Color(0xFF4F46E5))
                                    )
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Column {
                            Text(
                                text = "KazisTube",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "by KazisMods",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (activeCount > 0) {
                            Surface(
                                onClick = onOpenDownloads,
                                shape = RoundedCornerShape(999.dp),
                                color = CyanContainer,
                                border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.4f)),
                                modifier = Modifier.testTag("home_active_badge"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, tint = CyanPulse, modifier = Modifier.size(14.dp))
                                    Text("$activeCount", style = MaterialTheme.typography.labelMedium, color = CyanPulse)
                                }
                            }
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("home_header_settings_button"),
                        ) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Prominent Top Search Bar (Google Search, Direct URL, Pasted Video Link + Suggestions)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = {
                            Text(
                                "Search Google or paste video URL…",
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                if (looksLikeUrl) Icons.Rounded.Link else Icons.Rounded.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (query.isNotEmpty()) {
                                    IconButton(onClick = { query = "" }) {
                                        Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        val pasted = clipboard.getText()?.text?.trim().orEmpty()
                                        if (pasted.isNotBlank()) {
                                            query = pasted
                                        }
                                    },
                                    modifier = Modifier.testTag("home_paste_button"),
                                ) {
                                    Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste URL or text")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(20.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                if (trimmedQuery.isNotBlank()) {
                                    onOpenUrlInBrowser(trimmedQuery)
                                }
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_search_input"),
                    )

                    // Direct quick actions: Paste URL, Open Browser, Detect Video
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                val pasted = clipboard.getText()?.text?.trim().orEmpty()
                                if (pasted.isNotBlank()) {
                                    query = pasted
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("home_action_paste_url"),
                        ) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Paste URL", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FilledTonalButton(
                            onClick = {
                                if (trimmedQuery.isNotBlank()) {
                                    onOpenUrlInBrowser(trimmedQuery)
                                } else {
                                    onOpenBrowserTab()
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("home_action_open_browser"),
                        ) {
                            Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Open Browser", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Button(
                            onClick = {
                                val candidate = if (looksLikeUrl) {
                                    if (trimmedQuery.startsWith("http", true)) trimmedQuery else "https://$trimmedQuery"
                                } else {
                                    val pasted = clipboard.getText()?.text?.trim().orEmpty()
                                    UrlAndFormatUtils.extractFirstUrlFromText(pasted).orEmpty()
                                }
                                if (candidate.isNotBlank() && UrlAndFormatUtils.isSafeWebUrl(candidate)) {
                                    query = candidate
                                    onDetectDirectLink(candidate)
                                } else {
                                    onOpenBrowserTab()
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("home_action_detect_video"),
                        ) {
                            Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Detect Video", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    // Smart live suggestions dropdown when typing
                    AnimatedVisibility(visible = trimmedQuery.isNotBlank(), enter = fadeIn(), exit = fadeOut()) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                SuggestionRow(
                                    icon = Icons.Rounded.Search,
                                    label = "Search Google for \"$trimmedQuery\"",
                                    sub = "Opens in KazisTube Browser",
                                    onClick = { onOpenUrlInBrowser(trimmedQuery) },
                                )
                                if (looksLikeUrl) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                    val normalized = if (trimmedQuery.startsWith("http", true)) trimmedQuery else "https://$trimmedQuery"
                                    SuggestionRow(
                                        icon = Icons.Rounded.Radar,
                                        label = "Detect & Watch video at URL",
                                        sub = normalized,
                                        accent = MaterialTheme.colorScheme.primary,
                                        onClick = { onDetectDirectLink(normalized) },
                                    )
                                } else {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                    SuggestionRow(
                                        icon = Icons.Rounded.VideoLibrary,
                                        label = "Search free videos: \"$trimmedQuery\"",
                                        sub = "Archive.org, Wikimedia & configured sources",
                                        accent = CyanPulse,
                                        onClick = { onSearchVideos(trimmedQuery) },
                                    )
                                }
                                suggestions.forEach { hist ->
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                    SuggestionRow(
                                        icon = Icons.Rounded.Language,
                                        label = hist.title.ifBlank { hist.url },
                                        sub = hist.url,
                                        onClick = { onOpenUrlInBrowser(hist.url) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 6 Genuine Video Website Shortcuts with bundled logo marks
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Video Websites",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        VIDEO_SITE_SHORTCUTS.chunked(3).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowItems.forEach { site ->
                                    WebsiteShortcutCard(
                                        site = site,
                                        onClick = { onOpenUrlInBrowser(site.url) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Compact 6-Tile Workspace Hub: Browser, Downloads, Gallery, Files, Private Vault, Settings
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Workspace",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WorkspaceTile("Browser", Icons.Rounded.Language, MaterialTheme.colorScheme.primary, onOpenBrowserTab, "home_tile_browser", Modifier.weight(1f))
                        WorkspaceTile("Downloads", Icons.Rounded.Download, CyanPulse, onOpenDownloads, "home_tile_downloads", Modifier.weight(1f))
                        WorkspaceTile("Gallery", Icons.Rounded.PhotoLibrary, Color(0xFFEC4899), onOpenGallery, "home_tile_gallery", Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WorkspaceTile("Files", Icons.Rounded.FolderOpen, EmeraldSuccess, onOpenFileManager, "home_tile_files", Modifier.weight(1f))
                        WorkspaceTile("Private Vault", Icons.Rounded.Lock, Color(0xFFF59E0B), onOpenPrivateStore, "home_tile_vault", Modifier.weight(1f))
                        WorkspaceTile("Settings", Icons.Rounded.Settings, Color(0xFF94A3B8), onOpenSettings, "home_tile_settings", Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WorkspaceTile("Bookmarks", Icons.Rounded.Bookmark, Color(0xFFA855F7), onOpenBookmarks, "home_tile_bookmarks", Modifier.weight(1f))
                        WorkspaceTile("History", Icons.Rounded.History, Color(0xFF38BDF8), onOpenHistory, "home_tile_history", Modifier.weight(1f))
                    }
                }
            }

            // Active Download Strip (shown only when actively downloading/queued)
            if (activeCount > 0) {
                item {
                    val activePreview = recentDownloads.firstOrNull {
                        it.statusEnum == DownloadStatus.DOWNLOADING || it.statusEnum == DownloadStatus.QUEUED
                    }
                    Surface(
                        onClick = onOpenDownloads,
                        shape = MaterialTheme.shapes.medium,
                        color = CyanContainer,
                        border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_active_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, tint = CyanPulse)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "$activeCount active download(s)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = CyanPulse,
                                )
                                if (activePreview != null) {
                                    Text(
                                        text = activePreview.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Text("View", style = MaterialTheme.typography.labelLarge, color = CyanPulse)
                        }
                    }
                }
            }

            // Recent Downloads (Strictly verified COMPLETED items only — never failed downloads!)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Recent Downloads", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onOpenDownloads) { Text("All Downloads") }
                }
            }
            if (completedRecent.isEmpty()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("No completed downloads yet", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Open any shortcut above to browse, watch, and download supported videos.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            } else {
                items(completedRecent, key = { "home_done_${it.id}" }) { entity ->
                    CompletedDownloadRow(
                        item = entity,
                        onPlay = { onOpenFile(entity) },
                        onShare = { onShareFile(entity) },
                    )
                }
            }

            // Compact Recently Watched Strip
            if (recentlyWatched.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Recently Watched", style = MaterialTheme.typography.titleMedium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(recentlyWatched.take(8), key = { it.videoId }) { item ->
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .width(156.dp)
                                        .clip(MaterialTheme.shapes.medium)
                                        .clickable { onOpenRecentlyWatched(item) },
                                ) {
                                    Column {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(88.dp)
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (item.thumbnailUrl.isNotBlank()) {
                                                AsyncImage(
                                                    model = item.thumbnailUrl,
                                                    contentDescription = item.title,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            } else {
                                                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            if (item.durationLabel.isNotBlank()) {
                                                Surface(
                                                    color = Color.Black.copy(alpha = 0.72f),
                                                    shape = RoundedCornerShape(4.dp),
                                                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                                                ) {
                                                    Text(
                                                        item.durationLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color.White,
                                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                        }
                                        Column(modifier = Modifier.padding(8.dp)) {
                                            Text(item.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(item.sourceName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Free Video Discovery Section (clean toggle so Home stays uncluttered)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Discover Free Videos", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (discoveryActiveSources.isNotEmpty()) {
                                discoveryActiveSources.joinToString(" • ")
                            } else {
                                "Public domain & openly licensed feeds"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onRefreshDiscovery, modifier = Modifier.testTag("home_refresh_discovery")) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh discovery feed")
                        }
                        TextButton(onClick = { showDiscover = !showDiscover }) {
                            Text(if (showDiscover) "Hide" else "Show")
                        }
                    }
                }
            }

            if (showDiscover) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(DiscoveryCategory.entries, key = { it.name }) { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = {
                                    query = ""
                                    onSelectCategory(cat)
                                },
                                label = { Text(cat.label) },
                                modifier = Modifier.testTag("category_chip_${cat.name.lowercase()}"),
                            )
                        }
                    }
                }

                if (discoveryLoading && discoveryVideos.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                } else if (discoveryError != null && discoveryVideos.isEmpty()) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            KazisEmptyState(
                                icon = Icons.Rounded.VideoLibrary,
                                title = "Could not load discovery feed",
                                body = discoveryError,
                                actionLabel = "Retry",
                                onAction = onRefreshDiscovery,
                            )
                        }
                    }
                } else {
                    items(discoveryVideos, key = { it.id }) { video ->
                        DiscoveryVideoCard(
                            video = video,
                            onWatch = { onWatchDiscovered(video) },
                            onDownload = { onDownloadDiscovered(video) },
                        )
                    }

                    if (discoveryHasMore) {
                        item {
                            OutlinedButton(
                                onClick = onLoadMoreDiscovery,
                                enabled = !discoveryLoading,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("discovery_load_more_button"),
                            ) {
                                if (discoveryLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(if (discoveryLoading) "Loading more…" else "Load More Videos")
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun SuggestionRow(
    icon: ImageVector,
    label: String,
    sub: String,
    accent: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun WebsiteShortcutCard(
    site: VideoSiteShortcut,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("home_site_${site.id}"),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(site.badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = site.logoRes),
                    contentDescription = "${site.label} logo",
                    modifier = Modifier.size(30.dp),
                )
            }
            Text(
                text = site.label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun WorkspaceTile(
    label: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(18.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CompletedDownloadRow(
    item: DownloadEntity,
    onPlay: () -> Unit,
    onShare: () -> Unit,
) {
    val isAudio = item.mimeType.startsWith("audio/")
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onPlay)
            .testTag("home_completed_download"),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (item.thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                } else {
                    Icon(
                        if (isAudio) Icons.Rounded.AudioFile else Icons.Rounded.VideoFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = item.fileName.ifBlank { item.title },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KazisBadgePill(
                        text = "${item.formatLabel} ${item.resolutionLabel}".trim(),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    KazisBadgePill(
                        text = "Done",
                        containerColor = EmeraldContainer,
                        contentColor = EmeraldSuccess,
                        icon = Icons.Rounded.CheckCircle,
                    )
                    if (item.totalBytes > 0) {
                        Text(
                            text = UrlAndFormatUtils.formatBytes(item.totalBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            IconButton(onClick = onPlay) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun DiscoveryVideoCard(
    video: DiscoveredVideo,
    onWatch: () -> Unit,
    onDownload: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onWatch),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (video.thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = video.thumbnailUrl,
                        contentDescription = video.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(40.dp),
                    )
                }

                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                ) {
                    Text(
                        text = video.source.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                UrlAndFormatUtils.formatDuration(video.durationSeconds.takeIf { it > 0 })?.let { dur ->
                    Surface(
                        color = Color.Black.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
                    ) {
                        Text(
                            text = dur,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    KazisBadgePill(
                        text = video.licenseInfo.take(28),
                        containerColor = if (video.isDirectlyDownloadable) EmeraldContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (video.isDirectlyDownloadable) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onWatch,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(44.dp),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Watch", maxLines = 1)
                    }
                    if (video.isDirectlyDownloadable) {
                        Button(
                            onClick = onDownload,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(44.dp),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Download", maxLines = 1)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onWatch,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(44.dp),
                        ) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Open Site", maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
