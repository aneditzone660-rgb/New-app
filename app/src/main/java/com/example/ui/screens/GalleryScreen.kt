package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import coil.request.videoFramePercent
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadStatus
import com.example.data.db.GalleryAlbumEntity
import com.example.data.db.GalleryAlbumItemEntity
import com.example.gallery.GalleryMediaItem
import com.example.gallery.GallerySortMode
import com.example.gallery.MediaStoreGalleryLoader
import com.example.ui.components.ConfirmDeleteDialog
import com.example.ui.components.KazisEmptyState
import com.example.util.UrlAndFormatUtils
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val GALLERY_TABS = listOf("All", "Photos", "Videos", "Albums", "Favorites")

@Composable
fun GalleryScreen(
    albums: List<GalleryAlbumEntity>,
    albumItems: List<GalleryAlbumItemEntity>,
    favoriteUris: Set<String>,
    sortMode: GallerySortMode,
    completedDownloads: List<DownloadEntity> = emptyList(),
    refreshTrigger: Int = 0,
    onChangeSortMode: (GallerySortMode) -> Unit,
    onToggleFavorite: (String, Boolean) -> Unit,
    onCreateAlbum: (String) -> Unit,
    onRenameAlbum: (Long, String) -> Unit,
    onDeleteAlbum: (Long) -> Unit,
    onAddItemsToAlbum: (Long, List<String>) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasPermission by remember { mutableStateOf(MediaStoreGalleryLoader.hasGalleryPermission(context)) }
    var deviceMediaItems by remember { mutableStateOf<List<GalleryMediaItem>>(emptyList()) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var manualRefreshTick by remember { mutableIntStateOf(0) }

    var selectedAlbum by remember { mutableStateOf<GalleryAlbumEntity?>(null) }
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedUris by remember { mutableStateOf<Set<String>>(emptySet()) }

    var viewerStartIndex by remember { mutableStateOf<Int?>(null) }
    var viewerItems by remember { mutableStateOf<List<GalleryMediaItem>>(emptyList()) }
    var detailsItem by remember { mutableStateOf<GalleryMediaItem?>(null) }

    var showCreateAlbumDialog by remember { mutableStateOf(false) }
    var renameAlbumTarget by remember { mutableStateOf<GalleryAlbumEntity?>(null) }
    var showAddToAlbumDialog by remember { mutableStateOf(false) }
    var deleteUrisConfirm by remember { mutableStateOf<List<String>?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasPermission = MediaStoreGalleryLoader.hasGalleryPermission(context)
        if (hasPermission) {
            scope.launch {
                deviceMediaItems = MediaStoreGalleryLoader.loadSharedMedia(context, sortMode)
            }
        }
    }

    // Zero-permission Photo Picker fallback if user declines broad gallery read
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(20),
    ) { uris ->
        if (uris.isNotEmpty()) {
            val picked = uris.map { uri ->
                val mime = context.contentResolver.getType(uri).orEmpty()
                GalleryMediaItem(
                    uri = uri.toString(),
                    displayName = uri.lastPathSegment ?: "Picked Media",
                    mimeType = mime.ifBlank { "image/*" },
                    isVideo = mime.startsWith("video/"),
                    sizeBytes = 0L,
                    dateAddedSec = System.currentTimeMillis() / 1000L,
                )
            }
            deviceMediaItems = (picked + deviceMediaItems).distinctBy { it.uri }
        }
    }

    // Auto-refresh MediaStore whenever permission, sort mode, manual refresh, or a completed download updates
    LaunchedEffect(hasPermission, sortMode, refreshTrigger, manualRefreshTick) {
        if (hasPermission) {
            deviceMediaItems = MediaStoreGalleryLoader.loadSharedMedia(context, sortMode)
        }
    }

    // Combine MediaStore items with completed local KazisTube downloads (never Private Store vault items)
    val mediaItems = remember(deviceMediaItems, completedDownloads, sortMode) {
        val existingUris = deviceMediaItems.map { it.uri }.toSet()
        val existingNames = deviceMediaItems.map { it.displayName.lowercase(Locale.ROOT) }.toSet()
        val downloadItems = completedDownloads
            .filter {
                it.statusEnum == DownloadStatus.COMPLETED &&
                    it.contentUri.isNotBlank() &&
                    !it.filePath.contains("private_vault", ignoreCase = true) &&
                    !it.fileName.endsWith(".kvlt", ignoreCase = true) &&
                    (it.mimeType.startsWith("video/", true) ||
                        it.mimeType.startsWith("image/", true) ||
                        it.mimeType.startsWith("audio/", true)) &&
                    it.contentUri !in existingUris &&
                    it.fileName.lowercase(Locale.ROOT) !in existingNames
            }
            .map { dl ->
                GalleryMediaItem(
                    uri = dl.contentUri,
                    displayName = dl.fileName.ifBlank { dl.title },
                    mimeType = dl.mimeType,
                    isVideo = dl.mimeType.startsWith("video/", true),
                    sizeBytes = dl.totalBytes.coerceAtLeast(0L),
                    dateAddedSec = (dl.completedAt ?: dl.updatedAt) / 1000L,
                    bucketName = "KazisTube Downloads",
                )
            }
        val merged = (downloadItems + deviceMediaItems).distinctBy { it.uri }
        when (sortMode) {
            GallerySortMode.NEWEST -> merged.sortedByDescending { it.dateAddedSec }
            GallerySortMode.OLDEST -> merged.sortedBy { it.dateAddedSec }
            GallerySortMode.NAME -> merged.sortedBy { it.displayName.lowercase(Locale.ROOT) }
        }
    }

    val filteredItems = remember(mediaItems, selectedTab, selectedAlbum, albumItems, favoriteUris, searchQuery) {
        val base = when {
            selectedAlbum != null -> {
                val allowed = albumItems.filter { it.albumId == selectedAlbum!!.id }.map { it.mediaUri }.toSet()
                mediaItems.filter { it.uri in allowed }
            }
            selectedTab == 1 -> mediaItems.filter { !it.isVideo && !it.mimeType.startsWith("audio/", true) }
            selectedTab == 2 -> mediaItems.filter { it.isVideo }
            selectedTab == 4 -> mediaItems.filter { it.uri in favoriteUris }
            else -> mediaItems
        }
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) base else base.filter { it.displayName.lowercase(Locale.ROOT).contains(q) }
    }

    // Unified Full-Screen Gallery Viewer (uses KazisMediaPlayerScreen for videos/audio — NO title in header!)
    if (viewerStartIndex != null && viewerItems.isNotEmpty()) {
        BackHandler { viewerStartIndex = null }
        GalleryFullScreenViewer(
            items = viewerItems,
            initialIndex = viewerStartIndex!!.coerceIn(0, viewerItems.lastIndex),
            favoriteUris = favoriteUris,
            onToggleFavorite = onToggleFavorite,
            onShare = { item ->
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = item.mimeType.ifBlank { "*/*" }
                    putExtra(Intent.EXTRA_STREAM, Uri.parse(item.uri))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching { context.startActivity(Intent.createChooser(intent, "Share")) }
            },
            onShowDetails = { detailsItem = it },
            onDelete = { deleteUrisConfirm = listOf(it.uri) },
            onClose = { viewerStartIndex = null },
        )
        detailsItem?.let { MediaDetailsDialog(item = it, onDismiss = { detailsItem = null }) }
        deleteUrisConfirm?.let { uris ->
            ConfirmDeleteDialog(
                title = "Delete Media?",
                message = "Remove ${uris.size} selected item(s) from shared storage?",
                onConfirm = {
                    uris.forEach { MediaStoreGalleryLoader.deleteMediaUri(context, it) }
                    deviceMediaItems = deviceMediaItems.filterNot { it.uri in uris }
                    viewerItems = viewerItems.filterNot { it.uri in uris }
                    deleteUrisConfirm = null
                    if (viewerItems.isEmpty()) {
                        viewerStartIndex = null
                    } else {
                        viewerStartIndex = (viewerStartIndex ?: 0).coerceIn(0, viewerItems.lastIndex)
                    }
                    onShowMessage("Deleted ${uris.size} item(s)")
                },
                onDismiss = { deleteUrisConfirm = null },
            )
        }
        return
    }

    if (selectedAlbum != null) {
        BackHandler { selectedAlbum = null }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectedAlbum != null) {
                IconButton(onClick = { selectedAlbum = null }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to albums")
                }
            } else {
                com.example.ui.components.KazisBrandLogo(
                    size = 34.dp,
                    cornerRadius = 9.dp,
                    modifier = Modifier.padding(end = 10.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (multiSelectMode) "${selectedUris.size} selected" else selectedAlbum?.name ?: "Gallery",
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (!multiSelectMode) {
                    Text(
                        text = "${mediaItems.size} item(s) • Vault isolated",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (multiSelectMode) {
                IconButton(onClick = { showAddToAlbumDialog = true }) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = "Add to album")
                }
                IconButton(onClick = {
                    val uris = selectedUris.map { Uri.parse(it) }
                    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                        type = "*/*"
                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(Intent.createChooser(intent, "Share media")) }
                }) {
                    Icon(Icons.Rounded.Share, contentDescription = "Share selected")
                }
                IconButton(onClick = { deleteUrisConfirm = selectedUris.toList() }) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete selected")
                }
                IconButton(onClick = {
                    multiSelectMode = false
                    selectedUris = emptySet()
                }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Exit selection")
                }
            } else {
                IconButton(onClick = { manualRefreshTick++ }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh gallery")
                }
                IconButton(onClick = { showSearch = !showSearch }) {
                    Icon(Icons.Rounded.Search, contentDescription = "Search media")
                }
                Box {
                    IconButton(onClick = { showSortMenu = true }) {
                        Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort media")
                    }
                    DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                        GallerySortMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(if (mode == sortMode) "✓ ${mode.label}" else mode.label) },
                                onClick = {
                                    showSortMenu = false
                                    onChangeSortMode(mode)
                                },
                            )
                        }
                    }
                }
                if (selectedTab == 3 && selectedAlbum == null) {
                    IconButton(onClick = { showCreateAlbumDialog = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = "Create album")
                    }
                }
            }
        }

        if (showSearch) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search gallery…") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        if (selectedAlbum == null) {
            PrimaryScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
                GALLERY_TABS.forEachIndexed { idx, label ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(label) },
                        modifier = Modifier.testTag("gallery_tab_${label.lowercase()}"),
                    )
                }
            }
        }

        if (!hasPermission && mediaItems.isEmpty() && selectedTab != 3) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                KazisEmptyState(
                    icon = Icons.Rounded.PhotoLibrary,
                    title = "Access your device media",
                    body = "KazisTube Gallery displays shared photos and videos using Android MediaStore. Private Store vault items are never indexed or shown here.",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { permissionLauncher.launch(MediaStoreGalleryLoader.requiredMediaPermissions()) },
                        modifier = Modifier.testTag("gallery_grant_permission_button"),
                    ) {
                        Text("Allow Media Access")
                    }
                    TextButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                    ) {
                        Text("Pick Files")
                    }
                }
            }
        } else if (selectedTab == 3 && selectedAlbum == null) {
            // Albums tab
            if (albums.isEmpty()) {
                KazisEmptyState(
                    icon = Icons.Rounded.Folder,
                    title = "No custom albums yet",
                    body = "Create an album to organize your favorite photos and videos locally.",
                    actionLabel = "Create Album",
                    onAction = { showCreateAlbumDialog = true },
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(albums, key = { it.id }) { album ->
                        val count = albumItems.count { it.albumId == album.id }
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable { selectedAlbum = album },
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(album.name, style = MaterialTheme.typography.titleMedium)
                                    Text("$count item(s)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { renameAlbumTarget = album }) {
                                    Icon(Icons.Rounded.Edit, contentDescription = "Rename album")
                                }
                                IconButton(onClick = { onDeleteAlbum(album.id) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete album")
                                }
                            }
                        }
                    }
                }
            }
        } else if (filteredItems.isEmpty()) {
            KazisEmptyState(
                icon = if (selectedTab == 2) Icons.Rounded.VideoLibrary else Icons.Rounded.PhotoLibrary,
                title = "No media found",
                body = if (selectedTab == 4) "Tap the heart icon on any photo or video to save it to Favorites."
                else "Try adjusting your search or selecting files with the Android Photo Picker.",
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 112.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(filteredItems, key = { it.uri }) { item ->
                    val isSelected = item.uri in selectedUris
                    val isAudio = item.mimeType.startsWith("audio/", true)
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable {
                                if (multiSelectMode) {
                                    selectedUris = if (isSelected) selectedUris - item.uri else selectedUris + item.uri
                                    if (selectedUris.isEmpty()) multiSelectMode = false
                                } else {
                                    viewerItems = filteredItems
                                    viewerStartIndex = filteredItems.indexOf(item).coerceAtLeast(0)
                                }
                            },
                    ) {
                        if (isAudio) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                                    .padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(Icons.Rounded.AudioFile, contentDescription = item.displayName, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                                Text(
                                    text = item.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        } else {
                            GalleryThumbnailImage(item = item, modifier = Modifier.fillMaxSize())
                        }

                        if (item.isVideo) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xAA09090D))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                                    Text(
                                        text = UrlAndFormatUtils.formatDuration(item.durationMs / 1000.0) ?: "Video",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                    )
                                }
                            }
                        }
                        if (item.uri in favoriteUris) {
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = "Favorite",
                                tint = Color(0xFFF43F5E),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(18.dp),
                            )
                        }
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                        } else if (!multiSelectMode) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .size(28.dp)
                                    .clickable {
                                        multiSelectMode = true
                                        selectedUris = setOf(item.uri)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(Color(0x55000000)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateAlbumDialog) {
        TextInputDialog(
            title = "Create Album",
            label = "Album name",
            initialValue = "",
            confirmLabel = "Create",
            onConfirm = {
                if (it.isNotBlank()) onCreateAlbum(it)
                showCreateAlbumDialog = false
            },
            onDismiss = { showCreateAlbumDialog = false },
        )
    }

    renameAlbumTarget?.let { target ->
        TextInputDialog(
            title = "Rename Album",
            label = "New name",
            initialValue = target.name,
            confirmLabel = "Save",
            onConfirm = {
                if (it.isNotBlank()) onRenameAlbum(target.id, it)
                renameAlbumTarget = null
            },
            onDismiss = { renameAlbumTarget = null },
        )
    }

    if (showAddToAlbumDialog) {
        AlertDialog(
            onDismissRequest = { showAddToAlbumDialog = false },
            title = { Text("Add to Album") },
            text = {
                if (albums.isEmpty()) {
                    Text("Create an album first from the Albums tab.")
                } else {
                    Column {
                        albums.forEach { album ->
                            TextButton(
                                onClick = {
                                    onAddItemsToAlbum(album.id, selectedUris.toList())
                                    showAddToAlbumDialog = false
                                    multiSelectMode = false
                                    selectedUris = emptySet()
                                    onShowMessage("Added to ${album.name}")
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(album.name)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddToAlbumDialog = false }) { Text("Close") }
            },
        )
    }

    deleteUrisConfirm?.let { uris ->
        ConfirmDeleteDialog(
            title = "Delete Media?",
            message = "Delete ${uris.size} item(s) permanently from shared storage?",
            onConfirm = {
                uris.forEach { MediaStoreGalleryLoader.deleteMediaUri(context, it) }
                deviceMediaItems = deviceMediaItems.filterNot { it.uri in uris }
                selectedUris = emptySet()
                multiSelectMode = false
                deleteUrisConfirm = null
                onShowMessage("Deleted ${uris.size} item(s)")
            },
            onDismiss = { deleteUrisConfirm = null },
        )
    }
}

/**
 * Reliable video/image thumbnail renderer:
 * 1. Uses Coil with registered VideoFrameDecoder (videoFramePercent = 0.1)
 * 2. If Coil fails, falls back to MediaStore loadThumbnail() / MediaMetadataRetriever off the main thread
 * 3. Only displays an informative icon + filename fallback when extraction genuinely fails
 */
@Composable
private fun GalleryThumbnailImage(
    item: GalleryMediaItem,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var coilFailed by remember(item.uri) { mutableStateOf(false) }
    var fallbackBitmap by remember(item.uri) { mutableStateOf<Bitmap?>(null) }
    var fallbackAttempted by remember(item.uri) { mutableStateOf(false) }

    val imageRequest = remember(item.uri, item.isVideo) {
        ImageRequest.Builder(context)
            .data(Uri.parse(item.uri))
            .crossfade(true)
            .apply {
                if (item.isVideo) {
                    videoFramePercent(0.1)
                }
            }
            .build()
    }

    LaunchedEffect(coilFailed, item.uri) {
        if (coilFailed && !fallbackAttempted) {
            fallbackAttempted = true
            fallbackBitmap = MediaStoreGalleryLoader.loadThumbnailBitmap(
                context = context,
                uriString = item.uri,
                isVideo = item.isVideo,
                durationMs = item.durationMs,
            )
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (!coilFailed) {
            AsyncImage(
                model = imageRequest,
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                onState = { state ->
                    if (state is AsyncImagePainter.State.Error) {
                        coilFailed = true
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else if (fallbackBitmap != null) {
            Image(
                bitmap = fallbackBitmap!!.asImageBitmap(),
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = if (item.isVideo) Icons.Rounded.VideoFile else Icons.Rounded.PhotoLibrary,
                    contentDescription = item.displayName,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp),
                )
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun GalleryFullScreenViewer(
    items: List<GalleryMediaItem>,
    initialIndex: Int,
    favoriteUris: Set<String>,
    onToggleFavorite: (String, Boolean) -> Unit,
    onShare: (GalleryMediaItem) -> Unit,
    onShowDetails: (GalleryMediaItem) -> Unit,
    onDelete: (GalleryMediaItem) -> Unit,
    onClose: () -> Unit,
) {
    var currentIndex by remember(items.size) { mutableIntStateOf(initialIndex.coerceIn(0, items.lastIndex)) }
    val safeIndex = currentIndex.coerceIn(0, items.lastIndex)
    val current = items[safeIndex]
    val isFav = current.uri in favoriteUris
    val isPlayableMedia = current.isVideo || current.mimeType.startsWith("audio/", true)

    if (isPlayableMedia) {
        // Unified Media3 Player with NO video title/filename in header + full queue navigation
        KazisMediaPlayerScreen(
            request = PlayerLaunchRequest(
                title = current.displayName,
                uri = current.uri,
                mimeType = current.mimeType,
                isLocalFile = true,
                isAudioOnly = current.mimeType.startsWith("audio/", true),
            ),
            onClose = onClose,
            isFavorite = isFav,
            onToggleFavorite = { onToggleFavorite(current.uri, !isFav) },
            onShowInfo = { onShowDetails(current) },
            onShare = { onShare(current) },
            onDelete = { onDelete(current) },
            canSkipPrevious = safeIndex > 0,
            canSkipNext = safeIndex < items.lastIndex,
            onSkipPrevious = { if (safeIndex > 0) currentIndex = safeIndex - 1 },
            onSkipNext = { if (safeIndex < items.lastIndex) currentIndex = safeIndex + 1 },
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        ZoomableImageView(uri = current.uri, contentDescription = current.displayName)

        // Clean Top Overlay Bar — NO filename or title displayed
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xBB000000), Color.Transparent)))
                .padding(horizontal = 4.dp, vertical = 10.dp)
                .align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close", tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { onToggleFavorite(current.uri, !isFav) }) {
                Icon(
                    if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Favorite",
                    tint = if (isFav) Color(0xFFF43F5E) else Color.White,
                )
            }
            IconButton(onClick = { onShowDetails(current) }) {
                Icon(Icons.Rounded.Info, contentDescription = "Details", tint = Color.White)
            }
            IconButton(onClick = { onShare(current) }) {
                Icon(Icons.Rounded.Share, contentDescription = "Share", tint = Color.White)
            }
            IconButton(onClick = { onDelete(current) }) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = Color.White)
            }
        }

        // Prev / Next controls for browsing photos & switching to adjacent videos cleanly
        if (items.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { if (safeIndex > 0) currentIndex = safeIndex - 1 },
                    enabled = safeIndex > 0,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color(0x88000000)),
                ) {
                    Icon(
                        Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous",
                        tint = if (safeIndex > 0) Color.White else Color.White.copy(alpha = 0.35f),
                    )
                }
                IconButton(
                    onClick = { if (safeIndex < items.lastIndex) currentIndex = safeIndex + 1 },
                    enabled = safeIndex < items.lastIndex,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color(0x88000000)),
                ) {
                    Icon(
                        Icons.Rounded.SkipNext,
                        contentDescription = "Next",
                        tint = if (safeIndex < items.lastIndex) Color.White else Color.White.copy(alpha = 0.35f),
                    )
                }
            }
        }
    }
}

@Composable
fun ZoomableImageView(uri: Any, contentDescription: String) {
    var scale by remember(uri) { mutableFloatStateOf(1f) }
    var offset by remember(uri) { mutableStateOf(Offset.Zero) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(uri) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = newScale
                    offset = if (newScale > 1f) offset + pan else Offset.Zero
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = uri,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y,
                ),
        )
    }
}

@Composable
fun InlineVideoPlayer(uri: Uri, modifier: Modifier = Modifier) {
    KazisMedia3InlinePlayer(uri = uri, modifier = modifier)
}

@Composable
private fun MediaDetailsDialog(item: GalleryMediaItem, onDismiss: () -> Unit) {
    val dateFmt = remember { SimpleDateFormat("MMM d, yyyy HH:mm", Locale.US) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Media Details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Name: ${item.displayName}", style = MaterialTheme.typography.bodySmall)
                Text("Type: ${item.mimeType}", style = MaterialTheme.typography.bodySmall)
                if (item.sizeBytes > 0) Text("Size: ${UrlAndFormatUtils.formatBytes(item.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                if (item.width > 0 && item.height > 0) Text("Resolution: ${item.width}×${item.height}", style = MaterialTheme.typography.bodySmall)
                if (item.bucketName.isNotBlank()) Text("Folder: ${item.bucketName}", style = MaterialTheme.typography.bodySmall)
                Text("Added: ${dateFmt.format(Date(item.dateAddedSec * 1000L))}", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
fun TextInputDialog(
    title: String,
    label: String,
    initialValue: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(value) }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
