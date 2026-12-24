package com.kazistube.adultmode.ui.screens

import android.webkit.WebView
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kazistube.adultmode.browser.AdultWebViewIsolation
import com.kazistube.adultmode.data.AdultIsolatedStore
import com.kazistube.adultmode.data.AdultModeRoute
import com.kazistube.adultmode.ui.AdultAmber
import com.kazistube.adultmode.ui.AdultAmberContainer
import com.kazistube.adultmode.ui.AdultEmerald
import com.kazistube.adultmode.ui.AdultEmeraldContainer
import com.kazistube.adultmode.ui.AdultModeController
import com.kazistube.adultmode.ui.AdultRose
import com.kazistube.adultmode.ui.AdultRoseContainer
import com.kazistube.adultmode.ui.components.AdultBadgePill
import com.kazistube.adultmode.ui.components.AdultConfirmDialog
import com.kazistube.adultmode.ui.components.AdultPinField
import com.kazistube.adultmode.ui.components.AdultSectionHeader
import com.kazistube.adultmode.ui.components.AdultTopBar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun AdultSettingsScreen(
    controller: AdultModeController,
    onLockNow: () -> Unit,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val profile = controller.profile
    val settings = controller.settings
    val isolation = controller.isolationStatus
    var showEditProfile by remember { mutableStateOf(false) }
    var showTimeoutDialog by remember { mutableStateOf(false) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    var showClearCacheConfirm by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()) }

    Scaffold(
        topBar = {
            AdultTopBar(
                title = "Adult Mode Settings",
                subtitle = "Isolated storage: ${AdultIsolatedStore.formatBytes(controller.storageBytes)}",
                onBack = onBack,
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Saved Profile Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(46.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = profile?.fullName?.ifBlank { "Adult Mode Owner" } ?: "Adult Mode Owner",
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (!profile?.email.isNullOrBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = profile?.email.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (profile?.emailVerified == true) {
                                        AdultBadgePill(
                                            label = "VERIFIED",
                                            containerColor = AdultEmeraldContainer,
                                            contentColor = AdultEmerald,
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "Raw DOB & OTP are never stored",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { showEditProfile = true }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit profile")
                        }
                    }
                }
            }

            // Browser Isolation Status Card
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text("Isolation Status", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        AdultBadgePill(
                            label = isolation.modeLabel,
                            containerColor = if (isolation.multiProfileSupported) AdultEmeraldContainer else AdultAmberContainer,
                            contentColor = if (isolation.multiProfileSupported) AdultEmerald else AdultAmber,
                        )
                        Text(isolation.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // Security Section (Items 1-4)
            item { AdultSectionHeader("Security & Access") }
            item {
                SettingsCard {
                    SettingsRowItem(
                        icon = Icons.Rounded.Key,
                        title = "Change PIN",
                        subtitle = "Update your PBKDF2-protected Adult Mode PIN",
                        onClick = { controller.navigate(AdultModeRoute.CHANGE_PIN) },
                        testTag = "adult_setting_change_pin",
                    )
                    SettingsToggleRow(
                        icon = Icons.Rounded.Fingerprint,
                        title = "Biometric Unlock",
                        subtitle = "Optional additional unlock layer via BiometricPrompt",
                        checked = controller.biometricEnabled,
                        onCheckedChange = { controller.updateBiometricEnabled(it) },
                        testTag = "adult_setting_biometric",
                    )
                    SettingsRowItem(
                        icon = Icons.Rounded.Timer,
                        title = "Auto-Lock Timeout",
                        subtitle = if (controller.sessionTimeoutSec == 0) "Immediate (10s max idle)" else "${controller.sessionTimeoutSec} seconds of inactivity",
                        onClick = { showTimeoutDialog = true },
                        testTag = "adult_setting_timeout",
                    )
                    SettingsRowItem(
                        icon = Icons.Rounded.Lock,
                        title = "Lock Now",
                        subtitle = "Clear active session and exit immediately",
                        onClick = onLockNow,
                        testTag = "adult_setting_lock_now",
                    )
                }
            }

            // Browser Privacy & Controls
            item { AdultSectionHeader("Browser Privacy") }
            item {
                SettingsCard {
                    SettingsToggleRow(
                        icon = Icons.Rounded.Security,
                        title = "Block Third-Party Cookies",
                        subtitle = "Restricts cross-site trackers inside isolated WebView",
                        checked = settings.blockThirdPartyCookies,
                        onCheckedChange = { v -> controller.updateSettings { it.copy(blockThirdPartyCookies = v) } },
                    )
                    SettingsToggleRow(
                        icon = Icons.Rounded.Language,
                        title = "Enable JavaScript",
                        subtitle = "Turn off for stricter minimal browsing",
                        checked = settings.javaScriptEnabled,
                        onCheckedChange = { v -> controller.updateSettings { it.copy(javaScriptEnabled = v) } },
                    )
                    SettingsRowItem(
                        icon = Icons.Rounded.History,
                        title = "Clear Browsing History",
                        subtitle = "${controller.history.size} encrypted record(s)",
                        onClick = { showClearHistoryConfirm = true },
                        testTag = "adult_setting_clear_history",
                    )
                    SettingsRowItem(
                        icon = Icons.Rounded.CleaningServices,
                        title = "Clear Browser Cache & Cookies",
                        subtitle = if (isolation.multiProfileSupported) "Clears isolated WebView profile only" else "Clears ephemeral cache & storage",
                        onClick = { showClearCacheConfirm = true },
                        testTag = "adult_setting_clear_cache",
                    )
                }
            }

            // Data Management Section (Items 7-9)
            item { AdultSectionHeader("Isolated Data Management") }
            item {
                SettingsCard {
                    SettingsRowItem(
                        icon = Icons.Rounded.Download,
                        title = "Manage Downloads",
                        subtitle = "${controller.downloads.size} file(s) in isolated .nomedia storage",
                        onClick = { controller.navigate(AdultModeRoute.DOWNLOADS) },
                        testTag = "adult_setting_manage_downloads",
                    )
                    SettingsRowItem(
                        icon = Icons.Rounded.Bookmarks,
                        title = "Manage Bookmarks",
                        subtitle = "${controller.bookmarks.size} isolated bookmark(s)",
                        onClick = { controller.navigate(AdultModeRoute.BOOKMARKS) },
                        testTag = "adult_setting_manage_bookmarks",
                    )
                    SettingsRowItem(
                        icon = Icons.Rounded.Language,
                        title = "Manage Website Directory",
                        subtitle = "${controller.directory.size} site(s) • owner controls",
                        onClick = { controller.navigate(AdultModeRoute.DIRECTORY) },
                        testTag = "adult_setting_manage_directory",
                    )
                }
            }

            // Danger Zone (Items 10-11)
            item { AdultSectionHeader("Disable & Deletion") }
            item {
                SettingsCard {
                    SettingsRowItem(
                        icon = Icons.Rounded.PowerSettingsNew,
                        title = "Disable Adult Mode",
                        subtitle = "Immediately lock access with option to keep or wipe data",
                        tint = AdultAmber,
                        onClick = { controller.navigate(AdultModeRoute.DISABLE_CONFIRM) },
                        testTag = "adult_setting_disable",
                    )
                    SettingsRowItem(
                        icon = Icons.Rounded.DeleteForever,
                        title = "Delete Account & Wipe All Data",
                        subtitle = "Permanently destroy Keystore key, profile, and isolated files",
                        tint = AdultRose,
                        onClick = { controller.navigate(AdultModeRoute.DELETE_ACCOUNT_CONFIRM) },
                        testTag = "adult_setting_delete_account",
                    )
                }
            }

            // Security Audit Events
            if (controller.securityEvents.isNotEmpty()) {
                item { AdultSectionHeader("Recent Security Events", "Codes only — no URLs, PINs, or DOBs recorded") }
                items(controller.securityEvents.take(10)) { ev ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(ev.eventCode, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                        Text(
                            fmt.format(Date(ev.timestampMs)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (showEditProfile) {
        var name by remember { mutableStateOf(profile?.fullName.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showEditProfile = false },
            title = { Text("Edit Saved Profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(80) },
                        label = { Text("Full Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    controller.updateProfile(name)
                        .onSuccess {
                            showEditProfile = false
                            onShowMessage("Profile updated securely.")
                        }
                        .onFailure { onShowMessage(it.message ?: "Update failed.") }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showEditProfile = false }) { Text("Cancel") }
            },
        )
    }

    if (showTimeoutDialog) {
        val options = listOf(30, 60, 120, 180, 300)
        AlertDialog(
            onDismissRequest = { showTimeoutDialog = false },
            title = { Text("Auto-Lock Timeout") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    options.forEach { sec ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    controller.setSessionTimeout(sec)
                                    showTimeoutDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = controller.sessionTimeoutSec == sec, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (sec >= 60) "${sec / 60} minute(s)" else "$sec seconds")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTimeoutDialog = false }) { Text("Close") }
            },
        )
    }

    if (showClearHistoryConfirm) {
        AdultConfirmDialog(
            title = "Clear Browsing History?",
            message = "This permanently deletes all encrypted Adult Mode browsing history.",
            confirmLabel = "Clear",
            isDestructive = true,
            onConfirm = { showClearHistoryConfirm = false; controller.clearHistory() },
            onDismiss = { showClearHistoryConfirm = false },
        )
    }

    if (showClearCacheConfirm) {
        AdultConfirmDialog(
            title = "Clear Cache & Cookies?",
            message = if (isolation.multiProfileSupported) {
                "Wipes cookies, storage, and cache exclusively inside Adult Mode's isolated WebView profile."
            } else {
                "Clears ephemeral cache, temp files, and web storage for Adult Mode."
            },
            confirmLabel = "Clear",
            isDestructive = true,
            onConfirm = {
                showClearCacheConfirm = false
                AdultWebViewIsolation.clearIsolatedBrowserData(isolatedStore = controller.isolatedStore)
                controller.refreshAll()
                onShowMessage("Isolated cache and cookies cleared.")
            },
            onDismiss = { showClearCacheConfirm = false },
        )
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color? = null,
    testTag: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint ?: MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = tint ?: MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier,
        )
    }
}

@Composable
internal fun AdultChangePinScreen(
    controller: AdultModeController,
    onPinChangedLock: () -> Unit,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            AdultTopBar(
                title = "Change Private PIN",
                subtitle = "Re-authentication required",
                onBack = onBack,
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AdultPinField(
                value = currentPin,
                onValueChange = { currentPin = it; errorMessage = null },
                label = "Current PIN",
                testTag = "adult_change_pin_current",
                toggleTestTag = "adult_change_pin_current_toggle",
            )
            AdultPinField(
                value = newPin,
                onValueChange = { newPin = it; errorMessage = null },
                label = "New PIN (6–16 characters)",
                testTag = "adult_change_pin_new",
                toggleTestTag = "adult_change_pin_new_toggle",
            )
            AdultPinField(
                value = confirmPin,
                onValueChange = { confirmPin = it; errorMessage = null },
                label = "Confirm New PIN",
                isError = confirmPin.isNotBlank() && confirmPin != newPin,
                testTag = "adult_change_pin_confirm",
                toggleTestTag = "adult_change_pin_confirm_toggle",
            )
            if (!errorMessage.isNullOrBlank()) {
                Text(errorMessage.orEmpty(), color = AdultRose, style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = {
                    if (newPin != confirmPin) {
                        errorMessage = "New PIN and confirmation do not match."
                        return@Button
                    }
                    controller.security.changeCredential(currentPin, newPin)
                        .onSuccess {
                            onShowMessage("PIN updated. Please sign in with your new PIN.")
                            onPinChangedLock()
                        }
                        .onFailure { errorMessage = it.message ?: "Unable to change PIN." }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("adult_change_pin_submit"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Update PIN", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun AdultDisableConfirmScreen(
    onConfirmDisable: (keepAccount: Boolean, wipeData: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var wipeAllData by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            AdultTopBar(
                title = "Disable Adult Mode",
                subtitle = "Confirm lock & data handling",
                onBack = onBack,
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                color = AdultAmberContainer,
                contentColor = AdultAmber,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Disabling Adult Mode immediately locks access and clears all temporary browsing sessions.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { wipeAllData = false },
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = !wipeAllData, onClick = { wipeAllData = false })
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("Disable & Keep Encrypted Data", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Stay disabled and locked. Re-enable later using your existing PIN and eligibility verification.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { wipeAllData = true },
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = wipeAllData, onClick = { wipeAllData = true })
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("Disable & Wipe All Isolated Data", fontWeight = FontWeight.SemiBold, color = AdultRose)
                        Text(
                            "Permanently deletes isolated history, bookmarks, directory, downloads, and resets module state.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Button(
                onClick = { onConfirmDisable(!wipeAllData, wipeAllData) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (wipeAllData) AdultRose else MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("adult_disable_confirm_button"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(if (wipeAllData) "Disable & Wipe Everything" else "Disable Adult Mode Now")
            }

            OutlinedButton(
                onClick = onBack,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Cancel")
            }
        }
    }
}

@Composable
internal fun AdultDeleteAccountConfirmScreen(
    onConfirmDeleteAll: () -> Unit,
    onBack: () -> Unit,
) {
    var confirmText by remember { mutableStateOf("") }
    val ready = confirmText.trim().equals("DELETE", ignoreCase = true)

    Scaffold(
        topBar = {
            AdultTopBar(
                title = "Delete Account & Data",
                subtitle = "Irreversible action",
                onBack = onBack,
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                color = AdultRoseContainer,
                contentColor = AdultRose,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Permanent Deletion Warning", fontWeight = FontWeight.Bold)
                    Text(
                        "This permanently deletes:\n• Your encrypted profile and PIN hash\n• Your dedicated Android Keystore encryption key\n• All isolated directory entries, bookmarks, and history\n• All isolated downloaded files\n• The isolated WebView profile (if supported)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            OutlinedTextField(
                value = confirmText,
                onValueChange = { confirmText = it.take(12) },
                label = { Text("Type DELETE to confirm") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("adult_delete_confirm_input"),
            )

            Button(
                onClick = onConfirmDeleteAll,
                enabled = ready,
                colors = ButtonDefaults.buttonColors(containerColor = AdultRose),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("adult_delete_confirm_button"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Permanently Delete & Wipe", fontWeight = FontWeight.SemiBold)
            }

            OutlinedButton(
                onClick = onBack,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Cancel")
            }
        }
    }
}
