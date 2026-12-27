package com.kazistube.adultmode.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kazistube.adultmode.data.AdultDirectorySite
import com.kazistube.adultmode.data.AdultIsolatedStore
import com.kazistube.adultmode.ui.AdultAmber
import com.kazistube.adultmode.ui.AdultEmerald
import com.kazistube.adultmode.ui.AdultEmeraldContainer
import com.kazistube.adultmode.ui.AdultModeController
import com.kazistube.adultmode.ui.AdultRose
import com.kazistube.adultmode.ui.components.AdultBadgePill
import com.kazistube.adultmode.ui.components.AdultConfirmDialog
import com.kazistube.adultmode.ui.components.AdultEmptyState
import com.kazistube.adultmode.ui.components.AdultSiteAvatar
import com.kazistube.adultmode.ui.components.AdultTopBar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun AdultDirectoryScreen(
    controller: AdultModeController,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var showEditorFor by remember { mutableStateOf<AdultDirectorySite?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showCategoriesDialog by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<AdultDirectorySite?>(null) }

    val ownerMode = controller.settings.ownerManagementMode
    val filterCategories = listOf("All", "Favorites") + controller.categories

    val filteredSites = remember(controller.directory, searchQuery, selectedCategory, ownerMode) {
        controller.directory.filter { site ->
            val visible = ownerMode || site.enabled
            val matchesCat = when (selectedCategory) {
                "All" -> true
                "Favorites" -> site.isFavorite
                else -> site.category.equals(selectedCategory, ignoreCase = true)
            }
            val q = searchQuery.trim()
            val matchesQuery = q.isEmpty() ||
                site.title.contains(q, ignoreCase = true) ||
                site.url.contains(q, ignoreCase = true) ||
                site.description.contains(q, ignoreCase = true) ||
                site.category.contains(q, ignoreCase = true)
            visible && matchesCat && matchesQuery
        }
    }

    Scaffold(
        topBar = {
            AdultTopBar(
                title = "Adult Websites Directory",
                subtitle = if (ownerMode) "Owner Management Active" else "${filteredSites.size} shortcut(s)",
                onBack = onBack,
                actions = {
                    IconButton(
                        onClick = { controller.verifyAllSitesAvailability() },
                        enabled = !controller.isVerifyingAllSites,
                        modifier = Modifier.testTag("adult_directory_verify_all"),
                    ) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = "Verify all website availability")
                    }
                    IconButton(
                        onClick = { controller.restoreDefaultShortcuts() },
                        modifier = Modifier.testTag("adult_directory_restore_defaults"),
                    ) {
                        Icon(Icons.Rounded.Restore, contentDescription = "Restore starter shortcuts")
                    }
                    IconButton(onClick = { showCategoriesDialog = true }) {
                        Icon(Icons.Rounded.Category, contentDescription = "Manage categories")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.testTag("adult_directory_add_fab"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add website")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search adult websites…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("adult_directory_search"),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Owner / Admin Controls",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
                Switch(
                    checked = ownerMode,
                    onCheckedChange = { enabled ->
                        controller.updateSettings { it.copy(ownerManagementMode = enabled) }
                    },
                    modifier = Modifier.testTag("adult_directory_owner_switch"),
                )
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filterCategories) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        leadingIcon = if (cat == "Favorites") {
                            { Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                        label = { Text(cat) },
                    )
                }
            }

            if (filteredSites.isEmpty()) {
                AdultEmptyState(
                    icon = Icons.Rounded.Language,
                    title = "No websites in this view",
                    description = "Try clearing your search, tap + to add an official HTTPS website shortcut, or restore starter shortcuts from the top bar.",
                    actionLabel = "Add Website",
                    onAction = { showAddDialog = true },
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filteredSites, key = { it.id }) { site ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (site.enabled) controller.openUrlInActiveTab(site.url)
                                    else onShowMessage("Enable this website in Owner mode to open it.")
                                },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AdultSiteAvatar(site.title, site.url, site.logoUrl, size = 48.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = site.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = site.url,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (site.description.isNotBlank()) {
                                            Text(
                                                text = site.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AdultBadgePill(
                                        label = site.category,
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    SiteAvailabilityPill(status = controller.getSiteAvailability(site.id))
                                    if (!site.enabled) {
                                        AdultBadgePill(
                                            label = "Disabled",
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (ownerMode) {
                                        Switch(
                                            checked = site.enabled,
                                            onCheckedChange = { controller.setDirectorySiteEnabled(site.id, it) },
                                        )
                                        Spacer(Modifier.weight(1f))
                                    }
                                    IconButton(
                                        onClick = { controller.toggleSiteFavorite(site.id) },
                                        modifier = Modifier.testTag("adult_directory_fav_${site.id}"),
                                    ) {
                                        Icon(
                                            imageVector = if (site.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                            contentDescription = if (site.isFavorite) "Remove from favorites" else "Add to favorites",
                                            tint = if (site.isFavorite) AdultAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(onClick = { showEditorFor = site }) {
                                        Icon(Icons.Rounded.Edit, contentDescription = "Edit site")
                                    }
                                    IconButton(onClick = { deleteCandidate = site }) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Delete site", tint = AdultRose)
                                    }
                                    IconButton(
                                        onClick = {
                                            if (site.enabled) controller.openUrlInActiveTab(site.url)
                                            else onShowMessage("Enable this website in Owner mode to open it.")
                                        },
                                    ) {
                                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = "Open in Adult Browser")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog || showEditorFor != null) {
        DirectorySiteEditorDialog(
            existing = showEditorFor,
            categories = controller.categories,
            onDismiss = { showAddDialog = false; showEditorFor = null },
            onSave = { title, url, cat, desc, logoUrl, enabled ->
                controller.saveDirectorySite(showEditorFor?.id, title, url, cat, desc, logoUrl, enabled)
                    .onSuccess {
                        showAddDialog = false
                        showEditorFor = null
                        onShowMessage("Directory entry saved securely.")
                    }
                    .onFailure { onShowMessage(it.message ?: "Could not save site.") }
            }
        )
    }

    if (showCategoriesDialog) {
        ManageCategoriesDialog(
            categories = controller.categories,
            onAdd = { name ->
                controller.addCategory(name)
                    .onSuccess { onShowMessage("Added category \"$it\".") }
                    .onFailure { onShowMessage(it.message ?: "Could not add category.") }
            },
            onRemove = { name ->
                controller.removeCategory(name)
                    .onSuccess {
                        if (selectedCategory.equals(name, true)) selectedCategory = "All"
                        onShowMessage("Removed category \"$name\".")
                    }
                    .onFailure { onShowMessage(it.message ?: "Built-in category cannot be removed.") }
            },
            onDismiss = { showCategoriesDialog = false },
        )
    }

    deleteCandidate?.let { site ->
        AdultConfirmDialog(
            title = "Remove Website?",
            message = "Remove \"${site.title}\" from your encrypted Adult Mode directory?",
            confirmLabel = "Remove",
            isDestructive = true,
            onConfirm = {
                deleteCandidate = null
                controller.removeDirectorySite(site.id)
            },
            onDismiss = { deleteCandidate = null },
        )
    }
}

@Composable
internal fun DirectorySiteEditorDialog(
    existing: AdultDirectorySite?,
    categories: List<String>,
    onDismiss: () -> Unit,
    onSave: (title: String, url: String, category: String, description: String, logoUrl: String, enabled: Boolean) -> Unit,
) {
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var url by remember { mutableStateOf(existing?.url.orEmpty()) }
    var logoUrl by remember { mutableStateOf(existing?.logoUrl.orEmpty()) }
    var description by remember { mutableStateOf(existing?.description.orEmpty()) }
    var category by remember { mutableStateOf(existing?.category ?: categories.firstOrNull() ?: "General") }
    var enabled by remember { mutableStateOf(existing?.enabled ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Website Shortcut" else "Edit Website Shortcut", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Website Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adult_site_editor_title"),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it.trim() },
                    label = { Text("Official HTTPS URL *") },
                    placeholder = { Text("https://example.org") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adult_site_editor_url"),
                )
                OutlinedTextField(
                    value = logoUrl,
                    onValueChange = { logoUrl = it.trim() },
                    label = { Text("Verified HTTPS Logo URL (optional)") },
                    supportingText = { Text("Leave blank to display a color-coded monogram icon.") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adult_site_editor_logo"),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(200) },
                    label = { Text("Description (optional)") },
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adult_site_editor_desc"),
                )
                Text("Category", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(categories) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat) },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Enabled in Directory", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, url, category, description, logoUrl, enabled) },
                modifier = Modifier.testTag("adult_site_editor_save"),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun ManageCategoriesDialog(
    categories: List<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var newCategory by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Directory Categories", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newCategory,
                        onValueChange = { newCategory = it.take(32) },
                        label = { Text("New category") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            if (newCategory.isNotBlank()) {
                                onAdd(newCategory)
                                newCategory = ""
                            }
                        }
                    ) { Text("Add") }
                }
                categories.forEach { cat ->
                    val isBuiltIn = AdultIsolatedStore.DEFAULT_CATEGORIES.any { it.equals(cat, true) }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(cat, style = MaterialTheme.typography.bodyMedium)
                        if (!isBuiltIn) {
                            IconButton(onClick = { onRemove(cat) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete $cat", tint = AdultRose)
                            }
                        } else {
                            Text("Built-in", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
internal fun AdultBookmarksScreen(
    controller: AdultModeController,
    onBack: () -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            AdultTopBar(
                title = "Isolated Bookmarks",
                subtitle = "${controller.bookmarks.size} saved",
                onBack = onBack,
                actions = {
                    if (controller.bookmarks.isNotEmpty()) {
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear bookmarks")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (controller.bookmarks.isEmpty()) {
            AdultEmptyState(
                icon = Icons.Rounded.Bookmarks,
                title = "No isolated bookmarks",
                description = "Bookmarks saved inside Adult Mode stay encrypted and hidden from the normal browser.",
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(padding),
            ) {
                items(controller.bookmarks, key = { it.id }) { bm ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { controller.openUrlInActiveTab(bm.url) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            AdultSiteAvatar(bm.title, bm.url, "", size = 40.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(bm.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    bm.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { controller.removeBookmark(bm.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete bookmark", tint = AdultRose)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AdultConfirmDialog(
            title = "Clear All Isolated Bookmarks?",
            message = "This permanently deletes all saved Adult Mode bookmarks.",
            confirmLabel = "Clear All",
            isDestructive = true,
            onConfirm = { confirmClear = false; controller.clearBookmarks() },
            onDismiss = { confirmClear = false },
        )
    }
}

@Composable
internal fun AdultHistoryScreen(
    controller: AdultModeController,
    onBack: () -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    Scaffold(
        topBar = {
            AdultTopBar(
                title = "Isolated History",
                subtitle = "${controller.history.size} visited",
                onBack = onBack,
                actions = {
                    if (controller.history.isNotEmpty()) {
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear history")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (controller.history.isEmpty()) {
            AdultEmptyState(
                icon = Icons.Rounded.History,
                title = "No browsing history",
                description = "Adult Mode history is encrypted locally and never appears in normal KazisTube history.",
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(padding),
            ) {
                items(controller.history, key = { it.id }) { item ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { controller.openUrlInActiveTab(item.url) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    item.url,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    fmt.format(Date(item.visitedAtMs)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { controller.deleteHistoryEntry(item.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete history entry", tint = AdultRose)
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AdultConfirmDialog(
            title = "Clear Isolated History?",
            message = "This permanently removes your encrypted Adult Mode browsing history.",
            confirmLabel = "Clear All",
            isDestructive = true,
            onConfirm = { confirmClear = false; controller.clearHistory() },
            onDismiss = { confirmClear = false },
        )
    }
}

@Composable
internal fun AdultDownloadsScreen(
    controller: AdultModeController,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<String?>(null) }
    var exportCandidate by remember { mutableStateOf<Pair<String, String>?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val candidate = exportCandidate
        exportCandidate = null
        if (uri != null && candidate != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.let { out ->
                    controller.exportDownloadToStream(candidate.first, out)
                } ?: onShowMessage("Could not open export destination.")
            }.onFailure {
                onShowMessage(it.message ?: "Export failed.")
            }
        }
    }

    Scaffold(
        topBar = {
            AdultTopBar(
                title = "Isolated Downloads",
                subtitle = "${controller.downloads.size} file(s) • Hidden from Gallery",
                onBack = onBack,
                actions = {
                    if (controller.downloads.isNotEmpty()) {
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear all downloads")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (controller.activeDownloads.isEmpty() && controller.downloads.isEmpty()) {
            AdultEmptyState(
                icon = Icons.Rounded.Download,
                title = "No isolated downloads",
                description = "Files downloaded inside the Adult Mode browser are saved in a private .nomedia folder hidden from Gallery, MediaStore, and normal Downloads.",
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(padding),
            ) {
                if (controller.activeDownloads.isNotEmpty()) {
                    item {
                        Text("Active Transfers", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    items(controller.activeDownloads, key = { it.id }) { task ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(task.fileName, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                                    if (task.isFinished) {
                                        TextButton(onClick = { controller.dismissActiveDownload(task.id) }) {
                                            Text("Dismiss")
                                        }
                                    } else {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("${task.progressPercent}%", style = MaterialTheme.typography.labelSmall)
                                            TextButton(
                                                onClick = { controller.cancelActiveDownload(task.id) },
                                            ) {
                                                Text("Cancel", color = AdultRose)
                                            }
                                        }
                                    }
                                }
                                if (!task.isFinished) {
                                    LinearProgressIndicator(
                                        progress = { (task.progressPercent / 100f).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                Text(
                                    task.error ?: task.status,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (task.error != null) AdultRose else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                if (controller.downloads.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("Saved Files", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            AdultBadgePill(
                                label = "ISOLATED",
                                containerColor = AdultEmeraldContainer,
                                contentColor = AdultEmerald,
                            )
                        }
                    }
                    items(controller.downloads, key = { it.fileName }) { entry ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.fileName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${AdultIsolatedStore.formatBytes(entry.sizeBytes)} • ${entry.mimeType}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        exportCandidate = entry.fileName to entry.mimeType
                                        exportLauncher.launch(entry.fileName)
                                    }
                                ) {
                                    Icon(Icons.Rounded.FileDownload, contentDescription = "Export copy")
                                }
                                IconButton(onClick = { deleteCandidate = entry.fileName }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete file", tint = AdultRose)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deleteCandidate?.let { name ->
        AdultConfirmDialog(
            title = "Delete Isolated File?",
            message = "Permanently delete \"$name\" from Adult Mode storage?",
            confirmLabel = "Delete",
            isDestructive = true,
            onConfirm = { deleteCandidate = null; controller.deleteIsolatedDownload(name) },
            onDismiss = { deleteCandidate = null },
        )
    }

    if (confirmClear) {
        AdultConfirmDialog(
            title = "Clear All Isolated Downloads?",
            message = "Permanently delete every file inside Adult Mode's isolated download folder?",
            confirmLabel = "Delete All",
            isDestructive = true,
            onConfirm = { confirmClear = false; controller.clearAllDownloads() },
            onDismiss = { confirmClear = false },
        )
    }
}
