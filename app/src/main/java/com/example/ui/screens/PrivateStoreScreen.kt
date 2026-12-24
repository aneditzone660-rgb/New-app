package com.example.ui.screens

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Outbox
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.data.db.VaultCategory
import com.example.data.db.VaultItemEntity
import com.example.ui.VaultImportState
import com.example.ui.components.ConfirmDeleteDialog
import com.example.ui.components.KazisBadgePill
import com.example.ui.components.KazisEmptyState
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.RoseError
import com.example.util.UrlAndFormatUtils
import com.example.vault.PinVerifyResult
import com.example.vault.VaultCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private val VAULT_TABS = listOf("All Files", "Photos", "Videos", "Audio", "Documents")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivateStoreScreen(
    vaultCrypto: VaultCryptoManager,
    items: List<VaultItemEntity>,
    isUnlocked: Boolean,
    importState: VaultImportState,
    biometricEnabled: Boolean,
    onUnlockSuccess: () -> Unit,
    onLockVault: () -> Unit,
    onBeforeSystemPicker: () -> Unit,
    onImportFiles: (List<Uri>, Boolean) -> Unit,
    onImportFolder: (Uri, Boolean) -> Unit,
    onCancelImport: () -> Unit,
    onDismissImportSummary: () -> Unit,
    onConfirmDeleteMoveOriginals: () -> Unit,
    onSystemDeleteResult: (Boolean) -> Unit = {},
    onKeepMoveOriginals: () -> Unit,
    onExportUri: (VaultItemEntity, Uri) -> Unit,
    onRenameItem: (Long, String) -> Unit,
    onDeleteItem: (VaultItemEntity) -> Unit,
    onUserActivity: () -> Unit,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()

    if (!isUnlocked) {
        VaultLockedView(
            vaultCrypto = vaultCrypto,
            biometricEnabled = biometricEnabled,
            onUnlocked = onUnlockSuccess,
            onBack = onBack,
            modifier = modifier,
        )
        return
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showImportOptions by remember { mutableStateOf(false) }
    var pendingMoveMode by remember { mutableStateOf(false) }

    var previewItem by remember { mutableStateOf<VaultItemEntity?>(null) }
    var previewDecryptedFile by remember { mutableStateOf<File?>(null) }
    var renameTarget by remember { mutableStateOf<VaultItemEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<VaultItemEntity?>(null) }
    var exportWarningTarget by remember { mutableStateOf<VaultItemEntity?>(null) }
    var exportPendingItem by remember { mutableStateOf<VaultItemEntity?>(null) }

    // In-memory decrypted thumbnails cache — strictly cleared whenever Private Store locks or closes
    val thumbnailCache = remember { mutableStateMapOf<Long, Bitmap?>() }
    DisposableEffect(Unit) {
        onDispose {
            thumbnailCache.clear()
        }
    }

    val multiFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { vaultCrypto.tryPersistReadPermission(it) }
            onUserActivity()
            onImportFiles(uris, pendingMoveMode)
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            vaultCrypto.tryPersistReadPermission(treeUri)
            onUserActivity()
            onImportFolder(treeUri, pendingMoveMode)
        }
    }

    val systemDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        onSystemDeleteResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(importState.pendingSystemDeleteSender) {
        val sender = importState.pendingSystemDeleteSender ?: return@LaunchedEffect
        runCatching {
            systemDeleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }.onFailure {
            onSystemDeleteResult(false)
        }
    }

    val exportPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { destUri ->
        val item = exportPendingItem
        exportPendingItem = null
        if (destUri != null && item != null) {
            onExportUri(item, destUri)
        }
    }

    fun launchMultiFileImport(moveMode: Boolean) {
        pendingMoveMode = moveMode
        showImportOptions = false
        onBeforeSystemPicker()
        multiFilePicker.launch(arrayOf("*/*"))
    }

    fun launchFolderImport(moveMode: Boolean) {
        pendingMoveMode = moveMode
        showImportOptions = false
        onBeforeSystemPicker()
        folderPicker.launch(null)
    }

    // In-vault preview viewer (decrypts strictly to cacheDir/vault_view_tmp/ and wipes on close)
    if (previewItem != null && previewDecryptedFile != null) {
        val currentItem = previewItem!!
        val file = previewDecryptedFile!!
        val isPlayableMedia = currentItem.categoryEnum == VaultCategory.VIDEO || currentItem.categoryEnum == VaultCategory.AUDIO
        val closePreview = {
            runCatching { file.delete() }
            vaultCrypto.wipeTempViewCache()
            previewItem = null
            previewDecryptedFile = null
        }

        if (isPlayableMedia) {
            // Reuse unified Media3/ExoPlayer KazisMediaPlayerScreen with full controls & no title/filename in header
            val mediaQueue = remember(items, currentItem.categoryEnum) {
                items.filter { it.categoryEnum == currentItem.categoryEnum }
            }
            val queueIdx = mediaQueue.indexOfFirst { it.id == currentItem.id }
            val hasPrev = queueIdx > 0
            val hasNext = queueIdx >= 0 && queueIdx < mediaQueue.lastIndex

            fun switchToQueueItem(target: VaultItemEntity) {
                onUserActivity()
                scope.launch {
                    val oldFile = file
                    vaultCrypto.decryptToTempPreview(target)
                        .onSuccess { decrypted ->
                            previewItem = target
                            previewDecryptedFile = decrypted
                            runCatching { oldFile.delete() }
                        }
                        .onFailure { onShowMessage(it.message ?: "Could not decrypt file") }
                }
            }

            DisposableEffect(file) {
                onDispose {
                    runCatching { file.delete() }
                    vaultCrypto.wipeTempViewCache()
                }
            }

            KazisMediaPlayerScreen(
                request = PlayerLaunchRequest(
                    title = "", // Never display private filename in player header
                    uri = Uri.fromFile(file).toString(),
                    mimeType = currentItem.mimeType,
                    isLocalFile = true,
                    isAudioOnly = currentItem.categoryEnum == VaultCategory.AUDIO,
                    downloadOptionAvailable = false,
                    sourceLabel = "Private Store",
                ),
                onClose = closePreview,
                onDelete = {
                    closePreview()
                    deleteTarget = currentItem
                },
                canSkipPrevious = hasPrev,
                canSkipNext = hasNext,
                onSkipPrevious = if (hasPrev) {
                    { switchToQueueItem(mediaQueue[queueIdx - 1]) }
                } else null,
                onSkipNext = if (hasNext) {
                    { switchToQueueItem(mediaQueue[queueIdx + 1]) }
                } else null,
                allowExternalOpenFallback = false,
            )
            return
        }

        BackHandler(onBack = closePreview)
        DisposableEffect(file) {
            onDispose {
                runCatching { file.delete() }
                vaultCrypto.wipeTempViewCache()
            }
        }
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            when (currentItem.categoryEnum) {
                VaultCategory.PHOTO -> ZoomableImageView(uri = file, contentDescription = currentItem.displayName)
                else -> {
                    if (currentItem.originalExtension.equals("pdf", ignoreCase = true) ||
                        currentItem.mimeType.equals("application/pdf", ignoreCase = true)
                    ) {
                        VaultPdfPreview(file = file, modifier = Modifier.fillMaxSize())
                    } else {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(Icons.Rounded.Description, contentDescription = null, tint = Color.White, modifier = Modifier.size(64.dp))
                            Spacer(Modifier.height(12.dp))
                            Text(currentItem.displayName, style = MaterialTheme.typography.titleLarge, color = Color.White)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Encrypted document (${UrlAndFormatUtils.formatBytes(currentItem.sizeBytes)}). Use Export to open it in an external document viewer.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFCBC6DE),
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x99000000))
                    .padding(horizontal = 4.dp, vertical = 8.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = closePreview) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close preview", tint = Color.White)
                }
                Text(
                    text = currentItem.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                KazisBadgePill(text = "AES-GCM", containerColor = EmeraldContainer, contentColor = EmeraldSuccess)
                Spacer(Modifier.width(8.dp))
            }
        }
        return
    }

    val filtered = remember(items, selectedTab, searchQuery) {
        val byCat = when (selectedTab) {
            1 -> items.filter { it.categoryEnum == VaultCategory.PHOTO }
            2 -> items.filter { it.categoryEnum == VaultCategory.VIDEO }
            3 -> items.filter { it.categoryEnum == VaultCategory.AUDIO }
            // Include OTHER under Documents so no encrypted file is ever hidden
            4 -> items.filter { it.categoryEnum == VaultCategory.DOCUMENT || it.categoryEnum == VaultCategory.OTHER }
            else -> items
        }
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) byCat else byCat.filter { it.displayName.lowercase(Locale.ROOT).contains(q) }
    }

    val countsByTab = remember(items) {
        listOf(
            items.size,
            items.count { it.categoryEnum == VaultCategory.PHOTO },
            items.count { it.categoryEnum == VaultCategory.VIDEO },
            items.count { it.categoryEnum == VaultCategory.AUDIO },
            items.count { it.categoryEnum == VaultCategory.DOCUMENT || it.categoryEnum == VaultCategory.OTHER },
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            com.example.ui.components.KazisBrandLogo(
                size = 32.dp,
                cornerRadius = 8.dp,
                modifier = Modifier.padding(end = 10.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("Private Store", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${items.size} encrypted file(s) • Isolated from Gallery",
                    style = MaterialTheme.typography.bodySmall,
                    color = EmeraldSuccess,
                    modifier = Modifier.testTag("vault_file_count"),
                )
            }
            IconButton(onClick = { showSearch = !showSearch }) {
                Icon(Icons.Rounded.Search, contentDescription = "Search vault")
            }
            IconButton(
                onClick = { showImportOptions = true },
                modifier = Modifier.testTag("vault_add_files_button"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add encrypted files", tint = MaterialTheme.colorScheme.primary)
            }
            IconButton(
                onClick = onLockVault,
                modifier = Modifier.testTag("vault_lock_button"),
            ) {
                Icon(Icons.Rounded.Lock, contentDescription = "Lock vault")
            }
        }

        if (showSearch) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search Private Store…") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        PrimaryScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
            VAULT_TABS.forEachIndexed { idx, label ->
                val count = countsByTab.getOrElse(idx) { 0 }
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(if (count > 0) "$label ($count)" else label) },
                )
            }
        }

        // Real-time progress card (with file count, succeeded/failed counters, and cancel button)
        if (importState.isImporting) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("vault_import_progress"),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (importState.totalCount > 0) {
                                    "Encrypting ${importState.currentIndex}/${importState.totalCount} (${importState.currentPercent}%)"
                                } else {
                                    "Preparing files…"
                                },
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                text = importState.currentFileName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = onCancelImport) {
                            Text("Cancel")
                        }
                    }
                    LinearProgressIndicator(
                        progress = {
                            if (importState.totalCount > 0) {
                                ((importState.currentIndex - 1) + (importState.currentPercent / 100f)) / importState.totalCount.toFloat()
                            } else 0f
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "${importState.succeededCount} saved • ${importState.failedCount} failed",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (!importState.finishedSummary.isNullOrBlank()) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = if (importState.failedCount > 0) MaterialTheme.colorScheme.errorContainer
                else EmeraldContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = importState.finishedSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (importState.failedCount > 0) MaterialTheme.colorScheme.onErrorContainer else EmeraldSuccess,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismissImportSummary) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss summary", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            KazisEmptyState(
                icon = Icons.Rounded.Security,
                title = if (items.isEmpty()) "Private Store is empty" else "No files in this category",
                body = "Tap + to Copy or Move photos, videos, audio, PDFs, or folders. Files are AES-256-GCM encrypted in app-private storage and never indexed by MediaStore.",
                actionLabel = "Add Files",
                onAction = { showImportOptions = true },
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(filtered, key = { it.id }) { item ->
                    VaultItemRow(
                        item = item,
                        vaultCrypto = vaultCrypto,
                        cachedThumb = thumbnailCache[item.id],
                        thumbLoaded = thumbnailCache.containsKey(item.id),
                        onThumbLoaded = { bmp -> thumbnailCache[item.id] = bmp },
                        onOpen = {
                            onUserActivity()
                            scope.launch {
                                vaultCrypto.decryptToTempPreview(item)
                                    .onSuccess { decrypted ->
                                        previewItem = item
                                        previewDecryptedFile = decrypted
                                    }
                                    .onFailure { onShowMessage(it.message ?: "Could not decrypt file") }
                            }
                        },
                        onRename = { renameTarget = item },
                        onExport = { exportWarningTarget = item },
                        onDelete = { deleteTarget = item },
                    )
                }
            }
        }
    }

    // Copy vs Move & Files vs Folder Import Sheet
    if (showImportOptions) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showImportOptions = false },
            sheetState = sheetState,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Add to Private Store", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Choose Copy to keep originals or Move to delete originals only after verified encryption & confirmation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                ImportOptionRow(
                    icon = Icons.Rounded.ContentCopy,
                    title = "Copy Files to Private Store",
                    subtitle = "Select one or multiple photos, videos, audio, or PDFs. Originals stay untouched.",
                    onClick = { launchMultiFileImport(moveMode = false) },
                    testTag = "vault_copy_files_option",
                )
                ImportOptionRow(
                    icon = Icons.Rounded.CreateNewFolder,
                    title = "Copy Folder to Private Store",
                    subtitle = "Import readable files from a chosen folder. Originals stay untouched.",
                    onClick = { launchFolderImport(moveMode = false) },
                    testTag = "vault_copy_folder_option",
                )
                ImportOptionRow(
                    icon = Icons.Rounded.DriveFileMove,
                    title = "Move Files to Private Store",
                    subtitle = "Encrypts & verifies first, then asks confirmation before deleting originals.",
                    accent = RoseError,
                    onClick = { launchMultiFileImport(moveMode = true) },
                    testTag = "vault_move_files_option",
                )
                ImportOptionRow(
                    icon = Icons.Rounded.DriveFileMove,
                    title = "Move Folder to Private Store",
                    subtitle = "Encrypts folder contents first, then asks confirmation before deleting originals.",
                    accent = RoseError,
                    onClick = { launchFolderImport(moveMode = true) },
                    testTag = "vault_move_folder_option",
                )
            }
        }
    }

    // Explicit Keep / Delete Original prompt (NEVER auto-delete original user files)
    if (importState.pendingDeleteUris.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = onKeepMoveOriginals,
            icon = { Icon(Icons.Rounded.Security, contentDescription = null, tint = EmeraldSuccess) },
            title = { Text("Delete Original File(s)?") },
            text = {
                Text(
                    "${importState.pendingDeleteUris.size} file(s) were encrypted, verified with AES-256-GCM, and saved in Private Store. Do you want to delete the original copies or keep them?",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = onConfirmDeleteMoveOriginals,
                    modifier = Modifier.testTag("vault_confirm_delete_originals"),
                ) {
                    Text("Delete Originals", color = RoseError)
                }
            },
            dismissButton = {
                TextButton(onClick = onKeepMoveOriginals) {
                    Text("Keep Originals")
                }
            },
        )
    }

    // Explicit unencrypted export warning
    exportWarningTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { exportWarningTarget = null },
            icon = { Icon(Icons.Rounded.LockOpen, contentDescription = null, tint = RoseError) },
            title = { Text("Export Unencrypted Copy?") },
            text = {
                Text(
                    "The exported copy of \"${item.displayName}\" will be saved to a public location you choose and will NO LONGER be protected by Private Store encryption.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    exportPendingItem = item
                    exportWarningTarget = null
                    onBeforeSystemPicker()
                    exportPicker.launch(item.displayName)
                }) {
                    Text("Choose Destination")
                }
            },
            dismissButton = {
                TextButton(onClick = { exportWarningTarget = null }) { Text("Cancel") }
            },
        )
    }

    renameTarget?.let { target ->
        TextInputDialog(
            title = "Rename Vault File",
            label = "Display name",
            initialValue = target.displayName,
            confirmLabel = "Save",
            onConfirm = {
                if (it.isNotBlank()) onRenameItem(target.id, it)
                renameTarget = null
            },
            onDismiss = { renameTarget = null },
        )
    }

    deleteTarget?.let { item ->
        ConfirmDeleteDialog(
            title = "Delete Encrypted File?",
            message = "Permanently delete \"${item.displayName}\" from Private Store? This cannot be undone.",
            onConfirm = {
                onDeleteItem(item)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
        )
    }
}

@Composable
private fun ImportOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    accent: Color = MaterialTheme.colorScheme.primary,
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
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = accent)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun VaultItemRow(
    item: VaultItemEntity,
    vaultCrypto: VaultCryptoManager,
    cachedThumb: Bitmap?,
    thumbLoaded: Boolean,
    onThumbLoaded: (Bitmap?) -> Unit,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val needsThumb = item.categoryEnum == VaultCategory.PHOTO || item.categoryEnum == VaultCategory.VIDEO
    LaunchedEffect(item.id, item.encryptedFileName) {
        if (needsThumb && !thumbLoaded) {
            onThumbLoaded(vaultCrypto.decryptThumbnailBitmap(item))
        }
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (cachedThumb != null) {
                    Image(
                        bitmap = cachedThumb.asImageBitmap(),
                        contentDescription = item.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (item.categoryEnum == VaultCategory.VIDEO) {
                        Icon(
                            Icons.Rounded.PlayCircle,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else {
                    Icon(
                        imageVector = when (item.categoryEnum) {
                            VaultCategory.PHOTO -> Icons.Rounded.Image
                            VaultCategory.VIDEO -> Icons.Rounded.VideoFile
                            VaultCategory.AUDIO -> Icons.Rounded.AudioFile
                            VaultCategory.DOCUMENT -> Icons.Rounded.Description
                            VaultCategory.OTHER -> Icons.Rounded.InsertDriveFile
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(item.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${item.categoryEnum.label} • ${UrlAndFormatUtils.formatBytes(item.sizeBytes)} • Encrypted",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onRename) {
                Icon(Icons.Rounded.Edit, contentDescription = "Rename")
            }
            IconButton(onClick = onExport) {
                Icon(Icons.Rounded.Outbox, contentDescription = "Export")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = RoseError)
            }
        }
    }
}

@Composable
private fun VaultLockedView(
    vaultCrypto: VaultCryptoManager,
    biometricEnabled: Boolean,
    onUnlocked: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isConfigured = remember { mutableStateOf(vaultCrypto.isPinConfigured()) }
    var pinInput by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var lockoutSec by remember { mutableStateOf(vaultCrypto.getLockoutRemainingSeconds()) }

    LaunchedEffect(lockoutSec) {
        if (lockoutSec > 0L) {
            delay(1000L)
            lockoutSec = vaultCrypto.getLockoutRemainingSeconds()
        }
    }

    val canUseBiometric = remember(biometricEnabled) {
        biometricEnabled &&
            BiometricManager.from(context)
                .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    fun triggerBiometric() {
        val activity = context as? FragmentActivity ?: return
        val executor = ContextCompat.getMainExecutor(context)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onUnlocked()
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                    ) {
                        errorMsg = errString.toString()
                    }
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Private Store")
            .setSubtitle("Verify your identity to open encrypted files")
            .setNegativeButtonText("Use PIN")
            .build()
        prompt.authenticate(info)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
        }
        Spacer(Modifier.weight(1f))

        Box(
            modifier = Modifier.size(88.dp),
            contentAlignment = Alignment.Center,
        ) {
            com.example.ui.components.KazisBrandLogo(size = 82.dp, cornerRadius = 22.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = "Locked vault",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = if (isConfigured.value) "Private Store Locked" else "Set Up Private Store",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (isConfigured.value) {
                "AES-256-GCM encrypted vault. Enter your PIN to unlock."
            } else {
                "Create a PIN (4+ digits/characters). Stored strictly as a salted PBKDF2 hash — never plain text."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(24.dp))

        OutlinedTextField(
            value = pinInput,
            onValueChange = { if (it.length <= 24) pinInput = it; errorMsg = null },
            label = { Text(if (isConfigured.value) "Enter Vault PIN" else "Create PIN") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("vault_pin_input"),
        )

        if (!isConfigured.value) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = confirmPin,
                onValueChange = { if (it.length <= 24) confirmPin = it; errorMsg = null },
                label = { Text("Confirm PIN") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (lockoutSec > 0L) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Too many failed attempts. Try again in ${lockoutSec}s.",
                style = MaterialTheme.typography.bodySmall,
                color = RoseError,
            )
        } else if (errorMsg != null) {
            Spacer(Modifier.height(8.dp))
            Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = RoseError)
        }

        Spacer(Modifier.height(18.dp))

        Button(
            onClick = {
                if (!isConfigured.value) {
                    when {
                        pinInput.length < 4 -> errorMsg = "PIN must be at least 4 characters."
                        pinInput != confirmPin -> errorMsg = "PINs do not match."
                        else -> {
                            vaultCrypto.setupOrChangePin(pinInput)
                            isConfigured.value = true
                            pinInput = ""
                            confirmPin = ""
                            onUnlocked()
                        }
                    }
                } else {
                    when (val res = vaultCrypto.verifyPin(pinInput)) {
                        PinVerifyResult.Success -> {
                            pinInput = ""
                            onUnlocked()
                        }
                        is PinVerifyResult.Invalid -> {
                            pinInput = ""
                            errorMsg = "Incorrect PIN (${res.attemptsRemaining} attempt(s) left before cooldown)."
                        }
                        is PinVerifyResult.LockedOut -> {
                            pinInput = ""
                            lockoutSec = res.remainingSeconds
                        }
                    }
                }
            },
            enabled = lockoutSec == 0L && pinInput.isNotEmpty(),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("vault_unlock_button"),
        ) {
            Text(if (isConfigured.value) "Unlock Vault" else "Create & Unlock")
        }

        if (isConfigured.value && canUseBiometric) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = ::triggerBiometric,
                enabled = lockoutSec == 0L,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Unlock with Biometrics")
            }
        }

        Spacer(Modifier.weight(1f))
        Text(
            text = "Private Store protects against ordinary access by other apps and MediaStore indexing. It does not guarantee protection against rooted devices or compromised operating systems.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun VaultPdfPreview(
    file: File,
    modifier: Modifier = Modifier,
) {
    var pageIndex by remember(file) { mutableIntStateOf(0) }
    var pageCount by remember(file) { mutableIntStateOf(0) }
    var renderedBitmap by remember(file) { mutableStateOf<Bitmap?>(null) }
    var renderError by remember(file) { mutableStateOf<String?>(null) }
    var isRendering by remember(file) { mutableStateOf(true) }

    val rendererHolder = remember(file) {
        runCatching {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(pfd)
            pageCount = renderer.pageCount
            pfd to renderer
        }.onFailure { err ->
            renderError = if (err is SecurityException) {
                "Password-protected PDF cannot be previewed in-app. Use Export to open it."
            } else {
                "Could not render PDF preview. The file may be corrupted or unsupported."
            }
            isRendering = false
        }.getOrNull()
    }

    DisposableEffect(file, rendererHolder) {
        onDispose {
            renderedBitmap?.let { if (!it.isRecycled) it.recycle() }
            renderedBitmap = null
            rendererHolder?.let { (pfd, renderer) ->
                runCatching { renderer.close() }
                runCatching { pfd.close() }
            }
        }
    }

    LaunchedEffect(file, rendererHolder, pageIndex) {
        val holder = rendererHolder ?: return@LaunchedEffect
        val (_, renderer) = holder
        if (renderer.pageCount <= 0) {
            renderError = "This PDF contains no pages."
            isRendering = false
            return@LaunchedEffect
        }
        isRendering = true
        val result = withContext(Dispatchers.IO) {
            runCatching {
                renderer.openPage(pageIndex.coerceIn(0, renderer.pageCount - 1)).use { page ->
                    val maxDim = 1600
                    val scale = minOf(maxDim.toFloat() / page.width.coerceAtLeast(1), maxDim.toFloat() / page.height.coerceAtLeast(1), 2.5f)
                    val width = (page.width * scale).toInt().coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    Canvas(bitmap).drawColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        }
        result.onSuccess { newBitmap ->
            val old = renderedBitmap
            renderedBitmap = newBitmap
            if (old != null && old !== newBitmap && !old.isRecycled) {
                old.recycle()
            }
            renderError = null
        }.onFailure {
            renderError = "Could not render page ${pageIndex + 1}."
        }
        isRendering = false
    }

    Box(
        modifier = modifier
            .background(Color(0xFF14121D))
            .padding(top = 64.dp, bottom = 24.dp, start = 12.dp, end = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            renderError != null -> {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Rounded.Description, contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = renderError!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFCBC6DE),
                    )
                }
            }
            isRendering && renderedBitmap == null -> {
                CircularProgressIndicator(color = Color.White)
            }
            renderedBitmap != null -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = renderedBitmap!!.asImageBitmap(),
                            contentDescription = "PDF page ${pageIndex + 1} of $pageCount",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (isRendering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (pageCount > 1) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            color = Color(0xCC1E1A2E),
                            shape = RoundedCornerShape(24.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                IconButton(
                                    onClick = { if (pageIndex > 0) pageIndex-- },
                                    enabled = pageIndex > 0,
                                    modifier = Modifier.testTag("vault_pdf_prev_page"),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                        contentDescription = "Previous page",
                                        tint = if (pageIndex > 0) Color.White else Color(0xFF6B6580),
                                    )
                                }
                                Text(
                                    text = "Page ${pageIndex + 1} / $pageCount",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                )
                                IconButton(
                                    onClick = { if (pageIndex < pageCount - 1) pageIndex++ },
                                    enabled = pageIndex < pageCount - 1,
                                    modifier = Modifier.testTag("vault_pdf_next_page"),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = "Next page",
                                        tint = if (pageIndex < pageCount - 1) Color.White else Color(0xFF6B6580),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

