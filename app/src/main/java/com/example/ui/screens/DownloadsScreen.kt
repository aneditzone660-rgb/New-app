package com.example.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadStatus
import com.example.ui.components.ConfirmDeleteDialog
import com.example.ui.components.DownloadItemCard
import com.example.ui.components.KazisEmptyState

private enum class HistoryFilter(val label: String) {
    ALL("All"),
    COMPLETED("Completed"),
    FAILED("Failed"),
}

@Composable
fun DownloadsScreen(
    activeDownloads: List<DownloadEntity>,
    historyDownloads: List<DownloadEntity>,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onOpen: (DownloadEntity) -> Unit,
    onShare: (DownloadEntity) -> Unit,
    onRequestDelete: (DownloadEntity) -> Unit,
    onClearHistory: () -> Unit,
    onGoToBrowser: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var tabIndex by remember { mutableIntStateOf(if (activeDownloads.isNotEmpty()) 0 else 1) }
    var filter by remember { mutableStateOf(HistoryFilter.ALL) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val filteredHistory = remember(historyDownloads, filter) {
        when (filter) {
            HistoryFilter.ALL -> historyDownloads
            HistoryFilter.COMPLETED -> historyDownloads.filter { it.statusEnum == DownloadStatus.COMPLETED }
            HistoryFilter.FAILED -> historyDownloads.filter {
                it.statusEnum == DownloadStatus.FAILED || it.statusEnum == DownloadStatus.CANCELLED
            }
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    com.example.ui.components.KazisBrandLogo(size = 34.dp, cornerRadius = 9.dp)
                    Column {
                        Text(
                            text = "Downloads",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${activeDownloads.size} active • ${historyDownloads.size} in history",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (tabIndex == 1 && historyDownloads.isNotEmpty()) {
                    IconButton(
                        onClick = { showClearConfirm = true },
                        modifier = Modifier.testTag("downloads_clear_history_button"),
                    ) {
                        Icon(
                            Icons.Rounded.DeleteSweep,
                            contentDescription = "Clear download history",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            PrimaryTabRow(selectedTabIndex = tabIndex) {
                Tab(
                    selected = tabIndex == 0,
                    onClick = { tabIndex = 0 },
                    text = { Text("Active (${activeDownloads.size})") },
                    modifier = Modifier.testTag("downloads_tab_active"),
                )
                Tab(
                    selected = tabIndex == 1,
                    onClick = { tabIndex = 1 },
                    text = { Text("History (${historyDownloads.size})") },
                    modifier = Modifier.testTag("downloads_tab_history"),
                )
            }

            if (tabIndex == 0) {
                if (activeDownloads.isEmpty()) {
                    KazisEmptyState(
                        icon = Icons.Rounded.Download,
                        title = "Queue is empty",
                        body = "Start downloading any detected MP4, WebM, audio, or HLS stream to track live progress here.",
                        actionLabel = "Open Browser",
                        onAction = onGoToBrowser,
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(activeDownloads, key = { it.id }) { item ->
                            DownloadItemCard(
                                item = item,
                                onPause = { onPause(item.id) },
                                onResume = { onResume(item.id) },
                                onCancel = { onCancel(item.id) },
                                onRetry = { onRetry(item.id) },
                                onOpen = { onOpen(item) },
                                onShare = { onShare(item) },
                                onDelete = { onRequestDelete(item) },
                            )
                        }
                        item { Spacer(Modifier.height(16.dp)) }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HistoryFilter.entries.forEach { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = { Text(f.label) },
                        )
                    }
                }

                if (filteredHistory.isEmpty()) {
                    KazisEmptyState(
                        icon = Icons.Rounded.History,
                        title = "No download records",
                        body = "Completed, failed, and cancelled downloads will appear here.",
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filteredHistory, key = { it.id }) { item ->
                            DownloadItemCard(
                                item = item,
                                onPause = { onPause(item.id) },
                                onResume = { onResume(item.id) },
                                onCancel = { onCancel(item.id) },
                                onRetry = { onRetry(item.id) },
                                onOpen = { onOpen(item) },
                                onShare = { onShare(item) },
                                onDelete = { onRequestDelete(item) },
                            )
                        }
                        item { Spacer(Modifier.height(16.dp)) }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        ConfirmDeleteDialog(
            title = "Clear Download History?",
            message = "This removes history entries from KazisTube. Files already saved to your device Downloads folder will remain intact.",
            confirmLabel = "Clear",
            onConfirm = {
                showClearConfirm = false
                onClearHistory()
            },
            onDismiss = { showClearConfirm = false },
        )
    }
}
