package com.example.ui.screens

import android.annotation.SuppressLint
import android.net.http.SslError
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.adult.AdultAuthResult
import com.example.adult.AdultDirectorySite
import com.example.adult.AdultEligibilityResult
import com.example.adult.AdultHistoryEntry
import com.example.adult.AdultIsolatedStore
import com.example.adult.AdultModeSecurityManager
import com.example.ui.components.KazisBadgePill
import com.example.ui.components.KazisBrandLogo
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberPaused
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.RoseContainer
import com.example.ui.theme.RoseError
import com.example.util.UrlAndFormatUtils

/**
 * Hidden, fail-closed, strongly protected Restricted Adult Module (18+).
 *
 * - Never reveals whether the module is enabled before authentication.
 * - Requires verified eligibility (supervision check + non-expired external age assurance)
 *   before activation; self-declared birthdays/PINs are never accepted as legal verification.
 * - Uses FLAG_SECURE applied by MainActivity whenever this overlay is active.
 * - Reuses the existing Android WebView engine in a cleared ephemeral isolated session
 *   and stores directory/history exclusively encrypted under filesDir/adult_isolated/.
 */
@Composable
fun AdultModeScreen(
    security: AdultModeSecurityManager,
    isolatedStore: AdultIsolatedStore,
    isUnlocked: Boolean,
    onAuthenticated: () -> Unit,
    onLockAndClose: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Always lock immediately on Back press out of this screen
    BackHandler {
        onLockAndClose()
    }

    var activeBrowserUrl by remember { mutableStateOf<String?>(null) }

    // Clear ephemeral cache when leaving the screen
    DisposableEffect(Unit) {
        onDispose {
            isolatedStore.clearTempAndCache()
        }
    }

    if (!isUnlocked || !security.isSessionValid()) {
        RestrictedGateView(
            security = security,
            onUnlocked = onAuthenticated,
            onClose = onLockAndClose,
            onShowMessage = onShowMessage,
            modifier = modifier,
        )
        return
    }

    activeBrowserUrl?.let { targetUrl ->
        BackHandler {
            security.touchSessionActivity()
            activeBrowserUrl = null
        }
        IsolatedEphemeralBrowserView(
            initialUrl = targetUrl,
            security = security,
            isolatedStore = isolatedStore,
            onClose = {
                security.touchSessionActivity()
                activeBrowserUrl = null
            },
            onSessionExpired = onLockAndClose,
            modifier = modifier,
        )
        return
    }

    AdultModeConsoleView(
        security = security,
        isolatedStore = isolatedStore,
        onOpenSite = { site ->
            security.touchSessionActivity()
            if (AdultIsolatedStore.isSafeDirectoryUrl(site.url)) {
                activeBrowserUrl = site.url
            } else {
                onShowMessage("Blocked unsafe or non-HTTPS URL.")
            }
        },
        onLockAndClose = onLockAndClose,
        onShowMessage = onShowMessage,
        modifier = modifier,
    )
}

@Composable
private fun RestrictedGateView(
    security: AdultModeSecurityManager,
    onUnlocked: () -> Unit,
    onClose: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val eligibility = remember { security.evaluateEligibility() }
    val keyError = remember { security.keyInvalidatedError }
    val isConfigured = remember { security.isConfigured() }

    var credential by remember { mutableStateOf("") }
    var confirm18Plus by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    var showEmergencyResetDialog by remember { mutableStateOf(false) }

    val canUseBiometric = remember(isConfigured) {
        isConfigured &&
            security.isBiometricSecondFactorEnabled() &&
            activity != null &&
            BiometricManager.from(context).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
            ) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun launchBiometric() {
        if (activity == null) return
        val executor = ContextCompat.getMainExecutor(context)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    when (val grant = security.grantBiometricSession()) {
                        is AdultAuthResult.Success -> onUnlocked()
                        is AdultAuthResult.LockedOut -> authError = grant.message
                        is AdultAuthResult.Denied -> authError = grant.message
                        else -> authError = "Primary credential required."
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    authError = "Biometric unavailable — enter your primary credential."
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Restricted Access Verification")
            .setSubtitle("Additional factor required")
            .setNegativeButtonText("Use Credential")
            .build()
        runCatching { prompt.authenticate(info) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                IconButton(onClick = onClose, modifier = Modifier.testTag("restricted_gate_back")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
            }
            Spacer(Modifier.height(12.dp))
            KazisBrandLogo(size = 68.dp, cornerRadius = 18.dp)
            Spacer(Modifier.height(14.dp))
            // Intentionally neutral title — never exposes whether Adult Mode is enabled to unauthorized users
            Text(
                text = "Restricted Access Verification",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Protected module requiring device eligibility checks and strong authentication.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))

            if (keyError != null) {
                Surface(
                    color = RoseContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = keyError,
                        style = MaterialTheme.typography.bodySmall,
                        color = RoseError,
                        modifier = Modifier.padding(14.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            when (eligibility) {
                is AdultEligibilityResult.DeniedSupervised -> {
                    EligibilityBlockedCard(
                        title = "Access Denied",
                        reason = eligibility.reason,
                        testTag = "restricted_denied_supervised",
                    )
                }
                is AdultEligibilityResult.DeniedUnderage -> {
                    EligibilityBlockedCard(
                        title = "Access Denied",
                        reason = eligibility.reason,
                        testTag = "restricted_denied_underage",
                    )
                }
                is AdultEligibilityResult.DeniedUnavailable -> {
                    EligibilityBlockedCard(
                        title = "Verification Unavailable",
                        reason = eligibility.reason,
                        testTag = "restricted_denied_unavailable",
                    )
                }
                is AdultEligibilityResult.PendingExternalVerification -> {
                    Surface(
                        color = AmberContainer,
                        border = BorderStroke(1.dp, AmberPaused.copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("restricted_pending_verification"),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.Shield, contentDescription = null, tint = AmberPaused)
                                Text(
                                    text = "External Age Assurance Required",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = AmberPaused,
                                )
                            }
                            Text(
                                text = eligibility.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Fail-closed status: Restricted Mode remains disabled until a verified privacy-preserving HTTPS age-assurance provider confirms eligibility (18+). No ID documents, photos, or birthdates are stored by KazisTube.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Checkbox(checked = confirm18Plus, onCheckedChange = { confirm18Plus = it })
                        Text(
                            text = "I confirm I am at least 18 years old and understand self-confirmation alone does not unlock this module.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                is AdultEligibilityResult.VerifiedAdult -> {
                    OutlinedTextField(
                        value = credential,
                        onValueChange = {
                            credential = it
                            authError = null
                        },
                        label = { Text(if (isConfigured) "Module Credential" else "Create Strong Credential (8+ chars)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("restricted_credential_input"),
                    )
                    if (!isConfigured) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Checkbox(checked = confirm18Plus, onCheckedChange = { confirm18Plus = it })
                            Text(
                                text = "I explicitly confirm I am 18 years or older.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    authError?.let { msg ->
                        Spacer(Modifier.height(8.dp))
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = RoseError)
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            if (isConfigured) {
                                when (val res = security.authenticate(credential)) {
                                    is AdultAuthResult.Success -> {
                                        credential = ""
                                        onUnlocked()
                                    }
                                    is AdultAuthResult.LockedOut -> authError = res.message
                                    is AdultAuthResult.InvalidCredential -> authError = res.message
                                    is AdultAuthResult.Denied -> authError = res.message
                                    AdultAuthResult.NotConfigured -> authError = "Module is not configured."
                                }
                            } else {
                                val res = security.activateModule(credential, confirm18Plus)
                                res.onSuccess {
                                    credential = ""
                                    onUnlocked()
                                }.onFailure { err ->
                                    authError = err.message ?: "Activation denied."
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("restricted_submit_button"),
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (isConfigured) "Verify & Unlock" else "Enable Protected Module")
                    }
                    if (canUseBiometric) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { launchBiometric() },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Verify with Biometrics")
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f))
            TextButton(onClick = { showEmergencyResetDialog = true }) {
                Text("Disable & Wipe Module Data", color = RoseError)
            }
            Text(
                text = "Security notice: No PIN, hidden menu, or device check alone guarantees preventing unauthorized access on shared or rooted devices.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showEmergencyResetDialog) {
        AlertDialog(
            onDismissRequest = { showEmergencyResetDialog = false },
            title = { Text("Disable & Wipe Restricted Data?") },
            text = {
                Text("This permanently disables the restricted module and deletes its encrypted isolated data. There is no master password or recovery bypass for previously encrypted content.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseError),
                    onClick = {
                        security.emergencyResetAndWipe()
                        showEmergencyResetDialog = false
                        onShowMessage("Restricted module disabled and isolated data wiped.")
                        onClose()
                    },
                ) { Text("Disable & Wipe") }
            },
            dismissButton = {
                TextButton(onClick = { showEmergencyResetDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun EligibilityBlockedCard(title: String, reason: String, testTag: String) {
    Surface(
        color = RoseContainer,
        border = BorderStroke(1.dp, RoseError.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Block, contentDescription = null, tint = RoseError)
                Text(title, style = MaterialTheme.typography.titleSmall, color = RoseError)
            }
            Text(reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun AdultModeConsoleView(
    security: AdultModeSecurityManager,
    isolatedStore: AdultIsolatedStore,
    onOpenSite: (AdultDirectorySite) -> Unit,
    onLockAndClose: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var tab by remember { mutableIntStateOf(0) }
    var directory by remember { mutableStateOf(isolatedStore.getDirectorySites()) }
    var history by remember { mutableStateOf(isolatedStore.getHistory()) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showDisableDialog by remember { mutableStateOf(false) }
    var showChangePassDialog by remember { mutableStateOf(false) }
    var bioEnabled by remember { mutableStateOf(security.isBiometricSecondFactorEnabled()) }
    var timeoutSec by remember { mutableIntStateOf(security.getSessionTimeoutSec()) }

    val events = remember(tab) { security.getSecurityEvents().asReversed() }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onLockAndClose) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Lock and close")
            }
            KazisBrandLogo(size = 28.dp, cornerRadius = 7.dp, modifier = Modifier.padding(end = 8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Isolated 18+ Directory", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Encrypted • FLAG_SECURE active",
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldSuccess,
                )
            }
            IconButton(onClick = onLockAndClose, modifier = Modifier.testTag("adult_lock_now_button")) {
                Icon(Icons.Rounded.Lock, contentDescription = "Lock now", tint = MaterialTheme.colorScheme.primary)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = tab == 0, onClick = { tab = 0; security.touchSessionActivity() }, label = { Text("Directory (${directory.size})") })
            FilterChip(selected = tab == 1, onClick = { tab = 1; history = isolatedStore.getHistory(); security.touchSessionActivity() }, label = { Text("History (${history.size})") })
            FilterChip(selected = tab == 2, onClick = { tab = 2; security.touchSessionActivity() }, label = { Text("Security") })
        }

        when (tab) {
            0 -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Button(
                        onClick = { showAddDialog = true; security.touchSessionActivity() },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Validated HTTPS Site")
                    }
                }
                if (directory.isEmpty()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Your isolated directory is empty. Add legally accessible public HTTPS websites you own permission to visit. Sites are never opened automatically and never appear in the normal browser, Gallery, or Downloads.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                } else {
                    items(directory, key = { it.id }) { site ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onOpenSite(site) },
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Rounded.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(site.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(site.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(
                                    onClick = {
                                        isolatedStore.removeDirectorySite(site.id)
                                        directory = isolatedStore.getDirectorySites()
                                    },
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove site", tint = RoseError)
                                }
                            }
                        }
                    }
                }
            }

            1 -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    OutlinedButton(
                        onClick = {
                            isolatedStore.clearHistory()
                            history = emptyList()
                            onShowMessage("Isolated history cleared.")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear Isolated History")
                    }
                }
                items(history, key = { it.id }) { item ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(item.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            else -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Biometric Second Factor", style = MaterialTheme.typography.titleSmall)
                                    Text("Primary credential always required after lockout or invalidation", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Switch(
                                    checked = bioEnabled,
                                    onCheckedChange = {
                                        security.setBiometricSecondFactor(it)
                                        bioEnabled = it
                                    },
                                )
                            }
                            Text("Session Auto-Lock Timeout", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(0 to "Immediate", 60 to "1m", 120 to "2m", 300 to "5m").forEach { (sec, label) ->
                                    FilterChip(
                                        selected = timeoutSec == sec,
                                        onClick = {
                                            security.setSessionTimeoutSec(sec)
                                            timeoutSec = sec
                                        },
                                        label = { Text(label) },
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = { showChangePassDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Change Credential")
                            }
                            Button(
                                colors = ButtonDefaults.buttonColors(containerColor = RoseError),
                                onClick = { showDisableDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("adult_disable_button"),
                            ) {
                                Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Disable Adult Mode")
                            }
                        }
                    }
                }
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = EmeraldSuccess, modifier = Modifier.size(18.dp))
                                Text("Security Audit Events (Zero Secrets)", style = MaterialTheme.typography.titleSmall)
                            }
                            Text(
                                "Isolated encrypted storage: ${UrlAndFormatUtils.formatBytes(isolatedStore.getIsolatedStorageBytes())}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            events.take(15).forEach { ev ->
                                KazisBadgePill(
                                    text = "${ev.eventCode}",
                                    containerColor = EmeraldContainer.copy(alpha = 0.45f),
                                    contentColor = EmeraldSuccess,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var siteTitle by remember { mutableStateOf("") }
        var siteUrl by remember { mutableStateOf("https://") }
        var addErr by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Isolated HTTPS Site") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = siteTitle, onValueChange = { siteTitle = it }, label = { Text("Label") }, singleLine = true)
                    OutlinedTextField(value = siteUrl, onValueChange = { siteUrl = it; addErr = null }, label = { Text("HTTPS URL") }, singleLine = true)
                    addErr?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = RoseError) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val res = isolatedStore.addDirectorySite(siteTitle, siteUrl)
                    res.onSuccess {
                        directory = isolatedStore.getDirectorySites()
                        showAddDialog = false
                    }.onFailure { addErr = it.message }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } },
        )
    }

    if (showChangePassDialog) {
        var current by remember { mutableStateOf("") }
        var next by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showChangePassDialog = false },
            title = { Text("Change Credential") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = current, onValueChange = { current = it; err = null }, label = { Text("Current Credential") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    OutlinedTextField(value = next, onValueChange = { next = it; err = null }, label = { Text("New Credential (8+ chars)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    err?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = RoseError) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    security.changeCredential(current, next).onSuccess {
                        showChangePassDialog = false
                        onShowMessage("Credential updated — please sign in again.")
                        onLockAndClose()
                    }.onFailure { err = it.message }
                }) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { showChangePassDialog = false }) { Text("Cancel") } },
        )
    }

    if (showDisableDialog) {
        AlertDialog(
            onDismissRequest = { showDisableDialog = false },
            title = { Text("Disable Adult Mode?") },
            text = { Text("Access will be locked immediately and all isolated encrypted data can be permanently wiped.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseError),
                    onClick = {
                        security.disableModule(wipeIsolatedData = true)
                        showDisableDialog = false
                        onShowMessage("Adult Mode disabled and isolated data wiped.")
                        onLockAndClose()
                    },
                ) { Text("Disable & Wipe Data") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showDisableDialog = false }) { Text("Cancel") }
                    TextButton(onClick = {
                        security.disableModule(wipeIsolatedData = false)
                        showDisableDialog = false
                        onShowMessage("Adult Mode disabled.")
                        onLockAndClose()
                    }) { Text("Disable Only") }
                }
            },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun IsolatedEphemeralBrowserView(
    initialUrl: String,
    security: AdultModeSecurityManager,
    isolatedStore: AdultIsolatedStore,
    onClose: () -> Unit,
    onSessionExpired: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(Unit) {
        if (!security.isSessionValid()) onSessionExpired()
    }

    DisposableEffect(Unit) {
        onDispose {
            // Wipe ephemeral cookies, storage, cache, and safely destroy WebView on exit
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                WebStorage.getInstance().deleteAllData()
                webViewRef?.apply {
                    (parent as? ViewGroup)?.removeView(this)
                    stopLoading()
                    onPause()
                    clearCache(true)
                    clearHistory()
                    clearFormData()
                    webChromeClient = null
                    webViewClient = WebViewClient()
                    removeAllViews()
                    destroy()
                }
            }
            webViewRef = null
            isolatedStore.clearTempAndCache()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to isolated directory")
                }
                Icon(Icons.Rounded.Security, contentDescription = null, tint = EmeraldSuccess, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Isolated Ephemeral Session",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        runCatching { setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true) }
                    }
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = false
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        allowFileAccess = false
                        allowContentAccess = false
                        javaScriptCanOpenWindowsAutomatically = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            safeBrowsingEnabled = true
                        }
                    }
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            if (!security.isSessionValid()) {
                                onSessionExpired()
                                return true
                            }
                            val url = request?.url?.toString() ?: return true
                            return !AdultIsolatedStore.isSafeDirectoryUrl(url)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            if (security.isSessionValid() && !url.isNullOrBlank() && AdultIsolatedStore.isSafeDirectoryUrl(url)) {
                                isolatedStore.recordHistory(view?.title.orEmpty(), url)
                            }
                        }

                        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                            handler?.cancel()
                        }

                        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                            runCatching {
                                (view?.parent as? ViewGroup)?.removeView(view)
                                view?.destroy()
                            }
                            onClose()
                            return true
                        }
                    }
                    if (AdultIsolatedStore.isSafeDirectoryUrl(initialUrl)) {
                        loadUrl(initialUrl)
                    }
                }.also { webViewRef = it }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )
    }
}
