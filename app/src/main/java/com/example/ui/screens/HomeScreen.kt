package com.example.ui.screens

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
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadStatus
import com.example.data.db.RecentlyWatchedEntity
import com.example.discovery.DiscoveredVideo
import com.example.discovery.DiscoveryCategory
import com.example.ui.components.DownloadItemCard
import com.example.ui.components.KazisBadgePill
import com.example.ui.components.KazisEmptyState
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.util.UrlAndFormatUtils

@Composable
fun HomeScreen(
    recentDownloads: List<DownloadEntity>,
    recentlyWatched: List<RecentlyWatchedEntity>,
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
    onPauseDownload: (Long) -> Unit,
    onResumeDownload: (Long) -> Unit,
    onCancelDownload: (Long) -> Unit,
    onRetryDownload: (Long) -> Unit,
    onOpenFile: (DownloadEntity) -> Unit,
    onShareFile: (DownloadEntity) -> Unit,
    onRequestDelete: (DownloadEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    var query by remember { mutableStateOf("") }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Premium Obsidian + Violet Hero Banner
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(modifier = Modifier.fillMaxWidth().height(144.dp)) {
                        Image(
                            painter = painterResource(id = R.drawable.img_home_hero),
                            contentDescription = "KazisTube hero artwork",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize(),
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.horizontalGradient(
                                        0f to Color(0xE809090D),
                                        0.6f to Color(0xAA09090D),
                                        1f to Color(0x3309090D),
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                KazisBadgePill(
                                    text = "by KazisMods",
                                    containerColor = Color(0x558B5CF6),
                                    contentColor = Color(0xFFEDE9FE),
                                )
                                if (activeCount > 0) {
                                    KazisBadgePill(
                                        text = "$activeCount downloading",
                                        containerColor = CyanContainer,
                                        contentColor = CyanPulse,
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = "KazisTube",
                                    style = MaterialTheme.typography.headlineLarge,
                                    color = Color.White,
                                )
                                Text(
                                    text = "Discover free videos. Browse smart. Protect private files.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFD9D5EA),
                                )
                            }
                        }
                    }
                }
            }

            // Video Search / Direct URL Detect Bar
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = {
                            Text(
                                "Search free videos or paste video URL…",
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    val pasted = clipboard.getText()?.text.orEmpty()
                                    if (pasted.isNotBlank()) query = pasted.trim()
                                },
                                modifier = Modifier.testTag("home_paste_button"),
                            ) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste link")
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                val trimmed = query.trim()
                                if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                                    onDetectDirectLink(trimmed)
                                } else if (trimmed.isNotBlank()) {
                                    onSearchVideos(trimmed)
                                }
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_search_input"),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                val trimmed = query.trim()
                                if (trimmed.isBlank()) onOpenBrowserTab()
                                else if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
                                    onOpenUrlInBrowser(trimmed)
                                } else {
                                    onSearchVideos(trimmed)
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("home_search_button"),
                        ) {
                            Icon(
                                if (query.isBlank()) Icons.Rounded.TravelExplore else Icons.Rounded.Search,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (query.isBlank()) "Open Browser" else "Search", maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = {
                                val target = query.trim().ifBlank {
                                    clipboard.getText()?.text?.trim().orEmpty()
                                }
                                if (target.isNotBlank()) {
                                    query = target
                                    onDetectDirectLink(target)
                                } else {
                                    onOpenBrowserTab()
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("home_detect_button"),
                        ) {
                            Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Detect Link", maxLines = 1)
                        }
                    }
                }
            }

            // Quick Access 4-tile Hub: Browser, Gallery, File Manager, Private Store
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QuickHubTile(
                        label = "Browser",
                        icon = Icons.Rounded.Language,
                        accent = MaterialTheme.colorScheme.primary,
                        onClick = onOpenBrowserTab,
                        modifier = Modifier.weight(1f),
                        testTag = "home_tile_browser",
                    )
                    QuickHubTile(
                        label = "Gallery",
                        icon = Icons.Rounded.PhotoLibrary,
                        accent = CyanPulse,
                        onClick = onOpenGallery,
                        modifier = Modifier.weight(1f),
                        testTag = "home_tile_gallery",
                    )
                    QuickHubTile(
                        label = "Files",
                        icon = Icons.Rounded.FolderOpen,
                        accent = EmeraldSuccess,
                        onClick = onOpenFileManager,
                        modifier = Modifier.weight(1f),
                        testTag = "home_tile_files",
                    )
                    QuickHubTile(
                        label = "Private Vault",
                        icon = Icons.Rounded.Lock,
                        accent = Color(0xFFF59E0B),
                        onClick = onOpenPrivateStore,
                        modifier = Modifier.weight(1f),
                        testTag = "home_tile_vault",
                    )
                }
            }

            // Active Download Banner
            if (activeCount > 0) {
                item {
                    val activePreview = recentDownloads.firstOrNull {
                        it.statusEnum == DownloadStatus.DOWNLOADING || it.statusEnum == DownloadStatus.QUEUED
                    }
                    Surface(
                        onClick = onOpenDownloads,
                        shape = MaterialTheme.shapes.medium,
                        color = CyanContainer,
                        border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.4f)),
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

            // Recently Watched Strip
            if (recentlyWatched.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("Recently Watched", style = MaterialTheme.typography.titleMedium)
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(recentlyWatched.take(10), key = { it.videoId }) { item ->
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .width(164.dp)
                                        .clip(MaterialTheme.shapes.medium)
                                        .clickable { onOpenRecentlyWatched(item) },
                                ) {
                                    Column {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(92.dp)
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
                                            Text(
                                                item.title,
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                item.sourceName,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Recent Downloads
            if (recentDownloads.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Recent Downloads", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = onOpenDownloads) { Text("See all") }
                    }
                }
                items(recentDownloads.take(2), key = { "dl_${it.id}" }) { entity ->
                    DownloadItemCard(
                        item = entity,
                        onPause = { onPauseDownload(entity.id) },
                        onResume = { onResumeDownload(entity.id) },
                        onCancel = { onCancelDownload(entity.id) },
                        onRetry = { onRetryDownload(entity.id) },
                        onOpen = { onOpenFile(entity) },
                        onShare = { onShareFile(entity) },
                        onDelete = { onRequestDelete(entity) },
                    )
                }
            }

            // Free Video Discovery Header + Category Chips
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Discover Free Videos", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (discoveryActiveSources.isNotEmpty()) {
                                    "Sources: ${discoveryActiveSources.joinToString(" • ")}"
                                } else {
                                    "Public domain & openly licensed feeds"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = onRefreshDiscovery, modifier = Modifier.testTag("home_refresh_discovery")) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh discovery feed")
                        }
                    }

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
            }

            // Discovery Feed States
            if (discoveryLoading && discoveryVideos.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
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
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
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
private fun QuickHubTile(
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
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(20.dp))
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

                // Source attribution badge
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

                // Duration badge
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KazisBadgePill(
                        text = video.licenseInfo.take(28),
                        containerColor = if (video.isDirectlyDownloadable) EmeraldContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (video.isDirectlyDownloadable) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (video.description.isNotBlank()) {
                    Text(
                        text = video.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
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
                    }
                }
            }
        }
    }
}
