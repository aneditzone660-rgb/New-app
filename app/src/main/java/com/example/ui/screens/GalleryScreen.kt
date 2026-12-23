package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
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
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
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
    var mediaItems by remember { mutableStateOf<List<GalleryMediaItem>>(emptyList()) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }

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
                mediaItems = MediaStoreGalleryLoader.loadSharedMedia(context, sortMode)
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
            mediaItems = (picked + mediaItems).distinctBy { it.uri }
        }
    }

    LaunchedEffect(hasPermission, sortMode) {
        if (hasPermission) {
            mediaItems = MediaStoreGalleryLoader.loadSharedMedia(context, sortMode)
        }
    }

    val filteredItems = remember(mediaItems, selectedTab, selectedAlbum, albumItems, favoriteUris, searchQuery) {
        val base = when {
            selectedAlbum != null -> {
                val allowed = albumItems.filter { it.albumId == selectedAlbum!!.id }.map { it.mediaUri }.toSet()
                mediaItems.filter { it.uri in allowed }
            }
            selectedTab == 1 -> mediaItems.filter { !it.isVideo }
            selectedTab == 2 -> mediaItems.filter { it.isVideo }
            selectedTab == 4 -> mediaItems.filter { it.uri in favoriteUris }
            else -> mediaItems
        }
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) base else base.filter { it.displayName.lowercase(Locale.ROOT).contains(q) }
    }

    // Full-screen swipe + pinch-zoom image viewer or video player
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
                    mediaItems = mediaItems.filterNot { it.uri in uris }
                    deleteUrisConfirm = null
                    viewerStartIndex = null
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
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (multiSelectMode) "${selectedUris.size} selected" else selectedAlbum?.name ?: "Gallery",
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (!multiSelectMode) {
                    Text(
                        text = "Shared Photos & Videos (Vault isolated)",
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
                        AsyncImage(
                            model = item.uri,
                            contentDescription = item.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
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
                            // Subtle corner toggle button (48dp accessible hit area avoided on tiny tile; multi-select via overflow in viewer or long tap)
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
                mediaItems = mediaItems.filterNot { it.uri in uris }
                selectedUris = emptySet()
                multiSelectMode = false
                deleteUrisConfirm = null
                onShowMessage("Deleted ${uris.size} item(s)")
            },
            onDismiss = { deleteUrisConfirm = null },
        )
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
    val pagerState = rememberPagerState(initialPage = initialIndex, pageCount = { items.size })
    val current = items[pagerState.currentPage]
    val isFav = current.uri in favoriteUris

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val item = items[page]
            if (item.isVideo) {
                InlineVideoPlayer(uri = Uri.parse(item.uri), modifier = Modifier.fillMaxSize())
            } else {
                ZoomableImageView(uri = item.uri, contentDescription = item.displayName)
            }
        }

        // Top overlay bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0x88000000))
                .padding(horizontal = 4.dp, vertical = 8.dp)
                .align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close", tint = Color.White)
            }
            Text(
                text = current.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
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
    }
}

@Composable
fun ZoomableImageView(uri: Any, contentDescription: String) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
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
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    DisposableEffect(uri) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
        }
    }
    AndroidView(
        factory = { ctx ->
            VideoView(ctx).apply {
                val controller = MediaController(ctx)
                controller.setAnchorView(this)
                setMediaController(controller)
                setVideoURI(uri)
                setOnPreparedListener { start() }
                videoViewRef = this
            }
        },
        modifier = modifier,
    )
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
