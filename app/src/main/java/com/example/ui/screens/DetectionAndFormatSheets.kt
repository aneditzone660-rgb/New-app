package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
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
    onWatchMedia: (DetectedMedia) -> Unit,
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
                        text = "Detected Videos",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (isAnalyzing) "Scanning main video (ads filtered)…"
                        else "${candidates.size} item(s) • Watch first or download",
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
                            "Inspecting HTML5 players, filtering ads & parsing streams…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (candidates.isEmpty()) {
                KazisEmptyState(
                    icon = Icons.Rounded.Radar,
                    title = "No main video detected",
                    body = extractionResult?.statusMessage
                        ?: "Start playing the main video on the webpage, then tap Rescan.",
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
                                "Sites using dynamic/blob streams require a self-hosted yt-dlp backend (included under /backend). Configure it in Settings with no paid API key.",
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
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(candidates, key = { it.id }) { media ->
                        val sourceHost = UrlAndFormatUtils.extractHost(media.sourcePageUrl)
                            .ifBlank { UrlAndFormatUtils.extractHost(media.primaryUrl) }
                        val resolutionSummary = media.formats
                            .map { it.resolutionLabel }
                            .filter { it.isNotBlank() }
                            .distinct()
                            .take(4)
                            .joinToString(", ")
                        val canDirectlyDownload = !media.isDrmProtected &&
                            media.formats.any { fmt ->
                                !fmt.isDrmProtected &&
                                    !(fmt.requiresMuxing && (fmt.audioStreamUrl.isBlank() || fmt.isHls))
                            }

                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("detected_media_item"),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // Thumbnail with duration pill
                                    Box(
                                        modifier = Modifier
                                            .width(104.dp)
                                            .height(64.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (media.thumbnailUrl.isNotBlank()) {
                                            AsyncImage(
                                                model = media.thumbnailUrl,
                                                contentDescription = media.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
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
                                        UrlAndFormatUtils.formatDuration(media.durationSeconds)?.let { dur ->
                                            Surface(
                                                color = Color.Black.copy(alpha = 0.78f),
                                                shape = RoundedCornerShape(4.dp),
                                                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
                                            ) {
                                                Text(
                                                    dur,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                                )
                                            }
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = media.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (sourceHost.isNotBlank()) {
                                            Text(
                                                text = sourceHost,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            KazisBadgePill(
                                                text = media.kind.label,
                                                containerColor = if (media.isDrmProtected) MaterialTheme.colorScheme.errorContainer
                                                else MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = if (media.isDrmProtected) MaterialTheme.colorScheme.error
                                                else MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                            if (resolutionSummary.isNotBlank()) {
                                                KazisBadgePill(
                                                    text = resolutionSummary,
                                                    containerColor = CyanContainer,
                                                    contentColor = CyanPulse,
                                                )
                                            }
                                        }
                                    }
                                }

                                // Honest notice when source doesn't allow direct download
                                if (!canDirectlyDownload) {
                                    Text(
                                        text = when {
                                            media.isDrmProtected -> "Protected/DRM stream — direct download is unavailable."
                                            media.kind == MediaKind.DASH_STREAM -> "Adaptive DASH stream — Watch in-app or configure optional muxing backend to download."
                                            else -> media.note.ifBlank { "Direct download is unavailable for this source." }
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AmberPaused,
                                    )
                                }

                                // Mandatory Watch + Download action row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    FilledTonalButton(
                                        onClick = { onWatchMedia(media) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp)
                                            .testTag("detected_watch_button"),
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Watch", maxLines = 1)
                                    }

                                    if (canDirectlyDownload) {
                                        Button(
                                            onClick = { onSelectMedia(media) },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(44.dp)
                                                .testTag("detected_download_button"),
                                        ) {
                                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Download", maxLines = 1)
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = { onSelectMedia(media) },
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(44.dp),
                                        ) {
                                            Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Details", maxLines = 1)
                                        }
                                    }
                                }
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
    onWatchFirst: ((DetectedMedia) -> Unit)? = null,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Select Format & Quality",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (onWatchFirst != null) {
                    TextButton(onClick = { onWatchFirst(media) }) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(2.dp))
                        Text("Watch")
                    }
                }
            }
            Text(
                text = media.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (media.isDrmProtected) {
                DrmLockNotice("This stream uses encryption/DRM. KazisTube respects platform access controls and cannot download it.")
            } else if (media.formats.size == 1) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "The source website exposes only 1 format for this media. Additional resolutions are never invented.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            // Available formats list (only genuinely extracted options)
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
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
                                    KazisBadgePill(
                                        text = if (format.isAudioOnly) "Audio" else if (format.requiresMuxing) "Video-only" else "Video+Audio",
                                        containerColor = if (format.requiresMuxing) AmberContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = if (format.requiresMuxing) AmberPaused else MaterialTheme.colorScheme.onSurfaceVariant,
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
                                            if (format.isEstimatedSize) append("~")
                                            append(UrlAndFormatUtils.formatBytes(format.fileSizeBytes))
                                            if (format.isEstimatedSize) append(" est.")
                                            append(" • ")
                                        }
                                        if (format.codecs.isNotBlank()) {
                                            append(format.codecs)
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

            val fmt = selectedFormat
            val needsUnavailableMux = fmt != null && fmt.requiresMuxing && (fmt.audioStreamUrl.isBlank() || fmt.isHls)
            val canDownload = fmt != null &&
                !fmt.isDrmProtected &&
                !needsUnavailableMux

            Button(
                onClick = {
                    fmt?.let { chosen ->
                        onStartDownload(chosen, fileName, location)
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
                        fmt?.isDrmProtected == true -> "Protected (Cannot Download)"
                        needsUnavailableMux -> "Requires Muxing Backend"
                        fmt?.audioStreamUrl?.isNotBlank() == true -> "Download & Merge MP4"
                        else -> "Confirm Download"
                    }
                )
            }
        }
    }
}
