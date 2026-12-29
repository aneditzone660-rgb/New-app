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
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.ui.components.KazisBadgePill
import com.example.ui.components.KazisBrandLogo
import com.example.ui.i18n.LocalKazisStrings
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.RoseContainer
import com.example.ui.theme.RoseError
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    recentDownloads: List<DownloadEntity>,
    recentlyWatched: List<RecentlyWatchedEntity>,
    browserHistory: List<HistoryEntity>,
    activeCount: Int,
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
    onOpenAbout: () -> Unit = {},
    onOpenAdultMode: () -> Unit = {},
    onOpenFile: (DownloadEntity) -> Unit,
    onShareFile: (DownloadEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    val strings = LocalKazisStrings.current
    var query by remember { mutableStateOf("") }
    var showMoreSheet by remember { mutableStateOf(false) }

    // Strictly show ONLY verified COMPLETED downloads under Recent Downloads (never failed/cancelled)
    val completedRecent = remember(recentDownloads) {
        recentDownloads.filter { it.statusEnum == DownloadStatus.COMPLETED }.take(6)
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
            browserHistory
                .filter {
                    it.title.contains(trimmedQuery, ignoreCase = true) ||
                        it.url.contains(trimmedQuery, ignoreCase = true)
                }
                .distinctBy { it.url }
                .take(4)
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
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KazisBrandLogo(
                            size = 42.dp,
                            cornerRadius = 12.dp,
                            contentDescription = "KazisTube official logo",
                            modifier = Modifier.testTag("home_header_logo"),
                        )
                        Column {
                            Text(
                                text = "KazisTube",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = strings.byline,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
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
                                strings.searchPlaceholder,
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

                    // Smart live suggestions dropdown when typing (never includes Adult Mode data)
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

            // Balanced 3×2 Workspace Grid — includes dedicated "More" tile (Adult Mode NEVER directly on Home)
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
                        WorkspaceTile(
                            label = "More",
                            icon = Icons.Rounded.GridView,
                            accent = Color(0xFFA855F7),
                            onClick = { showMoreSheet = true },
                            testTag = "home_tile_more",
                            modifier = Modifier.weight(1f),
                            highlighted = true,
                        )
                    }
                }
            }

            // Prominent "More" Banner Card (clearly visible organized entry point)
            item {
                Surface(
                    onClick = { showMoreSheet = true },
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_more_card"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GridView,
                                contentDescription = "More tools",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "More Tools & Options",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Bookmarks, History, Settings, About & Protected Modules",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
                    Text(strings.recentDownloads, style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onOpenDownloads) { Text(if (strings.language.code == "BN") "সবগুলো" else "All Downloads") }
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
                                    "Open any shortcut above or paste a video link to watch and download supported media.",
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

            // Compact Recently Watched Strip (if present)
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

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    // Dedicated "More" ModalBottomSheet — houses additional tools including protected Adult Mode (18+)
    if (showMoreSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showMoreSheet = false },
            sheetState = sheetState,
            modifier = Modifier.testTag("home_more_sheet"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("More Options", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Additional KazisTube tools, library features, and protected modules.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))

                MoreFeatureRow(
                    icon = Icons.Rounded.Bookmark,
                    title = "Bookmarks",
                    subtitle = "Saved websites & quick links",
                    accent = Color(0xFFA855F7),
                    testTag = "more_bookmarks_item",
                    onClick = { showMoreSheet = false; onOpenBookmarks() },
                )
                MoreFeatureRow(
                    icon = Icons.Rounded.History,
                    title = "Browsing History",
                    subtitle = "View or clear normal browser history",
                    accent = Color(0xFF38BDF8),
                    testTag = "more_history_item",
                    onClick = { showMoreSheet = false; onOpenHistory() },
                )
                MoreFeatureRow(
                    icon = Icons.Rounded.FolderOpen,
                    title = "File Manager",
                    subtitle = "Browse downloaded folders & SAF storage",
                    accent = EmeraldSuccess,
                    testTag = "more_files_item",
                    onClick = { showMoreSheet = false; onOpenFileManager() },
                )
                MoreFeatureRow(
                    icon = Icons.Rounded.Lock,
                    title = "Private Store",
                    subtitle = "AES-256-GCM encrypted media vault",
                    accent = Color(0xFFF59E0B),
                    testTag = "more_private_store_item",
                    onClick = { showMoreSheet = false; onOpenPrivateStore() },
                )
                MoreFeatureRow(
                    icon = Icons.Rounded.Info,
                    title = "About KazisTube",
                    subtitle = "Version info, developer & security notices",
                    accent = MaterialTheme.colorScheme.primary,
                    testTag = "more_about_item",
                    onClick = { showMoreSheet = false; onOpenAbout() },
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )

                // Protected Adult Mode entry — ONLY inside More (and Settings), NEVER directly on Home Page
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = RoseContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, RoseError.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable {
                            showMoreSheet = false
                            onOpenAdultMode()
                        }
                        .testTag("more_adult_mode_item"),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(RoseError.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Shield, contentDescription = null, tint = RoseError)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("Adult Mode (18+)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                KazisBadgePill(
                                    text = "Protected",
                                    containerColor = RoseContainer,
                                    contentColor = RoseError,
                                )
                            }
                            Text(
                                "Disabled by default • Separate PIN, age check & isolated directory",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = RoseError)
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreFeatureRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    testTag: String,
    onClick: () -> Unit,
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
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = accent)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
    highlighted: Boolean = false,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant),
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
