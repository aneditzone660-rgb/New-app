package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.db.DownloadLocation
import com.example.model.DetectedMedia
import com.example.model.ExtractionResult
import com.example.model.MediaFormatOption
import com.example.model.MediaKind
import com.example.ui.components.DrmLockNotice
import com.example.ui.components.KazisBadgePill
import com.example.ui.components.KazisEmptyState
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberPaused
import com.example.ui.theme.CyanContainer
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.util.UrlAndFormatUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetectionResultsSheet(
    isAnalyzing: Boolean,
    extractionResult: ExtractionResult?,
    detectedForCurrentTab: List<DetectedMedia>,
    onRescan: () -> Unit,
    onSelectMedia: (DetectedMedia) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val candidates = remember(extractionResult, detectedForCurrentTab) {
        val fromResult = extractionResult?.candidates.orEmpty()
        val combined = LinkedHashMap<String, DetectedMedia>()
        fromResult.forEach { combined[UrlAndFormatUtils.normalizeDedupeKey(it.primaryUrl)] = it }
        detectedForCurrentTab.forEach {
            val k = UrlAndFormatUtils.normalizeDedupeKey(it.primaryUrl)
            if (!combined.containsKey(k)) combined[k] = it
        }
        combined.values.toList()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Detected Media",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (isAnalyzing) "Inspecting webpage & streams…" else "${candidates.size} item(s) found",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(
                    onClick = onRescan,
                    enabled = !isAnalyzing,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("detection_rescan_button"),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Rescan")
                }
            }

            Spacer(Modifier.height(14.dp))

            if (isAnalyzing) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Checking HTML5 elements, playlists & metadata…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (candidates.isEmpty()) {
                KazisEmptyState(
                    icon = Icons.Rounded.Radar,
                    title = "No downloadable media found",
                    body = extractionResult?.statusMessage
                        ?: "Start playing the video on the webpage, then tap Rescan.",
                )
                if (extractionResult?.needsBackendHint == true) {
                    Surface(
                        color = AmberContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                "Optional Self-Hosted Extractor",
                                style = MaterialTheme.typography.titleSmall,
                                color = AmberPaused,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Platforms with dynamic signatures require a self-hosted yt-dlp backend (included in /backend). Configure it in Settings with no paid API key.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = {
                                onDismiss()
                                onOpenSettings()
                            }) {
                                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open Settings")
                            }
                        }
                    }
                }
            } else {
                if (extractionResult?.statusMessage?.isNotBlank() == true) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                extractionResult.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(candidates, key = { it.id }) { media ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable { onSelectMedia(media) }
                                .testTag("detected_media_item"),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (media.thumbnailUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = media.thumbnailUrl,
                                            contentDescription = media.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.matchParentSize(),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = when {
                                                media.isDrmProtected -> Icons.Rounded.Lock
                                                media.kind == MediaKind.AUDIO -> Icons.Rounded.AudioFile
                                                else -> Icons.Rounded.VideoFile
                                            },
                                            contentDescription = null,
                                            tint = if (media.isDrmProtected) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(28.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = media.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        KazisBadgePill(
                                            text = media.kind.label,
                                            containerColor = if (media.isDrmProtected) {
                                                MaterialTheme.colorScheme.errorContainer
                                            } else {
                                                MaterialTheme.colorScheme.primaryContainer
                                            },
                                            contentColor = if (media.isDrmProtected) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            },
                                        )
                                        KazisBadgePill(
                                            text = "${media.formats.size} format(s)",
                                            containerColor = CyanContainer,
                                            contentColor = CyanPulse,
                                        )
                                        UrlAndFormatUtils.formatDuration(media.durationSeconds)?.let { dur ->
                                            KazisBadgePill(
                                                text = dur,
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                Icon(
                                    Icons.Rounded.Download,
                                    contentDescription = "Choose format",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormatSelectionSheet(
    media: DetectedMedia,
    defaultLocation: DownloadLocation,
    defaultTreeUri: String = "",
    onStartDownload: (MediaFormatOption, String, DownloadLocation) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialFormat = remember(media) {
        media.formats.firstOrNull { !it.isDrmProtected && !it.requiresMuxing } ?: media.formats.firstOrNull()
    }
    var selectedFormat by remember(media) { mutableStateOf(initialFormat) }
    var fileName by remember(media) {
        mutableStateOf(
            media.title.replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_").trim().take(60)
                .ifBlank { "kazistube_video" }
        )
    }
    var location by remember(defaultLocation) { mutableStateOf(defaultLocation) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Select Format & Quality",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = media.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (media.isDrmProtected) {
                DrmLockNotice("This stream uses encryption/DRM. KazisTube respects platform access controls and cannot download it.")
            }

            // Available formats list (only genuinely detected options)
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 240.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(media.formats, key = { it.id }) { format ->
                    val isSelected = selectedFormat?.id == format.id
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable { selectedFormat = format }
                            .testTag("format_option_${format.resolutionLabel.lowercase()}"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { selectedFormat = format },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "${format.container} • ${format.resolutionLabel}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (format.supportsResume) {
                                        KazisBadgePill(
                                            text = "Resume",
                                            containerColor = EmeraldContainer,
                                            contentColor = EmeraldSuccess,
                                            icon = Icons.Rounded.CheckCircle,
                                        )
                                    }
                                    if (format.isDrmProtected) {
                                        KazisBadgePill(
                                            text = "DRM",
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.error,
                                            icon = Icons.Rounded.Lock,
                                        )
                                    }
                                }
                                Text(
                                    text = buildString {
                                        if (format.fileSizeBytes > 0) {
                                            append(UrlAndFormatUtils.formatBytes(format.fileSizeBytes))
                                            append(" • ")
                                        }
                                        if (format.bitrateBps > 0) {
                                            append("${format.bitrateBps / 1000} kbps • ")
                                        }
                                        append(format.note.ifBlank { format.mimeType })
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                )
                            }
                        }
                    }
                }
            }

            // Custom filename editor
            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it },
                label = { Text("File name") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("format_filename_input"),
            )

            // Download Location selector
            val availableLocations = remember(defaultTreeUri) {
                if (defaultTreeUri.isNotBlank()) DownloadLocation.entries
                else DownloadLocation.entries.filter { it != DownloadLocation.SAF_TREE }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                availableLocations.forEach { loc ->
                    val chosen = location == loc
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (chosen) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            1.dp,
                            if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.small)
                            .clickable { location = loc },
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = when (loc) {
                                    DownloadLocation.PUBLIC_DOWNLOADS -> "Downloads"
                                    DownloadLocation.APP_PRIVATE -> "Private"
                                    DownloadLocation.SAF_TREE -> "Custom"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            val canDownload = selectedFormat != null &&
                selectedFormat?.isDrmProtected == false &&
                !(selectedFormat?.isDash == true && selectedFormat?.requiresMuxing == true)

            Button(
                onClick = {
                    selectedFormat?.let { fmt ->
                        onStartDownload(fmt, fileName, location)
                    }
                },
                enabled = canDownload,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("format_start_download_button"),
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        selectedFormat?.isDrmProtected == true -> "Protected (Cannot Download)"
                        selectedFormat?.isDash == true && selectedFormat?.requiresMuxing == true -> "Requires Muxing Backend"
                        else -> "Start Download"
                    }
                )
            }
        }
    }
}
