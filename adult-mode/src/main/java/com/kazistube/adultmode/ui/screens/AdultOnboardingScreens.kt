package com.kazistube.adultmode.ui.screens

import android.app.DatePickerDialog
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.kazistube.adultmode.data.AdultAuthResult
import com.kazistube.adultmode.data.AdultBrowserIsolationStatus
import com.kazistube.adultmode.data.AdultEligibilityResult
import com.kazistube.adultmode.data.AdultRegistrationDraft
import com.kazistube.adultmode.data.AdultRegistrationOutcome
import com.kazistube.adultmode.security.AdultModeSecurityManager
import com.kazistube.adultmode.security.EmailOtpSendResult
import com.kazistube.adultmode.security.EmailOtpVerifyResult
import com.kazistube.adultmode.ui.AdultAmber
import com.kazistube.adultmode.ui.AdultAmberContainer
import com.kazistube.adultmode.ui.AdultEmerald
import com.kazistube.adultmode.ui.AdultEmeraldContainer
import com.kazistube.adultmode.ui.AdultRose
import com.kazistube.adultmode.ui.AdultRoseContainer
import com.kazistube.adultmode.ui.components.AdultBadgePill
import com.kazistube.adultmode.ui.components.AdultConfirmDialog
import com.kazistube.adultmode.ui.components.AdultPinField
import com.kazistube.adultmode.ui.components.AdultTopBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

@Composable
internal fun AdultIntroScreen(
    isolationStatus: AdultBrowserIsolationStatus,
    onContinue: () -> Unit,
    onClose: () -> Unit,
) {
    Scaffold(
        topBar = {
            AdultTopBar(
                title = "Adult Mode (18+)",
                subtitle = "Private & Isolated Module",
                onBack = onClose,
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 560.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(76.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = "Protected Adult Mode",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }

                AdultBadgePill(
                    label = "RESTRICTED 18+ • DISABLED BY DEFAULT",
                    containerColor = AdultAmberContainer,
                    contentColor = AdultAmber,
                    icon = Icons.Rounded.Lock,
                )

                Text(
                    text = "Separate, Encrypted Private Space",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = "Adult Mode is isolated from the normal KazisTube browser, gallery, bookmarks, history, and downloads. It stays locked and hidden from the Home screen.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        IntroFeatureRow(
                            icon = Icons.Rounded.Security,
                            title = "Simple Setup, Strong Encryption",
                            body = "Register with Name, Date of Birth, Email + 6-digit OTP, and a private PIN protected by Keystore AES-256-GCM.",
                        )
                        IntroFeatureRow(
                            icon = Icons.Rounded.VerifiedUser,
                            title = "Strict 18+ Eligibility Check",
                            body = "Email verification alone does not prove legal adulthood. Access is granted only when all eligibility requirements are satisfied.",
                        )
                        IntroFeatureRow(
                            icon = Icons.Rounded.PrivacyTip,
                            title = isolationStatus.modeLabel,
                            body = isolationStatus.details,
                        )
                    }
                }

                Button(
                    onClick = onContinue,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("adult_intro_continue_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Continue to Registration", fontWeight = FontWeight.SemiBold)
                }

                TextButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("adult_intro_cancel_button"),
                ) {
                    Text("Not Now — Return to KazisTube")
                }
            }
        }
    }
}

@Composable
private fun IntroFeatureRow(icon: ImageVector, title: String, body: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(22.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun AdultRegistrationScreen(
    security: AdultModeSecurityManager,
    onActivated: () -> Unit,
    onEligibilityNotMet: (String) -> Unit,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var fullName by remember { mutableStateOf("") }
    var dobIso by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var otpCode by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var confirmAdult18Plus by remember { mutableStateOf(false) }

    var emailVerified by remember { mutableStateOf(false) }
    var otpSent by remember { mutableStateOf(false) }
    var isSendingOtp by remember { mutableStateOf(false) }
    var isVerifyingOtp by remember { mutableStateOf(false) }
    var otpCooldownSec by remember { mutableLongStateOf(security.getOtpResendCooldownSeconds()) }
    var otpStatusMessage by remember { mutableStateOf<String?>(null) }
    var otpStatusIsError by remember { mutableStateOf(false) }
    var otpStatusRetryable by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(otpCooldownSec) {
        if (otpCooldownSec > 0L) {
            delay(1000L)
            otpCooldownSec = security.getOtpResendCooldownSeconds()
        }
    }

    val calculatedAge = remember(dobIso) {
        if (dobIso.isBlank()) null else AdultModeSecurityManager.calculateAgeYears(dobIso)
    }

    val triggerSendOtp: () -> Unit = {
        if (!isSendingOtp && otpCooldownSec == 0L) {
            isSendingOtp = true
            otpStatusMessage = null
            errorMessage = null
            scope.launch {
                val res = security.sendEmailOtp(email)
                isSendingOtp = false
                when (res) {
                    is EmailOtpSendResult.Sent -> {
                        otpSent = true
                        otpStatusIsError = false
                        otpStatusRetryable = false
                        otpStatusMessage = res.message
                        otpCooldownSec = security.getOtpResendCooldownSeconds()
                    }
                    is EmailOtpSendResult.Cooldown -> {
                        otpStatusIsError = true
                        otpStatusRetryable = false
                        otpStatusMessage = res.message
                        otpCooldownSec = res.retryAfterSeconds
                    }
                    is EmailOtpSendResult.NotConfigured -> {
                        otpSent = false
                        otpStatusIsError = true
                        otpStatusRetryable = true
                        otpStatusMessage = res.message
                    }
                    is EmailOtpSendResult.Failed -> {
                        otpStatusIsError = true
                        otpStatusRetryable = res.retryable
                        otpStatusMessage = res.message
                    }
                }
            }
        }
    }

    val triggerVerifyOtp: () -> Unit = {
        if (!isVerifyingOtp) {
            isVerifyingOtp = true
            otpStatusMessage = null
            errorMessage = null
            scope.launch {
                val res = security.verifyEmailOtp(email, otpCode)
                isVerifyingOtp = false
                when (res) {
                    is EmailOtpVerifyResult.Verified -> {
                        emailVerified = true
                        otpSent = false
                        otpStatusIsError = false
                        otpStatusRetryable = false
                        otpStatusMessage = res.message
                        onShowMessage("Email verified.")
                    }
                    is EmailOtpVerifyResult.InvalidCode -> {
                        otpStatusIsError = true
                        otpStatusRetryable = false
                        otpStatusMessage = res.message
                    }
                    is EmailOtpVerifyResult.Expired -> {
                        otpSent = false
                        otpStatusIsError = true
                        otpStatusRetryable = true
                        otpStatusMessage = res.message
                    }
                    is EmailOtpVerifyResult.LockedOut -> {
                        otpStatusIsError = true
                        otpStatusRetryable = true
                        otpStatusMessage = res.message
                    }
                    is EmailOtpVerifyResult.Failed -> {
                        otpStatusIsError = true
                        otpStatusRetryable = res.retryable
                        otpStatusMessage = res.message
                    }
                }
            }
        }
    }

    val openDatePicker: () -> Unit = {
        val cal = Calendar.getInstance()
        val initYear = dobIso.take(4).toIntOrNull() ?: (cal.get(Calendar.YEAR) - 20)
        val initMonth = (dobIso.substringAfter('-', "").substringBefore('-').toIntOrNull()?.minus(1)) ?: 0
        val initDay = dobIso.substringAfterLast('-', "").toIntOrNull() ?: 1
        DatePickerDialog(
            context,
            { _, year, month, day ->
                dobIso = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)
                errorMessage = null
            },
            initYear,
            initMonth.coerceIn(0, 11),
            initDay.coerceIn(1, 31),
        ).apply {
            datePicker.maxDate = System.currentTimeMillis()
            show()
        }
    }

    val submitRegistration: () -> Unit = {
        val draft = AdultRegistrationDraft(
            fullName = fullName,
            dateOfBirthIso = dobIso,
            email = email,
            pin = pin,
            confirmPin = confirmPin,
            confirmAdult18Plus = confirmAdult18Plus,
        )
        security.registerProfileAndPin(draft)
            .onSuccess { outcome ->
                when (outcome) {
                    is AdultRegistrationOutcome.Activated -> {
                        onShowMessage("Email verified & Adult Mode unlocked.")
                        onActivated()
                    }
                    is AdultRegistrationOutcome.EligibilityNotMet -> {
                        onEligibilityNotMet(outcome.reason)
                    }
                }
            }
            .onFailure { err ->
                errorMessage = err.message ?: "Unable to complete registration. Please review your details and retry."
            }
    }

    Scaffold(
        topBar = {
            AdultTopBar(
                title = "Adult Mode Registration",
                subtitle = "18+ Verification & Private PIN",
                onBack = onBack,
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    color = AdultAmberContainer,
                    contentColor = AdultAmber,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(
                            text = "Date of Birth is checked in memory only and never saved to disk. Email verification alone does not prove legal adulthood.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                // 1. Full Name
                OutlinedTextField(
                    value = fullName,
                    onValueChange = { fullName = it.take(80); errorMessage = null },
                    label = { Text("Full Name *") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adult_reg_full_name"),
                )

                // 2. Date of Birth
                OutlinedTextField(
                    value = dobIso,
                    onValueChange = { dobIso = it.take(10); errorMessage = null },
                    label = { Text("Date of Birth (YYYY-MM-DD) *") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    trailingIcon = {
                        IconButton(
                            onClick = openDatePicker,
                            modifier = Modifier.testTag("adult_reg_dob_picker"),
                        ) {
                            Icon(Icons.Rounded.CalendarMonth, contentDescription = "Pick Date of Birth")
                        }
                    },
                    supportingText = {
                        when {
                            calculatedAge == null && dobIso.isNotBlank() ->
                                Text("Enter a valid past date in YYYY-MM-DD format.", color = AdultRose)
                            calculatedAge != null && calculatedAge < 18 ->
                                Text("Calculated age: $calculatedAge — Access restricted to 18+.", color = AdultRose)
                            calculatedAge != null ->
                                Text("Calculated age: $calculatedAge years (eligible age range).", color = AdultEmerald)
                            else ->
                                Text("Tap the calendar icon to pick your birth date.")
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adult_reg_dob"),
                )

                // 3. Email Address + Verified Badge + Send OTP
                OutlinedTextField(
                    value = email,
                    onValueChange = { next ->
                        val trimmed = next.take(160)
                        if (!trimmed.equals(email, ignoreCase = true)) {
                            if (emailVerified || otpSent) {
                                security.clearEmailVerification()
                                emailVerified = false
                                otpSent = false
                                otpCode = ""
                                otpStatusMessage = null
                            }
                        }
                        email = trimmed
                        errorMessage = null
                    },
                    label = { Text("Email Address *") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    leadingIcon = { Icon(Icons.Rounded.Email, contentDescription = null) },
                    trailingIcon = if (emailVerified) {
                        {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = "Email verified",
                                tint = AdultEmerald,
                            )
                        }
                    } else null,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adult_reg_email"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (emailVerified) {
                        AdultBadgePill(
                            label = "VERIFIED",
                            containerColor = AdultEmeraldContainer,
                            contentColor = AdultEmerald,
                            icon = Icons.Rounded.CheckCircle,
                            modifier = Modifier.testTag("adult_email_verified_badge"),
                        )
                        Text(
                            text = "Email verified with 6-digit OTP",
                            style = MaterialTheme.typography.bodySmall,
                            color = AdultEmerald,
                        )
                    } else {
                        OutlinedButton(
                            onClick = triggerSendOtp,
                            enabled = !isSendingOtp && otpCooldownSec == 0L,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("adult_reg_send_otp_button"),
                        ) {
                            if (isSendingOtp) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Sending…")
                            } else {
                                Text(
                                    when {
                                        otpCooldownSec > 0L -> "Resend OTP (${otpCooldownSec}s)"
                                        otpSent -> "Resend OTP"
                                        else -> "Send 6-Digit OTP"
                                    }
                                )
                            }
                        }
                        if (!security.isEmailOtpConfigured) {
                            AdultBadgePill(
                                label = "OTP Backend Needed",
                                containerColor = AdultRoseContainer,
                                contentColor = AdultRose,
                            )
                        }
                    }
                }

                // 4. 6-digit Email OTP field + Verify button
                if (!emailVerified) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        OutlinedTextField(
                            value = otpCode,
                            onValueChange = { next ->
                                otpCode = next.filter { it.isDigit() }.take(6)
                                otpStatusMessage = null
                                errorMessage = null
                            },
                            label = { Text("6-Digit Email OTP *") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            supportingText = {
                                when {
                                    isSendingOtp -> Text("Sending 6-digit code to your email…")
                                    otpSent -> Text("Code expires in 5 minutes • Single-use only", color = AdultEmerald)
                                    else -> Text("Enter the 6-digit code from your inbox.")
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("adult_reg_otp_input"),
                        )
                        Button(
                            onClick = triggerVerifyOtp,
                            enabled = !isVerifyingOtp && otpCode.length == 6,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .padding(top = 8.dp)
                                .height(50.dp)
                                .testTag("adult_reg_verify_otp_button"),
                        ) {
                            if (isVerifyingOtp) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Text("Verify")
                            }
                        }
                    }
                }

                if (!otpStatusMessage.isNullOrBlank()) {
                    Surface(
                        color = if (otpStatusIsError) AdultRoseContainer else AdultEmeraldContainer,
                        contentColor = if (otpStatusIsError) AdultRose else AdultEmerald,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("adult_reg_otp_status"),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = otpStatusMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            if (otpStatusIsError && otpStatusRetryable && otpCooldownSec == 0L && !emailVerified) {
                                TextButton(
                                    onClick = triggerSendOtp,
                                    modifier = Modifier.testTag("adult_reg_otp_retry_button"),
                                ) {
                                    Text("Retry", color = AdultRose, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                // 5. Create PIN
                AdultPinField(
                    value = pin,
                    onValueChange = { pin = it; errorMessage = null },
                    label = "Create PIN (6–16 characters) *",
                    supportingText = "Avoid simple sequences like 123456 or repeated digits.",
                    testTag = "adult_reg_pin",
                    toggleTestTag = "adult_reg_pin_toggle",
                )

                // 6. Confirm PIN
                AdultPinField(
                    value = confirmPin,
                    onValueChange = { confirmPin = it; errorMessage = null },
                    label = "Confirm PIN *",
                    isError = confirmPin.isNotBlank() && confirmPin != pin,
                    supportingText = if (confirmPin.isNotBlank() && confirmPin != pin) "PIN entries do not match." else null,
                    testTag = "adult_reg_confirm_pin",
                    toggleTestTag = "adult_reg_confirm_pin_toggle",
                )

                // Explicit 18+ confirmation
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { confirmAdult18Plus = !confirmAdult18Plus; errorMessage = null },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = confirmAdult18Plus,
                            onCheckedChange = { confirmAdult18Plus = it; errorMessage = null },
                            modifier = Modifier.testTag("adult_reg_18plus_checkbox"),
                        )
                        Column(modifier = Modifier.padding(end = 8.dp)) {
                            Text(
                                text = "18+ Confirmation",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "I confirm I am at least 18 years old. I understand email verification alone does not prove legal adulthood and Adult Mode opens only when all eligibility checks pass.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        color = AdultRoseContainer,
                        contentColor = AdultRose,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("adult_reg_error_banner"),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = submitRegistration) {
                                Text("Retry", color = AdultRose, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                Button(
                    onClick = submitRegistration,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("adult_reg_submit_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Verify Eligibility & Continue", fontWeight = FontWeight.SemiBold)
                }

                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
internal fun AdultEligibilityScreen(
    security: AdultModeSecurityManager,
    lastReason: String?,
    onRetrySuccess: () -> Unit,
    onBackToRegistration: () -> Unit,
    onDeleteAndReset: () -> Unit,
    onClose: () -> Unit,
) {
    var eligibility by remember { mutableStateOf(security.evaluateEligibility()) }
    var showResetConfirm by remember { mutableStateOf(false) }

    val (badgeText, badgeColor, badgeBg, icon, title, reason) = when (val e = eligibility) {
        is AdultEligibilityResult.VerifiedAdult -> Tuple6(
            "ELIGIBLE • 18+",
            AdultEmerald,
            AdultEmeraldContainer,
            Icons.Rounded.VerifiedUser,
            "Eligibility Requirements Met",
            "Verified via ${e.providerHost}. Return to registration or unlock Adult Mode with your PIN.",
        )
        is AdultEligibilityResult.VerificationRequired -> Tuple6(
            "AGE CHECK REQUIRED",
            AdultAmber,
            AdultAmberContainer,
            Icons.Rounded.Shield,
            "Additional Age Verification Required",
            lastReason?.takeIf { it.isNotBlank() } ?: e.reason,
        )
        is AdultEligibilityResult.DeniedSupervised -> Tuple6(
            "ACCESS BLOCKED",
            AdultRose,
            AdultRoseContainer,
            Icons.Rounded.Block,
            "Supervised or Restricted Account",
            e.reason,
        )
        is AdultEligibilityResult.DeniedUnderage -> Tuple6(
            "RESTRICTED 18+",
            AdultRose,
            AdultRoseContainer,
            Icons.Rounded.Block,
            "Eligibility Not Met",
            e.reason,
        )
        is AdultEligibilityResult.DeniedUnavailable -> Tuple6(
            "CHECK UNAVAILABLE",
            AdultRose,
            AdultRoseContainer,
            Icons.Rounded.WarningAmber,
            "Eligibility Check Unavailable",
            e.reason,
        )
    }

    Scaffold(
        topBar = {
            AdultTopBar(
                title = "Eligibility Check",
                subtitle = "18+ Legal Age Assurance",
                onBack = onBackToRegistration,
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 560.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = badgeBg,
                    modifier = Modifier.size(72.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = title, tint = badgeColor, modifier = Modifier.size(36.dp))
                    }
                }

                AdultBadgePill(label = badgeText, containerColor = badgeBg, contentColor = badgeColor)

                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = reason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("What happens next", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "• Email verification confirms ownership of your address, NOT legal adulthood.\n• No permanent pending lock is created — you can edit details, retry right here, or return cleanly anytime.\n• Adult Mode opens automatically once an eligible age-assurance check confirms 18+ status.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Button(
                    onClick = {
                        eligibility = security.evaluateEligibility()
                        if (eligibility is AdultEligibilityResult.VerifiedAdult) {
                            onRetrySuccess()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("adult_eligibility_retry_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Retry Eligibility Check")
                }

                OutlinedButton(
                    onClick = onBackToRegistration,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("adult_eligibility_edit_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Back to Registration")
                }

                TextButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("adult_eligibility_close_button"),
                ) {
                    Text("Close Adult Mode")
                }

                if (security.hasAnyAccountData()) {
                    TextButton(
                        onClick = { showResetConfirm = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = AdultRose),
                        modifier = Modifier.testTag("adult_eligibility_reset_button"),
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear Saved Adult Mode Data")
                    }
                }
            }
        }
    }

    if (showResetConfirm) {
        AdultConfirmDialog(
            title = "Clear Adult Mode Data?",
            message = "This permanently removes your saved Adult Mode profile, PIN hash, and any isolated data.",
            confirmLabel = "Clear & Reset",
            isDestructive = true,
            onConfirm = {
                showResetConfirm = false
                onDeleteAndReset()
            },
            onDismiss = { showResetConfirm = false },
        )
    }
}

private data class Tuple6<A, B, C, D, E, F>(
    val a: A, val b: B, val c: C, val d: D, val e: E, val f: F,
)

@Composable
internal fun AdultPinLockScreen(
    security: AdultModeSecurityManager,
    onUnlocked: () -> Unit,
    onResetAndWipe: () -> Unit,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var lockoutSeconds by remember { mutableLongStateOf(security.getRemainingLockoutSeconds()) }
    var showForgotDialog by remember { mutableStateOf(false) }

    val isDisabledReenable = remember { security.isDisabledWithSavedAccount() }
    val bioEnabled = remember { security.isBiometricSecondFactorEnabled() && !isDisabledReenable }
    val canUseBiometric = remember(bioEnabled) {
        if (!bioEnabled) return@remember false
        val bm = BiometricManager.from(context)
        bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    LaunchedEffect(lockoutSeconds) {
        if (lockoutSeconds > 0L) {
            delay(1000L)
            lockoutSeconds = security.getRemainingLockoutSeconds()
        }
    }

    val launchBiometric = {
        val activity = context as? FragmentActivity
        if (activity != null) {
            val executor = ContextCompat.getMainExecutor(context)
            val prompt = BiometricPrompt(
                activity,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        when (val auth = security.grantBiometricSession()) {
                            is AdultAuthResult.Success -> onUnlocked()
                            is AdultAuthResult.LockedOut -> {
                                lockoutSeconds = auth.retryAfterSeconds
                                errorMessage = auth.message
                            }
                            is AdultAuthResult.InvalidCredential -> errorMessage = auth.message
                            is AdultAuthResult.Denied -> errorMessage = auth.message
                            AdultAuthResult.NotConfigured -> errorMessage = "Adult Mode is not configured."
                        }
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                            errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                        ) {
                            onShowMessage(errString.toString())
                        }
                    }
                },
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Adult Mode")
                .setSubtitle("Verify your identity to access isolated browsing")
                .setNegativeButtonText("Use PIN")
                .build()
            prompt.authenticate(info)
        }
    }

    Scaffold(
        topBar = {
            AdultTopBar(
                title = if (isDisabledReenable) "Re-Enable Adult Mode" else "Adult Mode Locked",
                subtitle = "Enter Private PIN",
                onBack = onBack,
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 440.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = if (lockoutSeconds > 0L) AdultRoseContainer else MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(72.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (lockoutSeconds > 0L) Icons.Rounded.Block else Icons.Rounded.Lock,
                            contentDescription = "Locked",
                            tint = if (lockoutSeconds > 0L) AdultRose else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }

                Text(
                    text = if (isDisabledReenable) "Adult Mode is Disabled" else "Enter Your Private PIN",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = if (isDisabledReenable) {
                        "Your encrypted account was kept. Enter your PIN to re-enable (age assurance is still enforced)."
                    } else {
                        "All isolated tabs, bookmarks, history, and downloads stay hidden until unlocked."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                if (lockoutSeconds > 0L) {
                    Surface(
                        color = AdultRoseContainer,
                        contentColor = AdultRose,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AdultRose.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Locked out after repeated failed attempts. Try again in ${AdultModeSecurityManager.formatLockoutDuration(lockoutSeconds)}.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                AdultPinField(
                    value = pin,
                    onValueChange = { pin = it; errorMessage = null },
                    label = "Adult Mode PIN",
                    isError = !errorMessage.isNullOrBlank(),
                    testTag = "adult_lock_pin_input",
                    toggleTestTag = "adult_lock_pin_toggle",
                )

                if (!errorMessage.isNullOrBlank() && lockoutSeconds == 0L) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = AdultRose,
                        textAlign = TextAlign.Center,
                    )
                }

                Button(
                    onClick = {
                        if (pin.isBlank()) {
                            errorMessage = "Enter your PIN to unlock."
                            return@Button
                        }
                        val result = if (isDisabledReenable) {
                            security.reEnableWithPin(pin)
                        } else {
                            security.authenticate(pin)
                        }
                        pin = ""
                        when (result) {
                            is AdultAuthResult.Success -> onUnlocked()
                            is AdultAuthResult.InvalidCredential -> errorMessage = result.message
                            is AdultAuthResult.LockedOut -> {
                                lockoutSeconds = result.retryAfterSeconds
                                errorMessage = result.message
                            }
                            is AdultAuthResult.Denied -> errorMessage = result.message
                            AdultAuthResult.NotConfigured -> errorMessage = "Adult Mode is not configured."
                        }
                    },
                    enabled = lockoutSeconds == 0L,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("adult_unlock_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (isDisabledReenable) "Verify & Re-Enable" else "Unlock", fontWeight = FontWeight.SemiBold)
                }

                if (canUseBiometric && lockoutSeconds == 0L) {
                    OutlinedButton(
                        onClick = launchBiometric,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("adult_biometric_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Unlock with Biometrics")
                    }
                }

                TextButton(
                    onClick = { showForgotDialog = true },
                    modifier = Modifier.testTag("adult_forgot_pin_button"),
                ) {
                    Text("Forgot PIN? Reset & Wipe Module")
                }
            }
        }
    }

    if (showForgotDialog) {
        AdultConfirmDialog(
            title = "Reset Adult Mode & Wipe Data?",
            message = "For privacy and security, there is no plain-text PIN recovery. Resetting permanently deletes your encrypted Adult Mode account, history, bookmarks, directory, downloads, and isolated WebView profile so you can start fresh.",
            confirmLabel = "Reset & Wipe Everything",
            isDestructive = true,
            onConfirm = {
                showForgotDialog = false
                onResetAndWipe()
            },
            onDismiss = { showForgotDialog = false },
        )
    }
}
