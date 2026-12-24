package com.example.ui.screens

import android.annotation.SuppressLint
import android.app.DatePickerDialog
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.adult.AdultAuthResult
import com.example.adult.AdultDirectorySite
import com.example.adult.AdultEligibilityResult
import com.example.adult.AdultIsolatedStore
import com.example.adult.AdultModeSecurityManager
import com.example.adult.AdultRegistrationDraft
import com.example.adult.AdultRegistrationOutcome
import com.example.ui.components.KazisBadgePill
import com.example.ui.components.KazisBrandLogo
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberPaused
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.RoseContainer
import com.example.ui.theme.RoseError
import com.example.util.UrlAndFormatUtils
import java.util.Calendar
import java.util.Locale

private val ADULT_SURFACE_BG = Color(0xFF0D0812)
private val ADULT_ACCENT_GRADIENT = listOf(Color(0xFF231026), Color(0xFF0D0812))

/**
 * Optional, hidden, fail-closed, strongly protected Adult Mode (18+).
 *
 * - Visually separated from the normal KazisTube Home/Browser experience.
 * - Includes a full protected registration screen (Full Name, Date of Birth with live
 *   auto-calculated age, optional Father's Name, Create/Confirm Adult Mode PIN) while
 *   honestly enforcing fail-closed external age assurance (no self-declared bypass).
 * - When enabled & authenticated via a verified age-assurance provider + strong PIN,
 *   provides isolated encrypted Directory, Bookmarks, History, Downloads, and Ephemeral Browser.
 * - Protected by FLAG_SECURE in MainActivity whenever this overlay is active.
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
    BackHandler { onLockAndClose() }

    var activeBrowserUrl by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { isolatedStore.clearTempAndCache() }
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
            onShowMessage = onShowMessage,
            modifier = modifier,
        )
        return
    }

    AdultModeConsoleView(
        security = security,
        isolatedStore = isolatedStore,
        onOpenSite = { url ->
            security.touchSessionActivity()
            if (AdultIsolatedStore.isSafeDirectoryUrl(url)) {
                activeBrowserUrl = url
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
    var registeredPending by remember { mutableStateOf(security.isRegisteredPendingAssurance()) }

    // Unlock form state (when already enabled & verified)
    var loginPin by remember { mutableStateOf("") }
    var authError by remember { mutableStateOf<String?>(null) }

    // Registration form state
    var fullName by remember { mutableStateOf("") }
    var dobIso by remember { mutableStateOf("") }
    var fatherName by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var regError by remember { mutableStateOf<String?>(null) }
    var regStatusMessage by remember { mutableStateOf<String?>(null) }
    var showEmergencyResetDialog by remember { mutableStateOf(false) }

    val calculatedAge = remember(dobIso) {
        if (dobIso.isBlank()) null else AdultModeSecurityManager.calculateAgeYears(dobIso)
    }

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
                        else -> authError = "Primary PIN required."
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    authError = "Biometric unavailable — enter your Adult Mode PIN."
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Restricted Access Verification")
            .setSubtitle("Biometric second factor")
            .setNegativeButtonText("Use PIN")
            .build()
        runCatching { prompt.authenticate(info) }
    }

    fun openDobPicker() {
        val cal = Calendar.getInstance()
        val startYear = cal.get(Calendar.YEAR) - 25
        val startMonth = cal.get(Calendar.MONTH)
        val startDay = cal.get(Calendar.DAY_OF_MONTH)
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                dobIso = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, dayOfMonth)
                regError = null
            },
            startYear,
            startMonth,
            startDay,
        ).apply {
            datePicker.maxDate = System.currentTimeMillis()
            show()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(ADULT_ACCENT_GRADIENT)),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose, modifier = Modifier.testTag("restricted_gate_back")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Spacer(Modifier.weight(1f))
                KazisBadgePill(
                    text = "ISOLATED • 18+",
                    containerColor = RoseContainer,
                    contentColor = RoseError,
                )
            }

            Spacer(Modifier.height(8.dp))
            KazisBrandLogo(size = 64.dp, cornerRadius = 18.dp)
            Spacer(Modifier.height(12.dp))
            Text(
                text = if (isConfigured) "Restricted Access Unlock" else "Adult Mode Registration (18+)",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (isConfigured) {
                    "Enter your separate Adult Mode PIN to access the isolated encrypted directory."
                } else {
                    "Disabled by default. Complete profile registration, 18+ eligibility checks, and separate PIN setup."
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFBDB4CE),
            )
            Spacer(Modifier.height(16.dp))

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

            when {
                eligibility is AdultEligibilityResult.DeniedSupervised -> {
                    EligibilityBlockedCard(
                        title = "Blocked by Parental / Device Controls",
                        reason = eligibility.reason,
                        testTag = "restricted_denied_supervised",
                    )
                }
                eligibility is AdultEligibilityResult.DeniedUnderage -> {
                    EligibilityBlockedCard(
                        title = "Access Denied — Under 18",
                        reason = eligibility.reason,
                        testTag = "restricted_denied_underage",
                    )
                }
                eligibility is AdultEligibilityResult.DeniedUnavailable -> {
                    EligibilityBlockedCard(
                        title = "Age Verification Unavailable",
                        reason = eligibility.reason,
                        testTag = "restricted_denied_unavailable",
                    )
                }
                isConfigured && eligibility is AdultEligibilityResult.VerifiedAdult -> {
                    // Existing enabled user login screen
                    OutlinedTextField(
                        value = loginPin,
                        onValueChange = {
                            loginPin = it
                            authError = null
                        },
                        label = { Text("Adult Mode PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("restricted_credential_input"),
                    )
                    authError?.let { msg ->
                        Spacer(Modifier.height(8.dp))
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = RoseError)
                    }
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = {
                            when (val res = security.authenticate(loginPin)) {
                                is AdultAuthResult.Success -> {
                                    loginPin = ""
                                    onUnlocked()
                                }
                                is AdultAuthResult.LockedOut -> {
                                    loginPin = ""
                                    authError = res.message
                                }
                                is AdultAuthResult.InvalidCredential -> {
                                    loginPin = ""
                                    authError = res.message
                                }
                                is AdultAuthResult.Denied -> authError = res.message
                                AdultAuthResult.NotConfigured -> authError = "Module is not configured."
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
                        Text("Verify PIN & Unlock")
                    }
                    if (canUseBiometric) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { launchBiometric() },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                        ) {
                            Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Verify with Biometrics")
                        }
                    }
                }
                else -> {
                    // Full Dedicated Registration & Activation Form (shown both before & while awaiting external age assurance)
                    if (registeredPending) {
                        Surface(
                            color = AmberContainer,
                            border = BorderStroke(1.dp, AmberPaused.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("restricted_pending_verification"),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = AmberPaused)
                                    Text(
                                        text = "Registration Saved — Pending Age Assurance",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = AmberPaused,
                                    )
                                }
                                Text(
                                    text = regStatusMessage
                                        ?: "Your encrypted profile and salted PIN hash are stored safely, but Adult Mode stays DISABLED until a real privacy-preserving HTTPS age-assurance provider verifies eligibility (18+). No self-declared DOB or PIN bypass exists.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFE7DFEE),
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    } else if (eligibility is AdultEligibilityResult.PendingExternalVerification) {
                        Surface(
                            color = AmberContainer,
                            border = BorderStroke(1.dp, AmberPaused.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("restricted_pending_verification"),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = AmberPaused)
                                    Text(
                                        text = "Fail-Closed Age Assurance Policy",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = AmberPaused,
                                    )
                                }
                                Text(
                                    text = "Full Name, Father's Name, and self-declared Date of Birth are never accepted alone as legal proof of age. No ID documents or photos are collected by KazisTube. Adult Mode stays disabled until external age verification passes.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFE7DFEE),
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                    }

                    // Registration Fields Card
                    Surface(
                        color = Color(0xFF171022),
                        border = BorderStroke(1.dp, Color(0xFF332645)),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "Owner Registration Details",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )

                            OutlinedTextField(
                                value = fullName,
                                onValueChange = { fullName = it; regError = null },
                                label = { Text("Full Name (Optional)") },
                                supportingText = { Text("Stored encrypted only as your local profile label — not proof of age.") },
                                leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().testTag("adult_reg_full_name"),
                            )

                            OutlinedTextField(
                                value = dobIso,
                                onValueChange = { dobIso = it; regError = null },
                                label = { Text("Date of Birth (YYYY-MM-DD)") },
                                placeholder = { Text("e.g. 1998-05-20") },
                                supportingText = {
                                    Text("Used only to calculate age automatically. Raw date of birth is never saved to disk.")
                                },
                                leadingIcon = { Icon(Icons.Rounded.CalendarMonth, contentDescription = null) },
                                trailingIcon = {
                                    IconButton(onClick = { openDobPicker() }, modifier = Modifier.testTag("adult_reg_dob_picker")) {
                                        Icon(Icons.Rounded.CalendarMonth, contentDescription = "Pick date of birth")
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().testTag("adult_reg_dob"),
                            )

                            // Live auto-calculated age indicator
                            if (dobIso.isNotBlank()) {
                                val ageBadgeColor = when {
                                    calculatedAge == null -> AmberPaused
                                    calculatedAge >= AdultModeSecurityManager.MINIMUM_AGE_YEARS -> EmeraldSuccess
                                    else -> RoseError
                                }
                                val ageBadgeBg = when {
                                    calculatedAge == null -> AmberContainer
                                    calculatedAge >= AdultModeSecurityManager.MINIMUM_AGE_YEARS -> EmeraldContainer
                                    else -> RoseContainer
                                }
                                val ageLabel = when {
                                    calculatedAge == null -> "Invalid date format (use YYYY-MM-DD)"
                                    calculatedAge >= AdultModeSecurityManager.MINIMUM_AGE_YEARS -> "Calculated Age: $calculatedAge years (18+ eligible)"
                                    else -> "Calculated Age: $calculatedAge years — Under 18 (Access denied)"
                                }
                                Surface(
                                    color = ageBadgeBg,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth().testTag("adult_reg_calculated_age"),
                                ) {
                                    Text(
                                        text = ageLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ageBadgeColor,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = fatherName,
                                onValueChange = { fatherName = it; regError = null },
                                label = { Text("Father's Name (Optional)") },
                                supportingText = { Text("Optional profile field only — NEVER treated as proof of age.") },
                                leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().testTag("adult_reg_father_name"),
                            )

                            OutlinedTextField(
                                value = newPin,
                                onValueChange = { newPin = it; regError = null },
                                label = { Text("Create Adult Mode PIN (6–16 chars)") },
                                supportingText = { Text("Separate from Private Store PIN. Stored only as a salted PBKDF2 hash — never shown again.") },
                                leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().testTag("adult_reg_pin"),
                            )

                            OutlinedTextField(
                                value = confirmPin,
                                onValueChange = { confirmPin = it; regError = null },
                                label = { Text("Confirm Adult Mode PIN") },
                                supportingText = {
                                    if (confirmPin.isNotEmpty() && newPin != confirmPin) {
                                        Text("PINs do not match", color = RoseError)
                                    } else {
                                        Text("Re-enter the same PIN to confirm.")
                                    }
                                },
                                leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().testTag("adult_reg_confirm_pin"),
                            )

                            regError?.let { err ->
                                Surface(
                                    color = RoseContainer,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = RoseError,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    val draft = AdultRegistrationDraft(
                                        fullName = fullName,
                                        dateOfBirthIso = dobIso,
                                        fatherName = fatherName,
                                        pin = newPin,
                                        confirmPin = confirmPin,
                                    )
                                    security.registerProfileAndPin(draft)
                                        .onSuccess { outcome ->
                                            newPin = ""
                                            confirmPin = ""
                                            when (outcome) {
                                                is AdultRegistrationOutcome.Activated -> {
                                                    onShowMessage("Adult Mode registered and activated.")
                                                    onUnlocked()
                                                }
                                                is AdultRegistrationOutcome.PendingExternalAssurance -> {
                                                    registeredPending = true
                                                    regStatusMessage = "Age calculated: ${outcome.calculatedAge}. ${outcome.reason}"
                                                    onShowMessage("Registration saved safely. External age verification still required.")
                                                }
                                            }
                                        }
                                        .onFailure { err ->
                                            regError = err.message ?: "Registration denied."
                                        }
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("adult_register_submit_button"),
                            ) {
                                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (eligibility is AdultEligibilityResult.VerifiedAdult) {
                                        "Register & Enable Adult Mode"
                                    } else {
                                        "Submit Registration & Check Eligibility"
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { showEmergencyResetDialog = true }) {
                Text("Disable & Wipe Module Data", color = RoseError)
            }
            Text(
                text = "Child safety notice: No PIN, hidden screen, or self-declared birthday alone guarantees preventing minors from accessing restricted content.",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF9F95B3),
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
    }

    if (showEmergencyResetDialog) {
        AlertDialog(
            onDismissRequest = { showEmergencyResetDialog = false },
            title = { Text("Disable & Wipe Adult Mode Data?") },
            text = {
                Text("This permanently disables Adult Mode and wipes all encrypted registration, directory, bookmarks, history, and isolated downloads. There is no universal master password or recovery bypass.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseError),
                    onClick = {
                        security.emergencyResetAndWipe()
                        registeredPending = false
                        regStatusMessage = null
                        showEmergencyResetDialog = false
                        onShowMessage("Adult Mode disabled and isolated data wiped.")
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
        border = BorderStroke(1.dp, RoseError.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Block, contentDescription = null, tint = RoseError)
                Text(title, style = MaterialTheme.typography.titleSmall, color = RoseError, fontWeight = FontWeight.Bold)
            }
            Text(reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun AdultModeConsoleView(
    security: AdultModeSecurityManager,
    isolatedStore: AdultIsolatedStore,
    onOpenSite: (String) -> Unit,
    onLockAndClose: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var tab by remember { mutableIntStateOf(0) }
    var directory by remember { mutableStateOf(isolatedStore.getDirectorySites()) }
    var bookmarks by remember { mutableStateOf(isolatedStore.getBookmarks()) }
    var history by remember { mutableStateOf(isolatedStore.getHistory()) }
    var downloads by remember { mutableStateOf(isolatedStore.getIsolatedDownloads()) }
    var selectedCategory by remember { mutableStateOf("All") }
    var searchQuery by remember { mutableStateOf("") }

    var showAddDialog by remember { mutableStateOf(false) }
    var editSiteTarget by remember { mutableStateOf<AdultDirectorySite?>(null) }
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showDisableDialog by remember { mutableStateOf(false) }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var bioEnabled by remember { mutableStateOf(security.isBiometricSecondFactorEnabled()) }
    var timeoutSec by remember { mutableIntStateOf(security.getSessionTimeoutSec()) }

    var profile by remember { mutableStateOf(security.getAuthenticatedProfileSummary()) }
    val events = remember(tab) { security.getSecurityEvents().asReversed() }
    val filteredDirectory = remember(directory, selectedCategory, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        directory.filter { site ->
            val catOk = selectedCategory == "All" || site.category.equals(selectedCategory, ignoreCase = true)
            val qOk = q.isEmpty() || site.title.lowercase(Locale.ROOT).contains(q) || site.url.lowercase(Locale.ROOT).contains(q)
            catOk && qOk
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ADULT_SURFACE_BG),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.horizontalGradient(listOf(Color(0xFF281229), Color(0xFF130B1B))))
                .padding(horizontal = 6.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onLockAndClose) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Lock and close", tint = Color.White)
            }
            KazisBrandLogo(size = 28.dp, cornerRadius = 7.dp, modifier = Modifier.padding(end = 8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Isolated 18+ Directory", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
                Text(
                    text = buildString {
                        append("Encrypted • FLAG_SECURE")
                        if (!profile?.fullName.isNullOrBlank()) append(" • ${profile!!.fullName}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldSuccess,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onLockAndClose, modifier = Modifier.testTag("adult_lock_now_button")) {
                Icon(Icons.Rounded.Lock, contentDescription = "Lock now", tint = RoseError)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = tab == 0, onClick = { tab = 0; security.touchSessionActivity() }, label = { Text("Directory (${directory.size})") })
            FilterChip(selected = tab == 1, onClick = { tab = 1; bookmarks = isolatedStore.getBookmarks(); security.touchSessionActivity() }, label = { Text("Bookmarks (${bookmarks.size})") })
            FilterChip(selected = tab == 2, onClick = { tab = 2; history = isolatedStore.getHistory(); security.touchSessionActivity() }, label = { Text("History (${history.size})") })
            FilterChip(selected = tab == 3, onClick = { tab = 3; downloads = isolatedStore.getIsolatedDownloads(); security.touchSessionActivity() }, label = { Text("Downloads (${downloads.size})") })
            FilterChip(selected = tab == 4, onClick = { tab = 4; security.touchSessionActivity() }, label = { Text("Security") })
        }

        when (tab) {
            0 -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Filter directory…") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        (listOf("All") + AdultIsolatedStore.CATEGORIES).forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat; security.touchSessionActivity() },
                                label = { Text(cat) },
                            )
                        }
                    }
                }
                item {
                    Button(
                        onClick = { showAddDialog = true; security.touchSessionActivity() },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("adult_add_site_button"),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Validated HTTPS Website")
                    }
                }
                if (filteredDirectory.isEmpty()) {
                    item {
                        Surface(
                            color = Color(0xFF171022),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "For legal compliance and child safety, no third-party explicit websites or copyrighted logos are preloaded. Add verified, legally accessible HTTPS entries above. Entries open only when tapped and never appear in the normal browser, Home Page, Gallery, or Downloads.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFBFB5D0),
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                } else {
                    items(filteredDirectory, key = { it.id }) { site ->
                        val isBookmarked = bookmarks.any { it.url.equals(site.url, ignoreCase = true) }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFF181124),
                            border = BorderStroke(1.dp, Color(0xFF332645)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onOpenSite(site.url) },
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    // Original monogram badge (never embeds unauthorized third-party logos)
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFF3E1C41)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = AdultIsolatedStore.extractMonogram(site.title, site.url),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = RoseError,
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(site.title, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(site.url, style = MaterialTheme.typography.bodySmall, color = Color(0xFFB3A7C7), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    KazisBadgePill(
                                        text = site.category,
                                        containerColor = Color(0xFF281C3A),
                                        contentColor = Color(0xFFD6B9F2),
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(
                                        onClick = {
                                            isolatedStore.toggleBookmark(site.title, site.url, site.category)
                                            bookmarks = isolatedStore.getBookmarks()
                                        },
                                        modifier = Modifier.testTag("adult_site_bookmark_${site.id}"),
                                    ) {
                                        Icon(
                                            if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                            contentDescription = if (isBookmarked) "Remove bookmark" else "Bookmark site",
                                            tint = if (isBookmarked) MaterialTheme.colorScheme.primary else Color(0xFFB3A7C7),
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            security.touchSessionActivity()
                                            editSiteTarget = site
                                        },
                                        modifier = Modifier.testTag("adult_site_edit_${site.id}"),
                                    ) {
                                        Icon(
                                            Icons.Rounded.Edit,
                                            contentDescription = "Edit site",
                                            tint = Color(0xFFD6B9F2),
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            isolatedStore.removeDirectorySite(site.id)
                                            directory = isolatedStore.getDirectorySites()
                                        },
                                        modifier = Modifier.testTag("adult_site_delete_${site.id}"),
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove site", tint = RoseError)
                                    }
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
                if (bookmarks.isEmpty()) {
                    item {
                        Text(
                            "No isolated bookmarks saved yet. Bookmark sites from the Directory or isolated browser.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFB3A7C7),
                        )
                    }
                } else {
                    items(bookmarks, key = { it.id }) { bm ->
                        Surface(
                            color = Color(0xFF181124),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onOpenSite(bm.url) },
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(bm.title, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(bm.url, style = MaterialTheme.typography.bodySmall, color = Color(0xFFB3A7C7), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconButton(onClick = {
                                    isolatedStore.removeBookmark(bm.id)
                                    bookmarks = isolatedStore.getBookmarks()
                                }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove bookmark", tint = RoseError)
                                }
                            }
                        }
                    }
                }
            }

            2 -> LazyColumn(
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
                if (history.isEmpty()) {
                    item {
                        Text(
                            "Isolated history is empty and never shared with the normal browser.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFB3A7C7),
                        )
                    }
                } else {
                    items(history, key = { it.id }) { item ->
                        Surface(
                            color = Color(0xFF181124),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onOpenSite(item.url) },
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.url, style = MaterialTheme.typography.bodySmall, color = Color(0xFFB3A7C7), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            3 -> LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    OutlinedButton(
                        onClick = {
                            isolatedStore.clearIsolatedDownloads()
                            downloads = emptyList()
                            onShowMessage("Isolated downloads cleared.")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear Isolated Downloads")
                    }
                }
                if (downloads.isEmpty()) {
                    item {
                        Text(
                            "No isolated downloads stored. Files inside adult_isolated/downloads/ stay excluded from MediaStore, Gallery, and normal Downloads.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFB3A7C7),
                        )
                    }
                } else {
                    items(downloads, key = { it.fileName }) { dl ->
                        Surface(
                            color = Color(0xFF181124),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.InsertDriveFile, contentDescription = null, tint = Color(0xFFD6B9F2))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(dl.fileName, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(UrlAndFormatUtils.formatBytes(dl.sizeBytes), style = MaterialTheme.typography.bodySmall, color = Color(0xFFB3A7C7))
                                }
                                IconButton(onClick = {
                                    isolatedStore.deleteIsolatedDownload(dl.fileName)
                                    downloads = isolatedStore.getIsolatedDownloads()
                                }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete isolated download", tint = RoseError)
                                }
                            }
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
                        color = Color(0xFF181124),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color(0xFF332645)),
                        modifier = Modifier.fillMaxWidth().testTag("adult_saved_profile_card"),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.Person, contentDescription = null, tint = Color(0xFFD6B9F2))
                                    Text("Saved Owner Profile", style = MaterialTheme.typography.titleSmall, color = Color.White, fontWeight = FontWeight.Bold)
                                }
                                TextButton(
                                    onClick = {
                                        security.touchSessionActivity()
                                        showEditProfileDialog = true
                                    },
                                    modifier = Modifier.testTag("adult_edit_profile_button"),
                                ) {
                                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Edit")
                                }
                            }
                            Text(
                                text = "Full Name: ${profile?.fullName?.ifBlank { "Not set" } ?: "Not set"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFE7DFEE),
                            )
                            Text(
                                text = "Father's Name: ${profile?.fatherName?.ifBlank { "Not set" } ?: "Not set"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFB3A7C7),
                            )
                            Text(
                                text = "Encrypted at rest. Raw Date of Birth and plaintext PIN are never persisted.",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF9F95B3),
                            )
                        }
                    }
                }
                item {
                    Surface(
                        color = Color(0xFF181124),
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
                                    Text("Biometric Second Factor", style = MaterialTheme.typography.titleSmall, color = Color.White)
                                    Text("Primary PIN always required after lockout or key invalidation", style = MaterialTheme.typography.bodySmall, color = Color(0xFFB3A7C7))
                                }
                                Switch(
                                    checked = bioEnabled,
                                    onCheckedChange = {
                                        security.setBiometricSecondFactor(it)
                                        bioEnabled = it
                                    },
                                )
                            }
                            Text("Session Auto-Lock Timeout", style = MaterialTheme.typography.titleSmall, color = Color.White)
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
                                onClick = { showChangePinDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Change Adult Mode PIN")
                            }
                            Button(
                                colors = ButtonDefaults.buttonColors(containerColor = RoseError),
                                onClick = { showDisableDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().testTag("adult_disable_button"),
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
                        color = Color(0xFF181124),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = EmeraldSuccess, modifier = Modifier.size(18.dp))
                                Text("Security Audit Events (Zero Secrets)", style = MaterialTheme.typography.titleSmall, color = Color.White)
                            }
                            Text(
                                "Isolated encrypted storage: ${UrlAndFormatUtils.formatBytes(isolatedStore.getIsolatedStorageBytes())}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFB3A7C7),
                            )
                            events.take(15).forEach { ev ->
                                KazisBadgePill(
                                    text = ev.eventCode,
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
        var siteCategory by remember { mutableStateOf(AdultIsolatedStore.CATEGORIES.first()) }
        var addErr by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Isolated HTTPS Site") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = siteTitle, onValueChange = { siteTitle = it }, label = { Text("Website Name") }, singleLine = true)
                    OutlinedTextField(value = siteUrl, onValueChange = { siteUrl = it; addErr = null }, label = { Text("HTTPS URL") }, singleLine = true)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AdultIsolatedStore.CATEGORIES.forEach { cat ->
                            FilterChip(
                                selected = siteCategory == cat,
                                onClick = { siteCategory = cat },
                                label = { Text(cat) },
                            )
                        }
                    }
                    addErr?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = RoseError) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    isolatedStore.addDirectorySite(siteTitle, siteUrl, siteCategory)
                        .onSuccess {
                            directory = isolatedStore.getDirectorySites()
                            showAddDialog = false
                        }
                        .onFailure { addErr = it.message }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAddDialog = false }) { Text("Cancel") } },
        )
    }

    editSiteTarget?.let { target ->
        var siteTitle by remember(target.id) { mutableStateOf(target.title) }
        var siteUrl by remember(target.id) { mutableStateOf(target.url) }
        var siteCategory by remember(target.id) { mutableStateOf(target.category) }
        var editErr by remember(target.id) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editSiteTarget = null },
            title = { Text("Edit Isolated HTTPS Site") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = siteTitle, onValueChange = { siteTitle = it }, label = { Text("Website Name") }, singleLine = true)
                    OutlinedTextField(value = siteUrl, onValueChange = { siteUrl = it; editErr = null }, label = { Text("HTTPS URL") }, singleLine = true)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AdultIsolatedStore.CATEGORIES.forEach { cat ->
                            FilterChip(
                                selected = siteCategory == cat,
                                onClick = { siteCategory = cat },
                                label = { Text(cat) },
                            )
                        }
                    }
                    editErr?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = RoseError) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    isolatedStore.updateDirectorySite(target.id, siteTitle, siteUrl, siteCategory)
                        .onSuccess {
                            directory = isolatedStore.getDirectorySites()
                            editSiteTarget = null
                            onShowMessage("Directory entry updated.")
                        }
                        .onFailure { editErr = it.message }
                }) { Text("Save Changes") }
            },
            dismissButton = { TextButton(onClick = { editSiteTarget = null }) { Text("Cancel") } },
        )
    }

    if (showEditProfileDialog) {
        var editFullName by remember { mutableStateOf(profile?.fullName.orEmpty()) }
        var editFatherName by remember { mutableStateOf(profile?.fatherName.orEmpty()) }
        var profileErr by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showEditProfileDialog = false },
            title = { Text("Edit Saved Profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editFullName,
                        onValueChange = { editFullName = it; profileErr = null },
                        label = { Text("Full Name (Optional)") },
                        singleLine = true,
                        modifier = Modifier.testTag("adult_edit_profile_full_name"),
                    )
                    OutlinedTextField(
                        value = editFatherName,
                        onValueChange = { editFatherName = it; profileErr = null },
                        label = { Text("Father's Name (Optional)") },
                        singleLine = true,
                        modifier = Modifier.testTag("adult_edit_profile_father_name"),
                    )
                    Text(
                        text = "Profile labels stay encrypted locally and are never treated as proof of age.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFB3A7C7),
                    )
                    profileErr?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = RoseError) }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        security.updateProfile(editFullName, editFatherName)
                            .onSuccess { updated ->
                                profile = updated
                                showEditProfileDialog = false
                                onShowMessage("Profile updated.")
                            }
                            .onFailure { profileErr = it.message }
                    },
                    modifier = Modifier.testTag("adult_edit_profile_save_button"),
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showEditProfileDialog = false }) { Text("Cancel") } },
        )
    }

    if (showChangePinDialog) {
        var current by remember { mutableStateOf("") }
        var next by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showChangePinDialog = false },
            title = { Text("Change Adult Mode PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = current, onValueChange = { current = it; err = null }, label = { Text("Current PIN") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    OutlinedTextField(value = next, onValueChange = { next = it; err = null }, label = { Text("New Strong PIN (8+ chars)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    err?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = RoseError) }
                }
            },
            confirmButton = {
                Button(onClick = {
                    security.changeCredential(current, next)
                        .onSuccess {
                            showChangePinDialog = false
                            onShowMessage("PIN updated — please sign in again.")
                            onLockAndClose()
                        }
                        .onFailure { err = it.message }
                }) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { showChangePinDialog = false }) { Text("Cancel") } },
        )
    }

    if (showDisableDialog) {
        AlertDialog(
            onDismissRequest = { showDisableDialog = false },
            title = { Text("Disable Adult Mode?") },
            text = { Text("Access will lock immediately and all isolated encrypted directory, bookmarks, history, and downloads can be permanently wiped.") },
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
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var currentTitle by remember { mutableStateOf("") }
    var isBookmarked by remember {
        mutableStateOf(isolatedStore.getBookmarks().any { it.url.equals(initialUrl, ignoreCase = true) })
    }

    LaunchedEffect(Unit) {
        if (!security.isSessionValid()) onSessionExpired()
    }

    DisposableEffect(Unit) {
        onDispose {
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
        Surface(color = Color(0xFF1A0E22), tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to isolated directory", tint = Color.White)
                }
                Icon(Icons.Rounded.Security, contentDescription = null, tint = EmeraldSuccess, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Isolated Ephemeral Session",
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = {
                    if (AdultIsolatedStore.isSafeDirectoryUrl(currentUrl)) {
                        isolatedStore.toggleBookmark(currentTitle, currentUrl).onSuccess { added ->
                            isBookmarked = added
                            onShowMessage(if (added) "Saved to isolated bookmarks." else "Removed from isolated bookmarks.")
                        }
                    }
                }) {
                    Icon(
                        if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (isBookmarked) "Remove bookmark" else "Save bookmark",
                        tint = if (isBookmarked) MaterialTheme.colorScheme.primary else Color.White,
                    )
                }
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
                                currentUrl = url
                                currentTitle = view?.title.orEmpty()
                                isBookmarked = isolatedStore.getBookmarks().any { it.url.equals(url, ignoreCase = true) }
                                isolatedStore.recordHistory(currentTitle, url)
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
