package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.example.data.db.SavedFolderEntity
import com.example.ui.components.ConfirmDeleteDialog
import com.example.ui.components.KazisBadgePill
import com.example.ui.components.KazisEmptyState
import com.example.util.UrlAndFormatUtils
import java.util.Locale

private enum class FileSort(val label: String) {
    NAME("Name"),
    SIZE("Size"),
    DATE("Date"),
}

private data class SafEntry(
    val uri: Uri,
    val name: String,
    val isDirectory: Boolean,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModified: Long,
)

@Composable
fun FileManagerScreen(
    savedFolders: List<SavedFolderEntity>,
    defaultTreeUri: String,
    onAddSavedFolder: (treeUri: String, displayName: String) -> Unit,
    onRemoveSavedFolder: (String) -> Unit,
    onSetDefaultDownloadFolder: (String) -> Unit,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var currentStack by remember { mutableStateOf<List<Pair<Uri, String>>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(FileSort.NAME) }
    var showSortMenu by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }

    var renameTarget by remember { mutableStateOf<SafEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<SafEntry?>(null) }

    val treePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            val doc = DocumentFile.fromTreeUri(context, uri)
            val name = doc?.name?.ifBlank { "Selected Folder" } ?: "Selected Folder"
            onAddSavedFolder(uri.toString(), name)
            currentStack = listOf(uri to name)
            onShowMessage("Added folder: $name")
        }
    }

    val openDocPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: "*/*"
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { context.startActivity(viewIntent) }
                .onFailure { onShowMessage("No app available to open this file.") }
        }
    }

    BackHandler {
        if (currentStack.isNotEmpty()) {
            currentStack = currentStack.dropLast(1)
        } else {
            onBack()
        }
    }

    val currentFolder = currentStack.lastOrNull()

    val entries = remember(currentFolder, sortMode, searchQuery, refreshTick) {
        if (currentFolder == null) emptyList()
        else {
            val doc = if (currentStack.size == 1) {
                DocumentFile.fromTreeUri(context, currentFolder.first)
            } else {
                DocumentFile.fromSingleUri(context, currentFolder.first)
                    ?.let { if (it.isDirectory) it else DocumentFile.fromTreeUri(context, currentFolder.first) }
            }
            val raw = doc?.listFiles().orEmpty()
                .filterNot { (it.name ?: "").endsWith(".kvlt", ignoreCase = true) }
                .map { f ->
                    SafEntry(
                        uri = f.uri,
                        name = f.name ?: "Unnamed",
                        isDirectory = f.isDirectory,
                        mimeType = f.type ?: "application/octet-stream",
                        sizeBytes = f.length(),
                        lastModified = f.lastModified(),
                    )
                }
            val q = searchQuery.trim().lowercase(Locale.ROOT)
            val filtered = if (q.isEmpty()) raw else raw.filter { it.name.lowercase(Locale.ROOT).contains(q) }
            when (sortMode) {
                FileSort.NAME -> filtered.sortedWith(compareByDescending<SafEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
                FileSort.SIZE -> filtered.sortedWith(compareByDescending<SafEntry> { it.isDirectory }.thenByDescending { it.sizeBytes })
                FileSort.DATE -> filtered.sortedWith(compareByDescending<SafEntry> { it.isDirectory }.thenByDescending { it.lastModified })
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = {
                if (currentStack.isNotEmpty()) currentStack = currentStack.dropLast(1)
                else onBack()
            }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(currentFolder?.second ?: "File Manager", style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (currentFolder == null) "Scoped Storage • Private Store hidden" else "${entries.size} item(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (currentFolder != null) {
                IconButton(onClick = { showSearch = !showSearch }) {
                    Icon(Icons.Rounded.Search, contentDescription = "Search files")
                }
                IconButton(onClick = { showSortMenu = true }) {
                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort files")
                }
                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                    FileSort.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(if (mode == sortMode) "✓ ${mode.label}" else mode.label) },
                            onClick = {
                                showSortMenu = false
                                sortMode = mode
                            },
                        )
                    }
                }
            }
        }

        if (showSearch && currentFolder != null) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search folder…") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        if (currentFolder == null) {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { treePicker.launch(null) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("fm_add_folder_button"),
                        ) {
                            Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Grant Folder")
                        }
                        OutlinedButton(
                            onClick = { openDocPicker.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("fm_open_file_button"),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open File")
                        }
                    }
                }

                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Scoped Storage & Privacy", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Text(
                                "Uses Android Storage Access Framework (no MANAGE_EXTERNAL_STORAGE). Grant access to Downloads, Movies, Music, Documents, or any custom folder. Private Store encrypted files are never shown here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                item {
                    Text("Quick Shortcuts", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QuickFolderChip("Downloads", Icons.Rounded.Download, { treePicker.launch(null) }, Modifier.weight(1f))
                        QuickFolderChip("Movies", Icons.Rounded.Movie, { treePicker.launch(null) }, Modifier.weight(1f))
                        QuickFolderChip("Music", Icons.Rounded.MusicNote, { treePicker.launch(null) }, Modifier.weight(1f))
                        QuickFolderChip("Docs", Icons.Rounded.Description, { treePicker.launch(null) }, Modifier.weight(1f))
                    }
                }

                item {
                    Text("Authorized Folders (${savedFolders.size})", style = MaterialTheme.typography.titleMedium)
                }

                if (savedFolders.isEmpty()) {
                    item {
                        KazisEmptyState(
                            icon = Icons.Rounded.Folder,
                            title = "No folders granted yet",
                            body = "Tap \"Grant Folder\" above to browse Downloads, Movies, Music, or set a custom default download destination.",
                        )
                    }
                } else {
                    items(savedFolders, key = { it.treeUri }) { folder ->
                        val isDefault = folder.treeUri == defaultTreeUri
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable { currentStack = listOf(Uri.parse(folder.treeUri) to folder.displayName) },
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(folder.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (isDefault) KazisBadgePill("Default")
                                    }
                                    Text(
                                        if (isDefault) "Active download destination" else "Tap to browse",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = {
                                    onSetDefaultDownloadFolder(folder.treeUri)
                                    onShowMessage("Default download folder set to ${folder.displayName}")
                                }) {
                                    Icon(Icons.Rounded.Download, contentDescription = "Use as download destination")
                                }
                                IconButton(onClick = { onRemoveSavedFolder(folder.treeUri) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove shortcut")
                                }
                            }
                        }
                    }
                }
            }
        } else if (entries.isEmpty()) {
            KazisEmptyState(
                icon = Icons.Rounded.FolderOpen,
                title = "Folder is empty",
                body = "No accessible files found in this folder.",
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(entries, key = { it.uri.toString() }) { entry ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable {
                                if (entry.isDirectory) {
                                    currentStack = currentStack + (entry.uri to entry.name)
                                } else {
                                    val openIntent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(entry.uri, entry.mimeType)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching { context.startActivity(openIntent) }
                                        .onFailure { onShowMessage("No app available to open this file.") }
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.InsertDriveFile,
                                contentDescription = null,
                                tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (!entry.isDirectory) {
                                    Text(UrlAndFormatUtils.formatBytes(entry.sizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (!entry.isDirectory) {
                                IconButton(onClick = {
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = entry.mimeType
                                        putExtra(Intent.EXTRA_STREAM, entry.uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching { context.startActivity(Intent.createChooser(share, "Share")) }
                                }) {
                                    Icon(Icons.Rounded.Share, contentDescription = "Share")
                                }
                            }
                            IconButton(onClick = { renameTarget = entry }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Rename")
                            }
                            IconButton(onClick = { deleteTarget = entry }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete")
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        TextInputDialog(
            title = "Rename",
            label = "New name",
            initialValue = target.name,
            confirmLabel = "Rename",
            onConfirm = { newName ->
                if (newName.isNotBlank()) {
                    val ok = runCatching {
                        DocumentsContract.renameDocument(context.contentResolver, target.uri, newName.trim()) != null
                    }.getOrDefault(false)
                    onShowMessage(if (ok) "Renamed" else "This storage provider does not allow renaming.")
                    refreshTick++
                }
                renameTarget = null
            },
            onDismiss = { renameTarget = null },
        )
    }

    deleteTarget?.let { target ->
        ConfirmDeleteDialog(
            title = "Delete \"${target.name}\"?",
            message = "This permanently deletes the selected item from storage.",
            onConfirm = {
                val ok = runCatching {
                    DocumentsContract.deleteDocument(context.contentResolver, target.uri)
                }.getOrDefault(false)
                onShowMessage(if (ok) "Deleted" else "Could not delete item.")
                refreshTick++
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
        )
    }
}

@Composable
private fun QuickFolderChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}
