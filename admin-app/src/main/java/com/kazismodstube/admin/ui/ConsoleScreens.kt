package com.kazismodstube.admin.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kazismodstube.admin.data.AppRemoteConfig
import com.kazismodstube.admin.data.VersionConfig
import com.kazismodstube.admin.theme.AmberWarn
import com.kazismodstube.admin.theme.EmeraldOk
import com.kazismodstube.admin.theme.RoseDanger

@Composable
fun AdminConsoleHeader(
    title: String,
    subtitle: String,
    isBusy: Boolean,
    onRefresh: () -> Unit,
    onLogout: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row {
            IconButton(onClick = onRefresh, enabled = !isBusy, modifier = Modifier.testTag("admin_refresh_button")) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
            }
            IconButton(onClick = onLogout, modifier = Modifier.testTag("admin_logout_button")) {
                Icon(Icons.Rounded.Logout, contentDescription = "Sign out")
            }
        }
    }
}

@Composable
fun DashboardSection(state: AdminUiState) {
    val dash = state.dashboard
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.bannerMessage != null) {
            item { StatusBanner(state.bannerMessage, false) }
        }
        if (state.errorMessage != null) {
            item { StatusBanner(state.errorMessage, true) }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KpiCard("Active Admins", "${dash?.activeUsers ?: 0}/${dash?.totalUsers ?: 0}", Modifier.weight(1f))
                KpiCard("Active Sessions", "${dash?.activeSessions ?: 0}", Modifier.weight(1f))
            }
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                KpiCard("Downloads (24h)", "${dash?.downloads24h ?: 0}", Modifier.weight(1f))
                KpiCard("Security Alerts", "${dash?.securityAlerts24h ?: 0}", Modifier.weight(1f))
            }
        }
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Live Release Status", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Latest: v${dash?.latestVersionName ?: "—"} (code ${dash?.latestVersionCode ?: 0})",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Mandatory Update: ${if (dash?.mandatoryUpdate == true) "ENABLED" else "OFF"} • Maintenance: ${if (dash?.maintenanceMode == true) "ON" else "OFF"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (dash?.maintenanceMode == true) AmberWarn else EmeraldOk,
                    )
                    Text(
                        "Total recorded downloads: ${dash?.totalDownloads ?: 0}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            Text("Usage Telemetry (7 Days, Anonymous)", style = MaterialTheme.typography.titleSmall)
        }
        if (state.stats.isEmpty()) {
            item {
                Text("No anonymous usage events recorded yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(state.stats, key = { it.eventType }) { bucket ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(bucket.eventType, style = MaterialTheme.typography.bodyMedium)
                        Text("${bucket.count}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
fun UsersSection(
    state: AdminUiState,
    onSetStatus: (Int, String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.errorMessage != null) item { StatusBanner(state.errorMessage, true) }
        if (state.bannerMessage != null) item { StatusBanner(state.bannerMessage, false) }
        items(state.users, key = { it.id }) { user ->
            val isSelf = state.currentUser?.id == user.id
            val isActive = user.status == "ACTIVE"
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        if (isActive) Icons.Rounded.CheckCircle else Icons.Rounded.Block,
                        contentDescription = null,
                        tint = if (isActive) EmeraldOk else RoseDanger,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(user.displayName + if (isSelf) " (You)" else "", style = MaterialTheme.typography.titleSmall)
                        Text(user.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${user.role} • ${user.status}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (!isSelf) {
                        OutlinedButton(
                            onClick = { onSetStatus(user.id, if (isActive) "SUSPENDED" else "ACTIVE") },
                            modifier = Modifier.height(48.dp),
                        ) {
                            Text(if (isActive) "Suspend" else "Activate")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReleaseAndConfigSection(
    state: AdminUiState,
    onSaveVersion: (VersionConfig) -> Unit,
    onSaveConfig: (AppRemoteConfig) -> Unit,
) {
    val baseVer = state.versionConfig ?: VersionConfig(2, "2.0.0", 1, false, "KazisTube Update", "", "")
    val baseCfg = state.appConfig ?: AppRemoteConfig(false, "", 2, true, "EN")

    var latestCode by remember(baseVer) { mutableStateOf(baseVer.latestVersionCode.toString()) }
    var latestName by remember(baseVer) { mutableStateOf(baseVer.latestVersionName) }
    var minCode by remember(baseVer) { mutableStateOf(baseVer.minSupportedVersionCode.toString()) }
    var mandatory by remember(baseVer) { mutableStateOf(baseVer.mandatoryUpdate) }
    var title by remember(baseVer) { mutableStateOf(baseVer.updateTitle) }
    var notes by remember(baseVer) { mutableStateOf(baseVer.updateNotes) }
    var apkUrl by remember(baseVer) { mutableStateOf(baseVer.apkDownloadUrl) }

    var maintenance by remember(baseCfg) { mutableStateOf(baseCfg.maintenanceMode) }
    var announcement by remember(baseCfg) { mutableStateOf(baseCfg.announcement) }
    var maxConcurrent by remember(baseCfg) { mutableStateOf(baseCfg.maxConcurrentDownloads) }
    var defaultLang by remember(baseCfg) { mutableStateOf(baseCfg.defaultLanguage) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (state.bannerMessage != null) item { StatusBanner(state.bannerMessage, false) }
        if (state.errorMessage != null) item { StatusBanner(state.errorMessage, true) }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Version & Mandatory Update Control", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = latestCode,
                            onValueChange = { latestCode = it.filter(Char::isDigit) },
                            label = { Text("Latest Code") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = latestName,
                            onValueChange = { latestName = it },
                            label = { Text("Version Name") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    OutlinedTextField(
                        value = minCode,
                        onValueChange = { minCode = it.filter(Char::isDigit) },
                        label = { Text("Min Supported Version Code") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Update Notification Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Release Notes") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = apkUrl,
                        onValueChange = { apkUrl = it },
                        label = { Text("HTTPS APK Download URL") },
                        placeholder = { Text("https://github.com/.../KazisTube-latest.apk") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Mandatory Update (blocks older versions)", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = mandatory, onCheckedChange = { mandatory = it })
                    }
                    Button(
                        onClick = {
                            onSaveVersion(
                                VersionConfig(
                                    latestVersionCode = latestCode.toIntOrNull() ?: 2,
                                    latestVersionName = latestName,
                                    minSupportedVersionCode = minCode.toIntOrNull() ?: 1,
                                    mandatoryUpdate = mandatory,
                                    updateTitle = title,
                                    updateNotes = notes,
                                    apkDownloadUrl = apkUrl,
                                )
                            )
                        },
                        enabled = !state.isBusy,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("admin_save_version_button"),
                    ) {
                        Text("Publish Version Config")
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Remote App Configuration", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Maintenance Mode", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = maintenance, onCheckedChange = { maintenance = it })
                    }
                    OutlinedTextField(
                        value = announcement,
                        onValueChange = { announcement = it },
                        label = { Text("Announcement / Maintenance Banner") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Max Concurrent Downloads: $maxConcurrent", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 3).forEach { count ->
                            FilterChip(
                                selected = maxConcurrent == count,
                                onClick = { maxConcurrent = count },
                                label = { Text("$count") },
                            )
                        }
                    }
                    Text("Default Language", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("EN" to "English", "BN" to "বাংলা").forEach { (code, label) ->
                            FilterChip(
                                selected = defaultLang == code,
                                onClick = { defaultLang = code },
                                label = { Text(label) },
                            )
                        }
                    }
                    Button(
                        onClick = {
                            onSaveConfig(
                                AppRemoteConfig(
                                    maintenanceMode = maintenance,
                                    announcement = announcement,
                                    maxConcurrentDownloads = maxConcurrent,
                                    adultModeGloballyEnabled = baseCfg.adultModeGloballyEnabled,
                                    defaultLanguage = defaultLang,
                                )
                            )
                        },
                        enabled = !state.isBusy,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("admin_save_config_button"),
                    ) {
                        Text("Save Remote Config")
                    }
                }
            }
        }
    }
}

@Composable
fun SecurityAndAuditSection(state: AdminUiState) {
    var showAudit by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !showAudit,
                    onClick = { showAudit = false },
                    label = { Text("Security (${state.securityEvents.size})") },
                    leadingIcon = { Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
                FilterChip(
                    selected = showAudit,
                    onClick = { showAudit = true },
                    label = { Text("Audit Logs (${state.auditLogs.size})") },
                    leadingIcon = { Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
            }
        }
        if (!showAudit) {
            items(state.securityEvents, key = { "sec_${it.id}" }) { ev ->
                val tint = when (ev.severity) {
                    "CRITICAL" -> RoseDanger
                    "WARN" -> AmberWarn
                    else -> EmeraldOk
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${ev.severity} • ${ev.eventType}", style = MaterialTheme.typography.titleSmall, color = tint)
                        if (ev.actorEmail.isNotBlank()) Text(ev.actorEmail, style = MaterialTheme.typography.bodySmall)
                        if (ev.details.isNotBlank()) Text(ev.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
            items(state.auditLogs, key = { "aud_${it.id}" }) { log ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(log.action, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Text("${log.actorEmail} → ${log.target}", style = MaterialTheme.typography.bodySmall)
                        if (log.details.isNotBlank()) Text(log.details, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
fun SessionsSection(
    state: AdminUiState,
    onRevokeSession: (Int) -> Unit,
    onEmergencyRevokeAll: (Boolean) -> Unit,
) {
    var confirmRevokeAll by remember { mutableStateOf(false) }
    var includeCurrent by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.bannerMessage != null) item { StatusBanner(state.bannerMessage, false) }
        if (state.errorMessage != null) item { StatusBanner(state.errorMessage, true) }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, RoseDanger.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = RoseDanger)
                        Text("Emergency Remote Revocation", style = MaterialTheme.typography.titleSmall, color = RoseDanger)
                    }
                    Text(
                        "If a device is lost or compromised, immediately revoke active admin sessions.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = { confirmRevokeAll = true },
                        colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("admin_emergency_revoke_button"),
                    ) {
                        Text("Emergency Revoke All Devices")
                    }
                }
            }
        }

        items(state.sessions, key = { it.id }) { s ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        Icons.Rounded.Devices,
                        contentDescription = null,
                        tint = if (s.isActive) EmeraldOk else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            s.deviceName + if (s.isCurrent) " (This Device)" else "",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(s.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            if (s.isActive) "Active session #${s.id}" else "Revoked / Expired",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (s.isActive) EmeraldOk else RoseDanger,
                        )
                    }
                    if (s.isActive) {
                        OutlinedButton(
                            onClick = { onRevokeSession(s.id) },
                            modifier = Modifier.height(48.dp),
                        ) {
                            Text("Revoke")
                        }
                    }
                }
            }
        }
    }

    if (confirmRevokeAll) {
        AlertDialog(
            onDismissRequest = { confirmRevokeAll = false },
            title = { Text("Emergency Revoke Sessions?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This will immediately terminate active Admin sessions server-side.")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Also sign out this device", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = includeCurrent, onCheckedChange = { includeCurrent = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger),
                    onClick = {
                        confirmRevokeAll = false
                        onEmergencyRevokeAll(includeCurrent)
                    },
                ) {
                    Text("Revoke Now")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRevokeAll = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun KpiCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.primary)
        }
    }
}
