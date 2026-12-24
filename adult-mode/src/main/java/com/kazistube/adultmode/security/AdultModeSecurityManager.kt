package com.kazistube.adultmode.security

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.UserManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import com.kazistube.adultmode.data.AdultAuthResult
import com.kazistube.adultmode.data.AdultEligibilityResult
import com.kazistube.adultmode.data.AdultProfileSummary
import com.kazistube.adultmode.data.AdultRegistrationDraft
import com.kazistube.adultmode.data.AdultRegistrationOutcome
import com.kazistube.adultmode.data.AdultSecurityEvent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Calendar
import java.util.TimeZone
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/**
 * Interface for privacy-preserving external age-assurance providers.
 * Implementations must NOT collect or persist raw ID documents, selfies, or biometrics locally.
 */
interface AgeAssuranceProvider {
    fun evaluate(
        context: Context,
        storedVerified: Boolean,
        storedProviderHost: String,
        storedExpiresAtMs: Long,
        nowMs: Long,
    ): AdultEligibilityResult
}

/**
 * Default fail-closed age-assurance provider:
 * - Denies supervised, restricted, or demo accounts.
 * - Never treats email verification, self-declared Date of Birth, checkbox, or PIN as legal proof of adulthood.
 * - Returns [AdultEligibilityResult.VerifiedAdult] ONLY when a valid, non-expired external
 *   age-assurance verification attestation exists.
 */
object FailClosedAgeAssuranceProvider : AgeAssuranceProvider {
    override fun evaluate(
        context: Context,
        storedVerified: Boolean,
        storedProviderHost: String,
        storedExpiresAtMs: Long,
        nowMs: Long,
    ): AdultEligibilityResult {
        val supervision = DeviceSupervisionChecker.check(context)
        if (supervision != null) {
            return AdultEligibilityResult.DeniedSupervised(supervision)
        }
        if (storedVerified && storedExpiresAtMs > nowMs && storedProviderHost.isNotBlank()) {
            return AdultEligibilityResult.VerifiedAdult(storedProviderHost, storedExpiresAtMs)
        }
        if (storedVerified && storedExpiresAtMs <= nowMs) {
            return AdultEligibilityResult.VerificationRequired(
                "Previous age-assurance verification has expired. Complete legal age verification again to access Adult Mode."
            )
        }
        return AdultEligibilityResult.VerificationRequired(
            "Email verification alone does not prove legal adulthood. Connect an eligible age-assurance provider to verify 18+ status, then tap Retry."
        )
    }
}

/**
 * Checks Android OS signals for supervised, restricted, or demo accounts.
 */
object DeviceSupervisionChecker {
    fun check(context: Context): String? {
        return runCatching {
            val um = context.getSystemService(Context.USER_SERVICE) as? UserManager ?: return null
            if (um.isDemoUser) {
                return "Demo or managed kiosk account detected. Adult Mode is disabled."
            }
            val restrictions = um.userRestrictions
            if (restrictions != null) {
                val restrictedFlags = listOf(
                    UserManager.DISALLOW_INSTALL_APPS,
                    UserManager.DISALLOW_MODIFY_ACCOUNTS,
                    UserManager.DISALLOW_APPS_CONTROL,
                    UserManager.DISALLOW_ADD_USER,
                    UserManager.DISALLOW_CONFIG_DATE_TIME,
                )
                val activeCount = restrictedFlags.count { restrictions.getBoolean(it, false) }
                if (activeCount >= 2) {
                    return "This account has active parental or administrative restrictions. Adult Mode cannot be enabled."
                }
            }
            null
        }.getOrNull()
    }
}

/**
 * Hardened, fail-closed security manager for the isolated :adult-mode module.
 *
 * Simplified registration & security guarantees:
 * - Required fields: Full Name, Date of Birth (in-memory only), Email + 6-digit OTP, PIN, Confirm PIN.
 * - No Father's Name, NID, passport, or permanent PENDING VERIFY trap state.
 * - Separate Android Keystore AES-256-GCM key (`kazistube_adult_mode_key_v1`), StrongBox when available.
 * - Salted PBKDF2WithHmacSHA256 (210,000 iterations, 32-byte random salt, constant-time compare).
 * - Email OTP verification marks email as VERIFIED, never bypasses legal age assurance.
 * - Zero plaintext PINs, OTP codes, raw DOBs, or URLs saved or logged in audit events.
 */
class AdultModeSecurityManager(
    private val context: Context,
    private val ageProvider: AgeAssuranceProvider = FailClosedAgeAssuranceProvider,
    private val emailOtpProvider: EmailOtpProvider = UnconfiguredEmailOtpProvider,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    val isolatedRootDir: File by lazy {
        File(context.filesDir, "adult_isolated").apply {
            if (!exists()) mkdirs()
            val nomedia = File(this, ".nomedia")
            if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        }
    }

    private val stateFile: File get() = File(isolatedRootDir, "security_state.enc")
    private val secureRandom = SecureRandom()

    // In-memory session state (cleared on background, screen lock, restart, timeout)
    @Volatile
    private var activeSessionToken: String? = null
    @Volatile
    private var sessionExpiresAtMs: Long = 0L
    @Volatile
    private var lastActivityMs: Long = 0L

    // In-memory OTP challenge tracking (never writes plaintext OTPs to disk)
    @Volatile
    private var pendingOtpEmail: String = ""
    @Volatile
    private var otpExpiresAtMs: Long = 0L
    @Volatile
    private var otpResendAllowedAtMs: Long = 0L
    @Volatile
    private var otpFailedAttempts: Int = 0
    @Volatile
    private var pendingVerifiedEmail: String = ""
    @Volatile
    private var pendingEmailVerifiedAtMs: Long = 0L

    @Volatile
    var keyInvalidatedError: String? = null
        private set

    private data class PersistedState(
        val introSeen: Boolean = false,
        val enabled: Boolean = false,
        val passwordHashB64: String = "",
        val passwordSaltB64: String = "",
        val pbkdf2Iterations: Int = DEFAULT_PBKDF2_ITERATIONS,
        val biometricEnabled: Boolean = false,
        val sessionTimeoutSec: Int = DEFAULT_TIMEOUT_SEC,
        val failedAttempts: Int = 0,
        val lockoutUntilMs: Long = 0L,
        val ageVerified: Boolean = false,
        val ageProviderHost: String = "",
        val ageVerifiedAtMs: Long = 0L,
        val ageExpiresAtMs: Long = 0L,
        val fullName: String = "",
        val email: String = "",
        val emailVerified: Boolean = false,
        val emailVerifiedAtMs: Long = 0L,
        val confirmAdult18Plus: Boolean = false,
        val events: List<AdultSecurityEvent> = emptyList(),
    )

    val isEmailOtpConfigured: Boolean
        get() = emailOtpProvider.isConfigured

    fun hasSeenIntro(): Boolean = readState()?.introSeen == true

    fun markIntroSeen() {
        val current = readState() ?: PersistedState()
        if (!current.introSeen) {
            writeState(current.copy(introSeen = true))
        }
    }

    fun isEnabled(): Boolean {
        val state = readState() ?: return false
        if (!state.enabled || state.passwordHashB64.isBlank()) return false
        return evaluateEligibility(state) is AdultEligibilityResult.VerifiedAdult
    }

    fun isConfigured(): Boolean {
        val state = readState() ?: return false
        return state.enabled && state.passwordHashB64.isNotBlank() && state.passwordSaltB64.isNotBlank()
    }

    fun hasAnyAccountData(): Boolean {
        val state = readState() ?: return false
        return state.enabled || state.passwordHashB64.isNotBlank()
    }

    fun isDisabledWithSavedAccount(): Boolean {
        val state = readState() ?: return false
        return !state.enabled && state.passwordHashB64.isNotBlank()
    }

    fun getAuthenticatedProfileSummary(): AdultProfileSummary? {
        if (!isSessionValid()) return null
        val state = readState() ?: return null
        return AdultProfileSummary(
            fullName = state.fullName,
            email = state.email,
            emailVerified = state.emailVerified,
            emailVerifiedAtMs = state.emailVerifiedAtMs,
            confirmAdult18Plus = state.confirmAdult18Plus,
        )
    }

    fun updateProfile(fullName: String): Result<AdultProfileSummary> {
        if (!isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val current = readState() ?: return Result.failure(IllegalStateException("Module not configured."))
        val cleanName = fullName.trim().take(80)
        if (cleanName.isBlank()) {
            return Result.failure(IllegalArgumentException("Full Name cannot be empty."))
        }
        val updated = current.copy(fullName = cleanName)
        return writeState(updated).map {
            appendEvent("PROFILE_UPDATED")
            touchSessionActivity()
            AdultProfileSummary(
                fullName = cleanName,
                email = updated.email,
                emailVerified = updated.emailVerified,
                emailVerifiedAtMs = updated.emailVerifiedAtMs,
                confirmAdult18Plus = updated.confirmAdult18Plus,
            )
        }
    }

    fun getOtpResendCooldownSeconds(): Long {
        return ((otpResendAllowedAtMs - clock()) / 1000L).coerceAtLeast(0L)
    }

    fun isEmailVerifiedFor(rawEmail: String): Boolean {
        val normalized = normalizeEmail(rawEmail) ?: return false
        return pendingVerifiedEmail.equals(normalized, ignoreCase = true) && pendingEmailVerifiedAtMs > 0L
    }

    fun clearEmailVerification() {
        pendingVerifiedEmail = ""
        pendingEmailVerifiedAtMs = 0L
        pendingOtpEmail = ""
        otpExpiresAtMs = 0L
        otpFailedAttempts = 0
    }

    suspend fun sendEmailOtp(rawEmail: String): EmailOtpSendResult {
        val normalized = normalizeEmail(rawEmail)
            ?: return EmailOtpSendResult.Failed("Enter a valid email address.", retryable = false)
        val now = clock()
        if (now < otpResendAllowedAtMs) {
            val waitSec = ((otpResendAllowedAtMs - now) / 1000L).coerceAtLeast(1L)
            return EmailOtpSendResult.Cooldown(
                waitSec,
                "Please wait ${waitSec}s before requesting another 6-digit code.",
            )
        }
        if (pendingVerifiedEmail.isNotBlank() && !pendingVerifiedEmail.equals(normalized, ignoreCase = true)) {
            clearEmailVerification()
        }
        val result = emailOtpProvider.sendOtp(normalized)
        when (result) {
            is EmailOtpSendResult.Sent -> {
                pendingOtpEmail = normalized
                otpExpiresAtMs = now + (result.expiresInSeconds * 1000L)
                otpResendAllowedAtMs = now + (result.cooldownSeconds * 1000L)
                otpFailedAttempts = 0
                appendEvent("EMAIL_OTP_SENT")
            }
            is EmailOtpSendResult.Cooldown -> {
                otpResendAllowedAtMs = now + (result.retryAfterSeconds * 1000L)
            }
            is EmailOtpSendResult.NotConfigured -> appendEvent("EMAIL_OTP_UNCONFIGURED")
            is EmailOtpSendResult.Failed -> appendEvent("EMAIL_OTP_SEND_FAILED")
        }
        return result
    }

    suspend fun verifyEmailOtp(rawEmail: String, rawCode: String): EmailOtpVerifyResult {
        val normalized = normalizeEmail(rawEmail)
            ?: return EmailOtpVerifyResult.Failed("Enter a valid email address.", retryable = false)
        val cleanCode = rawCode.trim()
        if (!OTP_CODE_REGEX.matches(cleanCode)) {
            return EmailOtpVerifyResult.InvalidCode(
                (MAX_OTP_ATTEMPTS - otpFailedAttempts).coerceAtLeast(0),
                "Enter the 6-digit verification code sent to your email.",
            )
        }
        val now = clock()
        if (pendingOtpEmail.isBlank() || !pendingOtpEmail.equals(normalized, ignoreCase = true)) {
            return EmailOtpVerifyResult.Failed(
                "Request a 6-digit verification code for this email address first.",
                retryable = true,
            )
        }
        if (otpExpiresAtMs in 1L..now) {
            return EmailOtpVerifyResult.Expired(
                "That 6-digit code has expired. Tap Resend OTP to get a new code."
            )
        }
        if (otpFailedAttempts >= MAX_OTP_ATTEMPTS) {
            return EmailOtpVerifyResult.LockedOut(
                retryAfterSeconds = getOtpResendCooldownSeconds().coerceAtLeast(1L),
                message = "Too many incorrect OTP attempts. Request a new 6-digit code to retry.",
            )
        }

        val result = emailOtpProvider.verifyOtp(normalized, cleanCode)
        return when (result) {
            is EmailOtpVerifyResult.Verified -> {
                pendingVerifiedEmail = normalized
                pendingEmailVerifiedAtMs = now
                pendingOtpEmail = ""
                otpExpiresAtMs = 0L
                otpFailedAttempts = 0
                appendEvent("EMAIL_VERIFIED")
                EmailOtpVerifyResult.Verified(
                    email = normalized,
                    verifiedAtMs = now,
                    message = "Email VERIFIED. Complete your date of birth, 18+ confirmation, and PIN to continue.",
                )
            }
            is EmailOtpVerifyResult.InvalidCode -> {
                otpFailedAttempts++
                val remaining = (MAX_OTP_ATTEMPTS - otpFailedAttempts).coerceAtLeast(0)
                appendEvent("EMAIL_OTP_INVALID")
                if (remaining == 0) {
                    EmailOtpVerifyResult.LockedOut(
                        retryAfterSeconds = getOtpResendCooldownSeconds().coerceAtLeast(1L),
                        message = "Too many incorrect OTP attempts. Tap Resend OTP for a new code.",
                    )
                } else {
                    EmailOtpVerifyResult.InvalidCode(
                        remainingAttempts = remaining,
                        message = "Incorrect 6-digit code. $remaining attempt(s) remaining.",
                    )
                }
            }
            is EmailOtpVerifyResult.Expired -> {
                pendingOtpEmail = ""
                otpExpiresAtMs = 0L
                appendEvent("EMAIL_OTP_EXPIRED")
                result
            }
            is EmailOtpVerifyResult.LockedOut -> {
                otpFailedAttempts = MAX_OTP_ATTEMPTS
                appendEvent("EMAIL_OTP_LOCKED")
                result
            }
            is EmailOtpVerifyResult.Failed -> {
                appendEvent("EMAIL_OTP_VERIFY_FAILED")
                result
            }
        }
    }

    fun isBiometricSecondFactorEnabled(): Boolean = readState()?.biometricEnabled == true

    fun getSessionTimeoutSec(): Int = readState()?.sessionTimeoutSec ?: DEFAULT_TIMEOUT_SEC

    fun getRemainingLockoutSeconds(): Long {
        val state = readState() ?: return 0L
        return ((state.lockoutUntilMs - clock()) / 1000L).coerceAtLeast(0L)
    }

    fun getFailedAttemptsCount(): Int = readState()?.failedAttempts ?: 0

    fun getSecurityEvents(): List<AdultSecurityEvent> = readState()?.events.orEmpty()

    fun evaluateEligibility(): AdultEligibilityResult {
        val state = readState() ?: PersistedState()
        return evaluateEligibility(state)
    }

    private fun evaluateEligibility(state: PersistedState): AdultEligibilityResult {
        return try {
            ageProvider.evaluate(
                context = context,
                storedVerified = state.ageVerified,
                storedProviderHost = state.ageProviderHost,
                storedExpiresAtMs = state.ageExpiresAtMs,
                nowMs = clock(),
            )
        } catch (_: Exception) {
            AdultEligibilityResult.DeniedUnavailable("Age-assurance check could not be completed. Please retry later.")
        }
    }

    fun isDeviceScreenLocked(): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return false
        return km.isDeviceLocked
    }

    fun isSessionValid(): Boolean {
        val token = activeSessionToken ?: return false
        if (token.isBlank()) return false
        val now = clock()
        if (isDeviceScreenLocked()) {
            lockSession("SCREEN_LOCKED")
            return false
        }
        val state = readState() ?: run {
            lockSession("STATE_UNAVAILABLE")
            return false
        }
        if (!state.enabled || evaluateEligibility(state) !is AdultEligibilityResult.VerifiedAdult) {
            lockSession("ELIGIBILITY_FAILED")
            return false
        }
        if (now > sessionExpiresAtMs) {
            lockSession("SESSION_TIMEOUT")
            return false
        }
        return true
    }

    fun touchSessionActivity() {
        if (!isSessionValid()) return
        val timeoutSec = getSessionTimeoutSec()
        val now = clock()
        lastActivityMs = now
        sessionExpiresAtMs = if (timeoutSec > 0) now + (timeoutSec * 1000L) else now + 10_000L
    }

    fun lockSession(reason: String = "MANUAL_LOCK") {
        val hadSession = activeSessionToken != null
        activeSessionToken = null
        sessionExpiresAtMs = 0L
        lastActivityMs = 0L
        if (hadSession) {
            appendEvent(reason)
        }
    }

    fun validateCredentialStrength(credential: String): String? {
        if (credential.length < 8) {
            return "Credential must be at least 8 characters long."
        }
        val lower = credential.lowercase()
        val common = setOf(
            "password", "password1", "12345678", "123456789", "1234567890",
            "qwerty12", "qwertyui", "admin123", "letmein1", "kazistube",
            "00000000", "11111111", "99999999", "87654321",
        )
        if (lower in common) {
            return "Choose a stronger credential — common patterns are not allowed."
        }
        if (credential.toSet().size < 4) {
            return "Use at least 4 distinct characters for stronger protection."
        }
        val hasLetter = credential.any { it.isLetter() }
        val hasDigit = credential.any { it.isDigit() }
        if (!(hasLetter && hasDigit) && credential.length < 10) {
            return "Combine letters and numbers, or use at least 10 characters."
        }
        return null
    }

    fun validatePinStrength(pin: String): String? {
        val clean = pin.trim()
        if (clean.length < 6) {
            return "Adult Mode PIN must be at least 6 digits or characters."
        }
        if (clean.length > 16) {
            return "Adult Mode PIN must be 16 characters or fewer."
        }
        val commonPins = setOf(
            "000000", "111111", "222222", "333333", "444444", "555555",
            "666666", "777777", "888888", "999999", "123456", "654321",
            "123123", "112233", "121212", "012345", "543210", "12345678", "87654321",
        )
        if (clean.lowercase() in commonPins) {
            return "Choose a stronger PIN — common or sequential patterns are blocked."
        }
        if (clean.toSet().size < 3) {
            return "Use at least 3 distinct digits or characters."
        }
        return null
    }

    /**
     * Completes simplified Adult Mode registration:
     * 1. Denies supervised/restricted devices immediately.
     * 2. Validates Full Name & valid Email Address.
     * 3. Requires Email OTP to be VERIFIED for that exact email address.
     * 4. Validates declared Date of Birth strictly in memory (raw DOB never persisted) and denies under-18.
     * 5. Requires explicit 18+ confirmation checkbox.
     * 6. Validates PIN strength & matching confirmation.
     * 7. Checks applicable legal age-assurance requirements — email verification alone NEVER activates Adult Mode.
     * 8. Does NOT create a broken permanent pending state when age assurance is not met.
     */
    fun registerProfileAndPin(draft: AdultRegistrationDraft): Result<AdultRegistrationOutcome> {
        val supervision = DeviceSupervisionChecker.check(context)
        if (supervision != null) {
            appendEvent("SUPERVISION_DENIED")
            return Result.failure(SecurityException(supervision))
        }
        val cleanName = draft.fullName.trim().take(80)
        if (cleanName.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter your Full Name."))
        }
        val normalizedEmail = normalizeEmail(draft.email)
            ?: return Result.failure(IllegalArgumentException("Please enter a valid Email Address."))
        if (!isEmailVerifiedFor(normalizedEmail)) {
            return Result.failure(IllegalStateException("Verify your email address with the 6-digit OTP code before continuing."))
        }
        val age = calculateAgeYears(draft.dateOfBirthIso.trim(), clock())
            ?: return Result.failure(IllegalArgumentException("Select a valid Date of Birth in YYYY-MM-DD format."))
        if (age < MINIMUM_AGE_YEARS) {
            appendEvent("UNDERAGE_REJECTED")
            return Result.failure(SecurityException("Access denied: You must be at least 18 years old."))
        }
        if (!draft.confirmAdult18Plus) {
            return Result.failure(IllegalArgumentException("Please confirm that you are at least 18 years old to continue."))
        }
        val pinErr = validatePinStrength(draft.pin)
        if (pinErr != null) {
            return Result.failure(IllegalArgumentException(pinErr))
        }
        if (draft.pin != draft.confirmPin) {
            return Result.failure(IllegalArgumentException("PIN and confirmation do not match."))
        }

        val current = readState() ?: PersistedState()
        val eligibility = evaluateEligibility(current)
        if (eligibility is AdultEligibilityResult.DeniedSupervised) {
            appendEvent("SUPERVISION_DENIED")
            return Result.failure(SecurityException(eligibility.reason))
        }
        if (eligibility is AdultEligibilityResult.DeniedUnderage) {
            appendEvent("UNDERAGE_REJECTED")
            return Result.failure(SecurityException(eligibility.reason))
        }

        return if (eligibility is AdultEligibilityResult.VerifiedAdult) {
            val salt = ByteArray(32).also { secureRandom.nextBytes(it) }
            val hash = hashCredential(draft.pin.toCharArray(), salt, DEFAULT_PBKDF2_ITERATIONS)
            val updated = current.copy(
                introSeen = true,
                enabled = true,
                passwordSaltB64 = Base64.encodeToString(salt, Base64.NO_WRAP),
                passwordHashB64 = Base64.encodeToString(hash, Base64.NO_WRAP),
                pbkdf2Iterations = DEFAULT_PBKDF2_ITERATIONS,
                failedAttempts = 0,
                lockoutUntilMs = 0L,
                fullName = cleanName,
                email = normalizedEmail,
                emailVerified = true,
                emailVerifiedAtMs = pendingEmailVerifiedAtMs,
                confirmAdult18Plus = true,
            )
            val writeRes = writeState(updated)
            if (writeRes.isFailure) {
                return Result.failure(writeRes.exceptionOrNull() ?: IllegalStateException("Keystore error"))
            }
            appendEvent("MODULE_ENABLED")
            Result.success(
                AdultRegistrationOutcome.Activated(
                    sessionToken = startFreshSession(updated.sessionTimeoutSec),
                    emailVerified = true,
                )
            )
        } else {
            val reason = when (eligibility) {
                is AdultEligibilityResult.VerificationRequired -> eligibility.reason
                is AdultEligibilityResult.DeniedUnavailable -> eligibility.reason
                is AdultEligibilityResult.DeniedSupervised -> eligibility.reason
                is AdultEligibilityResult.DeniedUnderage -> eligibility.reason
                is AdultEligibilityResult.VerifiedAdult -> ""
            }
            appendEvent("ELIGIBILITY_NOT_MET")
            Result.success(
                AdultRegistrationOutcome.EligibilityNotMet(
                    calculatedAge = age,
                    emailVerified = true,
                    reason = reason,
                    retryable = true,
                )
            )
        }
    }

    /**
     * Re-enables a previously disabled Adult Mode account after verifying PIN and age assurance.
     */
    fun reEnableWithPin(pin: String): AdultAuthResult {
        val state = readState() ?: return AdultAuthResult.NotConfigured
        if (state.passwordHashB64.isBlank()) return AdultAuthResult.NotConfigured
        val eligibility = evaluateEligibility(state)
        if (eligibility !is AdultEligibilityResult.VerifiedAdult) {
            val msg = when (eligibility) {
                is AdultEligibilityResult.DeniedSupervised -> eligibility.reason
                is AdultEligibilityResult.DeniedUnderage -> eligibility.reason
                is AdultEligibilityResult.VerificationRequired -> eligibility.reason
                is AdultEligibilityResult.DeniedUnavailable -> eligibility.reason
                is AdultEligibilityResult.VerifiedAdult -> ""
            }
            return AdultAuthResult.Denied(msg)
        }
        val now = clock()
        if (now < state.lockoutUntilMs) {
            val waitSec = ((state.lockoutUntilMs - now) / 1000L).coerceAtLeast(1L)
            return AdultAuthResult.LockedOut(waitSec, "Too many failed attempts. Try again in ${formatLockoutDuration(waitSec)}.")
        }
        val salt = runCatching { Base64.decode(state.passwordSaltB64, Base64.NO_WRAP) }.getOrNull()
        val expected = runCatching { Base64.decode(state.passwordHashB64, Base64.NO_WRAP) }.getOrNull()
        if (salt == null || expected == null || salt.isEmpty() || expected.isEmpty()) {
            return AdultAuthResult.Denied("Stored credentials cannot be verified.")
        }
        val candidate = hashCredential(pin.toCharArray(), salt, state.pbkdf2Iterations.coerceAtLeast(100_000))
        val matches = MessageDigest.isEqual(expected, candidate)
        candidate.fill(0)
        return if (matches) {
            val updated = state.copy(enabled = true, failedAttempts = 0, lockoutUntilMs = 0L)
            writeState(updated)
            appendEvent("MODULE_REENABLED")
            AdultAuthResult.Success(startFreshSession(updated.sessionTimeoutSec), sessionExpiresAtMs)
        } else {
            recordFailedAttempt(state, now)
        }
    }

    fun storeAgeVerificationAttestation(
        verifiedAdult: Boolean,
        providerHost: String,
        expiresAtEpochMs: Long,
    ): Result<Unit> {
        val supervision = DeviceSupervisionChecker.check(context)
        if (supervision != null) {
            appendEvent("SUPERVISION_DENIED")
            return Result.failure(SecurityException(supervision))
        }
        if (!verifiedAdult || expiresAtEpochMs <= clock() || providerHost.isBlank()) {
            appendEvent("AGE_CHECK_DENIED")
            return Result.failure(SecurityException("Age verification was not approved or has already expired."))
        }
        val current = readState() ?: PersistedState()
        val updated = current.copy(
            ageVerified = true,
            ageProviderHost = providerHost.trim().lowercase(),
            ageVerifiedAtMs = clock(),
            ageExpiresAtMs = expiresAtEpochMs,
        )
        return writeState(updated).also { res ->
            if (res.isSuccess) appendEvent("AGE_VERIFIED")
        }
    }

    fun activateModule(credential: String, confirmAdult18Plus: Boolean): Result<String> {
        if (!confirmAdult18Plus) {
            return Result.failure(SecurityException("Explicit 18+ confirmation is required."))
        }
        val current = readState() ?: PersistedState()
        val eligibility = evaluateEligibility(current)
        if (eligibility !is AdultEligibilityResult.VerifiedAdult) {
            val msg = when (eligibility) {
                is AdultEligibilityResult.DeniedSupervised -> eligibility.reason
                is AdultEligibilityResult.DeniedUnderage -> eligibility.reason
                is AdultEligibilityResult.VerificationRequired -> eligibility.reason
                is AdultEligibilityResult.DeniedUnavailable -> eligibility.reason
                is AdultEligibilityResult.VerifiedAdult -> ""
            }
            appendEvent("ACTIVATION_DENIED")
            return Result.failure(SecurityException(msg))
        }
        val strengthError = validateCredentialStrength(credential)
        if (strengthError != null) {
            return Result.failure(IllegalArgumentException(strengthError))
        }
        val salt = ByteArray(32).also { secureRandom.nextBytes(it) }
        val hash = hashCredential(credential.toCharArray(), salt, DEFAULT_PBKDF2_ITERATIONS)
        val updated = current.copy(
            introSeen = true,
            enabled = true,
            passwordSaltB64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            passwordHashB64 = Base64.encodeToString(hash, Base64.NO_WRAP),
            pbkdf2Iterations = DEFAULT_PBKDF2_ITERATIONS,
            failedAttempts = 0,
            lockoutUntilMs = 0L,
            confirmAdult18Plus = true,
        )
        val writeRes = writeState(updated)
        if (writeRes.isFailure) return Result.failure(writeRes.exceptionOrNull() ?: IllegalStateException("Keystore error"))
        appendEvent("MODULE_ENABLED")
        return Result.success(startFreshSession(updated.sessionTimeoutSec))
    }

    fun authenticate(credential: String): AdultAuthResult {
        val state = readState() ?: return AdultAuthResult.NotConfigured
        if (!state.enabled || state.passwordHashB64.isBlank()) {
            return AdultAuthResult.NotConfigured
        }
        val eligibility = evaluateEligibility(state)
        if (eligibility !is AdultEligibilityResult.VerifiedAdult) {
            appendEvent("ELIGIBILITY_BLOCKED")
            lockSession("ELIGIBILITY_BLOCKED")
            val msg = when (eligibility) {
                is AdultEligibilityResult.DeniedSupervised -> eligibility.reason
                is AdultEligibilityResult.VerificationRequired -> eligibility.reason
                is AdultEligibilityResult.DeniedUnderage -> eligibility.reason
                is AdultEligibilityResult.DeniedUnavailable -> eligibility.reason
                is AdultEligibilityResult.VerifiedAdult -> ""
            }
            return AdultAuthResult.Denied(msg)
        }
        val now = clock()
        if (now < state.lockoutUntilMs) {
            val waitSec = ((state.lockoutUntilMs - now) / 1000L).coerceAtLeast(1L)
            return AdultAuthResult.LockedOut(
                retryAfterSeconds = waitSec,
                message = "Too many failed attempts. Try again in ${formatLockoutDuration(waitSec)}.",
            )
        }

        val salt = runCatching { Base64.decode(state.passwordSaltB64, Base64.NO_WRAP) }.getOrNull()
        val expected = runCatching { Base64.decode(state.passwordHashB64, Base64.NO_WRAP) }.getOrNull()
        if (salt == null || expected == null || salt.isEmpty() || expected.isEmpty()) {
            lockSession("CORRUPT_CREDENTIAL")
            return AdultAuthResult.Denied("Stored security metadata cannot be verified. Reset module to disable safely.")
        }

        val candidate = hashCredential(credential.toCharArray(), salt, state.pbkdf2Iterations.coerceAtLeast(100_000))
        val matches = MessageDigest.isEqual(expected, candidate)
        candidate.fill(0)

        return if (matches) {
            val reset = state.copy(failedAttempts = 0, lockoutUntilMs = 0L)
            writeState(reset)
            val token = startFreshSession(reset.sessionTimeoutSec)
            appendEvent("AUTH_SUCCESS")
            AdultAuthResult.Success(token, sessionExpiresAtMs)
        } else {
            recordFailedAttempt(state, now)
        }
    }

    private fun recordFailedAttempt(state: PersistedState, now: Long): AdultAuthResult {
        val attempts = state.failedAttempts + 1
        val lockoutMs = computeLockoutDelayMs(attempts)
        val nextLockout = if (lockoutMs > 0L) now + lockoutMs else 0L
        writeState(state.copy(failedAttempts = attempts, lockoutUntilMs = nextLockout))
        appendEvent(if (lockoutMs > 0L) "LOCKOUT_TRIGGERED" else "AUTH_FAILED")
        return if (lockoutMs > 0L) {
            val waitSec = (lockoutMs / 1000L).coerceAtLeast(1L)
            AdultAuthResult.LockedOut(
                retryAfterSeconds = waitSec,
                message = "Incorrect PIN. Access locked for ${formatLockoutDuration(waitSec)}.",
            )
        } else {
            val remaining = (3 - attempts).coerceAtLeast(0)
            AdultAuthResult.InvalidCredential(
                remainingBeforeDelay = remaining,
                message = "Incorrect PIN. $remaining attempt(s) remaining before lockout.",
            )
        }
    }

    fun grantBiometricSession(): AdultAuthResult {
        val state = readState() ?: return AdultAuthResult.NotConfigured
        if (!state.enabled || !state.biometricEnabled) {
            return AdultAuthResult.Denied("Biometric unlock is not enabled.")
        }
        val now = clock()
        if (now < state.lockoutUntilMs) {
            val waitSec = ((state.lockoutUntilMs - now) / 1000L).coerceAtLeast(1L)
            return AdultAuthResult.LockedOut(waitSec, "Access temporarily locked for ${formatLockoutDuration(waitSec)}.")
        }
        val eligibility = evaluateEligibility(state)
        if (eligibility !is AdultEligibilityResult.VerifiedAdult) {
            return AdultAuthResult.Denied("Eligibility verification failed.")
        }
        val token = startFreshSession(state.sessionTimeoutSec)
        appendEvent("BIOMETRIC_AUTH_SUCCESS")
        return AdultAuthResult.Success(token, sessionExpiresAtMs)
    }

    fun setBiometricSecondFactor(enabled: Boolean): Result<Unit> {
        if (!isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val current = readState() ?: return Result.failure(IllegalStateException("Module not configured."))
        return writeState(current.copy(biometricEnabled = enabled))
    }

    fun setSessionTimeoutSec(seconds: Int): Result<Unit> {
        if (!isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val clamped = seconds.coerceIn(0, MAX_TIMEOUT_SEC)
        val current = readState() ?: return Result.failure(IllegalStateException("Module not configured."))
        return writeState(current.copy(sessionTimeoutSec = clamped)).also {
            touchSessionActivity()
        }
    }

    fun changeCredential(currentCredential: String, newCredential: String): Result<Unit> {
        val auth = authenticate(currentCredential)
        if (auth !is AdultAuthResult.Success) {
            val msg = when (auth) {
                is AdultAuthResult.LockedOut -> auth.message
                is AdultAuthResult.InvalidCredential -> auth.message
                is AdultAuthResult.Denied -> auth.message
                AdultAuthResult.NotConfigured -> "Module is not configured."
            }
            return Result.failure(SecurityException(msg))
        }
        val strengthError = validatePinStrength(newCredential)
        if (strengthError != null) {
            return Result.failure(IllegalArgumentException(strengthError))
        }
        val current = readState() ?: return Result.failure(IllegalStateException("State unavailable."))
        val salt = ByteArray(32).also { secureRandom.nextBytes(it) }
        val hash = hashCredential(newCredential.toCharArray(), salt, DEFAULT_PBKDF2_ITERATIONS)
        val updated = current.copy(
            passwordSaltB64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            passwordHashB64 = Base64.encodeToString(hash, Base64.NO_WRAP),
            pbkdf2Iterations = DEFAULT_PBKDF2_ITERATIONS,
            failedAttempts = 0,
            lockoutUntilMs = 0L,
        )
        lockSession("PIN_CHANGED")
        return writeState(updated).also { res ->
            if (res.isSuccess) appendEvent("PIN_CHANGED")
        }
    }

    fun disableModule(
        wipeIsolatedData: Boolean,
        keepAccountForReenable: Boolean = false,
    ): Result<Unit> {
        lockSession("MODULE_DISABLED")
        clearEmailVerification()
        val existing = readState()
        if (wipeIsolatedData) {
            runCatching {
                isolatedRootDir.listFiles()?.forEach { child ->
                    if (child.name != ".nomedia") child.deleteRecursively()
                }
            }
        }
        val nextState = if (keepAccountForReenable && existing != null && !wipeIsolatedData) {
            existing.copy(
                enabled = false,
                events = (existing.events + AdultSecurityEvent(clock(), "MODULE_DISABLED")).takeLast(MAX_EVENT_LOG),
            )
        } else {
            PersistedState(
                introSeen = false,
                enabled = false,
                events = listOf(AdultSecurityEvent(clock(), if (wipeIsolatedData) "DISABLED_AND_WIPED" else "MODULE_DISABLED")),
            )
        }
        return writeState(nextState)
    }

    fun emergencyResetAndWipe() {
        lockSession("ACCOUNT_DELETED")
        clearEmailVerification()
        otpResendAllowedAtMs = 0L
        runCatching {
            isolatedRootDir.listFiles()?.forEach { child ->
                if (child.name != ".nomedia") child.deleteRecursively()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                if (ks.containsAlias(KEYSTORE_ALIAS)) ks.deleteEntry(KEYSTORE_ALIAS)
            }
        }
        keyInvalidatedError = null
        testOnlySoftwareKey = null
    }

    fun encryptBytes(plainBytes: ByteArray): ByteArray {
        val key = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plainBytes)
        return ByteArray(1 + iv.size + ciphertext.size).also { out ->
            out[0] = iv.size.toByte()
            System.arraycopy(iv, 0, out, 1, iv.size)
            System.arraycopy(ciphertext, 0, out, 1 + iv.size, ciphertext.size)
        }
    }

    fun decryptBytes(payload: ByteArray): ByteArray {
        if (payload.size < 14) throw AEADBadTagException("Encrypted payload too short.")
        val ivLen = payload[0].toInt() and 0xFF
        if (ivLen !in 12..16 || payload.size <= 1 + ivLen + 16) {
            throw AEADBadTagException("Invalid IV header.")
        }
        val iv = payload.copyOfRange(1, 1 + ivLen)
        val ciphertext = payload.copyOfRange(1 + ivLen, payload.size)
        val key = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun startFreshSession(timeoutSec: Int): String {
        val raw = ByteArray(32).also { secureRandom.nextBytes(it) }
        val token = Base64.encodeToString(raw, Base64.NO_WRAP or Base64.URL_SAFE)
        val now = clock()
        activeSessionToken = token
        lastActivityMs = now
        sessionExpiresAtMs = if (timeoutSec > 0) now + (timeoutSec * 1000L) else now + 10_000L
        return token
    }

    private fun appendEvent(code: String) {
        val current = readState() ?: PersistedState()
        val next = (current.events + AdultSecurityEvent(clock(), code)).takeLast(MAX_EVENT_LOG)
        runCatching { writeState(current.copy(events = next)) }
    }

    private fun readState(): PersistedState? {
        if (!stateFile.exists() || stateFile.length() == 0L) return null
        return try {
            val raw = stateFile.readBytes()
            val o = JSONObject(String(decryptBytes(raw), Charsets.UTF_8))
            val eventsArr = o.optJSONArray("events") ?: JSONArray()
            val events = buildList {
                for (i in 0 until eventsArr.length()) {
                    val eo = eventsArr.optJSONObject(i) ?: continue
                    add(AdultSecurityEvent(eo.optLong("t"), eo.optString("c")))
                }
            }
            keyInvalidatedError = null
            PersistedState(
                introSeen = o.optBoolean("introSeen", false),
                enabled = o.optBoolean("enabled", false),
                passwordHashB64 = o.optString("hash", ""),
                passwordSaltB64 = o.optString("salt", ""),
                pbkdf2Iterations = o.optInt("iter", DEFAULT_PBKDF2_ITERATIONS),
                biometricEnabled = o.optBoolean("bio", false),
                sessionTimeoutSec = o.optInt("timeout", DEFAULT_TIMEOUT_SEC).coerceIn(0, MAX_TIMEOUT_SEC),
                failedAttempts = o.optInt("fails", 0),
                lockoutUntilMs = o.optLong("lockUntil", 0L),
                ageVerified = o.optBoolean("ageOk", false),
                ageProviderHost = o.optString("ageHost", ""),
                ageVerifiedAtMs = o.optLong("ageAt", 0L),
                ageExpiresAtMs = o.optLong("ageExp", 0L),
                fullName = o.optString("fullName", ""),
                email = o.optString("email", ""),
                emailVerified = o.optBoolean("emailVerified", false),
                emailVerifiedAtMs = o.optLong("emailVerifiedAt", 0L),
                confirmAdult18Plus = o.optBoolean("adult18Ok", false),
                events = events,
            )
        } catch (_: KeyPermanentlyInvalidatedException) {
            keyInvalidatedError = "Your device's security key was invalidated. Previously encrypted data cannot be recovered."
            lockSession("KEY_INVALIDATED")
            null
        } catch (_: AEADBadTagException) {
            keyInvalidatedError = "Encrypted security data failed integrity verification and cannot be unlocked."
            lockSession("INTEGRITY_FAILED")
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun writeState(state: PersistedState): Result<Unit> {
        return runCatching {
            val eventsArr = JSONArray().apply {
                state.events.forEach { ev ->
                    put(JSONObject().put("t", ev.timestampMs).put("c", ev.eventCode))
                }
            }
            val json = JSONObject().apply {
                put("introSeen", state.introSeen)
                put("enabled", state.enabled)
                put("hash", state.passwordHashB64)
                put("salt", state.passwordSaltB64)
                put("iter", state.pbkdf2Iterations)
                put("bio", state.biometricEnabled)
                put("timeout", state.sessionTimeoutSec)
                put("fails", state.failedAttempts)
                put("lockUntil", state.lockoutUntilMs)
                put("ageOk", state.ageVerified)
                put("ageHost", state.ageProviderHost)
                put("ageAt", state.ageVerifiedAtMs)
                put("ageExp", state.ageExpiresAtMs)
                put("fullName", state.fullName)
                put("email", state.email)
                put("emailVerified", state.emailVerified)
                put("emailVerifiedAt", state.emailVerifiedAtMs)
                put("adult18Ok", state.confirmAdult18Plus)
                put("events", eventsArr)
            }.toString()
            val encrypted = encryptBytes(json.toByteArray(Charsets.UTF_8))
            val tmp = File(isolatedRootDir, "security_state.tmp")
            tmp.writeBytes(encrypted)
            if (!tmp.renameTo(stateFile)) {
                stateFile.writeBytes(encrypted)
                tmp.delete()
            }
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        return try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            createKeystoreAesKey(useStrongBox = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
        } catch (_: Throwable) {
            testOnlySoftwareKey ?: run {
                if (isRobolectricOrJvmTest()) {
                    val kg = KeyGenerator.getInstance("AES").apply { init(256) }
                    kg.generateKey().also { testOnlySoftwareKey = it }
                } else {
                    throw SecurityException("Android Keystore hardware encryption is unavailable.")
                }
            }
        }
    }

    private fun createKeystoreAesKey(useStrongBox: Boolean): SecretKey {
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val specBuilder = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)

        if (useStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            specBuilder.setIsStrongBoxBacked(true)
        }

        return try {
            kg.init(specBuilder.build())
            kg.generateKey()
        } catch (_: Exception) {
            if (useStrongBox) createKeystoreAesKey(useStrongBox = false)
            else throw SecurityException("Unable to generate Android Keystore encryption key.")
        }
    }

    private fun isRobolectricOrJvmTest(): Boolean {
        return Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
            System.getProperty("java.vendor")?.contains("Android", ignoreCase = true) == false
    }

    private fun hashCredential(chars: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(chars, salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    companion object {
        @Volatile
        private var testOnlySoftwareKey: SecretKey? = null

        const val KEYSTORE_ALIAS = "kazistube_adult_mode_key_v1"
        const val MINIMUM_AGE_YEARS = 18
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        const val DEFAULT_PBKDF2_ITERATIONS = 210_000
        const val DEFAULT_TIMEOUT_SEC = 120
        const val MAX_TIMEOUT_SEC = 300
        const val MAX_OTP_ATTEMPTS = 5
        private const val MAX_EVENT_LOG = 50

        private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,63}$")
        private val OTP_CODE_REGEX = Regex("^[0-9]{6}$")

        fun normalizeEmail(rawEmail: String): String? {
            val clean = rawEmail.trim().lowercase()
            if (clean.length > 160 || !EMAIL_REGEX.matches(clean)) return null
            return clean
        }

        fun calculateAgeYears(dobIso: String, nowMs: Long = System.currentTimeMillis()): Int? {
            val match = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").matchEntire(dobIso.trim()) ?: return null
            val year = match.groupValues[1].toIntOrNull() ?: return null
            val month = match.groupValues[2].toIntOrNull() ?: return null
            val day = match.groupValues[3].toIntOrNull() ?: return null
            if (year < 1900 || month !in 1..12 || day !in 1..31) return null

            val dobCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                isLenient = false
                clear()
                set(year, month - 1, day)
            }
            val validDob = runCatching {
                dobCal.get(Calendar.YEAR) == year &&
                    dobCal.get(Calendar.MONTH) == month - 1 &&
                    dobCal.get(Calendar.DAY_OF_MONTH) == day
            }.getOrDefault(false)
            if (!validDob) return null

            val nowCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                timeInMillis = nowMs
            }
            if (dobCal.after(nowCal)) return null

            var age = nowCal.get(Calendar.YEAR) - dobCal.get(Calendar.YEAR)
            val nowMonth = nowCal.get(Calendar.MONTH)
            val dobMonth = dobCal.get(Calendar.MONTH)
            if (nowMonth < dobMonth ||
                (nowMonth == dobMonth && nowCal.get(Calendar.DAY_OF_MONTH) < dobCal.get(Calendar.DAY_OF_MONTH))
            ) {
                age--
            }
            return age.takeIf { it >= 0 }
        }

        fun computeLockoutDelayMs(failedAttempts: Int): Long = when {
            failedAttempts >= 10 -> 60 * 60 * 1000L
            failedAttempts >= 7 -> 15 * 60 * 1000L
            failedAttempts >= 5 -> 2 * 60 * 1000L
            failedAttempts >= 3 -> 30 * 1000L
            else -> 0L
        }

        fun formatLockoutDuration(seconds: Long): String = when {
            seconds >= 3600 -> "${(seconds + 59) / 3600}h"
            seconds >= 60 -> "${(seconds + 59) / 60}m"
            else -> "${seconds}s"
        }
    }
}
