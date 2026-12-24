package com.example.adult

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.UserManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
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
 * Result of device supervision and age-assurance checks.
 * Adult Mode strictly follows a fail-closed model: anything other than [VerifiedAdult]
 * keeps the module disabled and blocks access.
 */
sealed class AdultEligibilityResult {
    data class VerifiedAdult(val providerHost: String, val expiresAtEpochMs: Long) : AdultEligibilityResult()
    data class PendingExternalVerification(val reason: String) : AdultEligibilityResult()
    data class DeniedSupervised(val reason: String) : AdultEligibilityResult()
    data class DeniedUnderage(val reason: String) : AdultEligibilityResult()
    data class DeniedUnavailable(val reason: String) : AdultEligibilityResult()
}

/**
 * Result of verifying the primary Adult Mode credential.
 */
sealed class AdultAuthResult {
    data class Success(val sessionToken: String, val expiresAtEpochMs: Long) : AdultAuthResult()
    data class LockedOut(val retryAfterSeconds: Long, val message: String) : AdultAuthResult()
    data class InvalidCredential(val remainingBeforeDelay: Int, val message: String) : AdultAuthResult()
    data class Denied(val message: String) : AdultAuthResult()
    data object NotConfigured : AdultAuthResult()
}

/**
 * Minimal stored security state encrypted at rest with Android Keystore AES-256-GCM.
 * Never holds plaintext credentials, ID documents, biometrics, or birthdates.
 */
data class AdultSecurityEvent(
    val timestampMs: Long,
    val eventCode: String,
)

data class AdultRegistrationDraft(
    val fullName: String,
    val dateOfBirthIso: String,
    val fatherName: String,
    val pin: String,
    val confirmPin: String,
)

sealed class AdultRegistrationOutcome {
    data class Activated(val sessionToken: String) : AdultRegistrationOutcome()
    data class PendingExternalAssurance(val calculatedAge: Int, val reason: String) : AdultRegistrationOutcome()
}

data class AdultProfileSummary(
    val fullName: String,
    val fatherName: String,
    val registeredPendingAssurance: Boolean,
)

/**
 * Interface for privacy-preserving external age-assurance providers.
 * Implementations must NOT collect or persist raw ID documents or biometrics locally.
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
 * - Denies supervised / restricted / demo accounts.
 * - Does NOT accept a self-declared birthday, checkbox, or PIN as legal age verification.
 * - Only returns [AdultEligibilityResult.VerifiedAdult] if a valid, non-expired
 *   external verification attestation exists.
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
            return AdultEligibilityResult.PendingExternalVerification(
                "Previous age-assurance verification has expired. Reverification is required before enabling Adult Mode."
            )
        }
        return AdultEligibilityResult.PendingExternalVerification(
            "Self-declared birthdays and PINs cannot verify legal age. Configure and complete a verified privacy-preserving HTTPS age-assurance check before enabling Adult Mode."
        )
    }
}

/**
 * Checks Android OS signals for supervised, restricted, or demo accounts.
 * Note: Android does not expose a universal private Family Link flag to all third-party
 * apps; this reports reliably detectable OS supervision/restriction flags honestly.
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
                // Multiple locked-down administrative restrictions strongly indicate a supervised/child/managed profile
                if (activeCount >= 2 || restrictions.getBoolean(UserManager.DISALLOW_INSTALL_APPS, false) &&
                    restrictions.getBoolean(UserManager.DISALLOW_MODIFY_ACCOUNTS, false)
                ) {
                    return "This account has active parental or administrative restrictions. Adult Mode cannot be enabled."
                }
            }
            null
        }.getOrNull()
    }
}

/**
 * Hardened, fail-closed security manager for the optional hidden Adult Mode.
 *
 * Safeguards:
 * - Separate Android Keystore AES-256-GCM key alias (`kazistube_adult_mode_key_v1`) with StrongBox request when available.
 * - Salted PBKDF2WithHmacSHA256 (210,000 iterations, 32-byte salt, constant-time compare).
 * - Persisted escalating rate limiting & lockout (cannot be reset by app restart).
 * - Short-lived in-memory-only session (always cleared on process death, background, screen lock, or timeout).
 * - Zero plaintext credentials, ID docs, URLs, or sensitive content in logs or storage.
 */
class AdultModeSecurityManager(
    private val context: Context,
    private val ageProvider: AgeAssuranceProvider = FailClosedAgeAssuranceProvider,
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

    // In-memory-only session state (never persisted to disk, Bundle, SavedStateHandle, or Room)
    @Volatile
    private var activeSessionToken: String? = null
    @Volatile
    private var sessionExpiresAtMs: Long = 0L
    @Volatile
    private var lastActivityMs: Long = 0L

    @Volatile
    var keyInvalidatedError: String? = null
        private set

    private data class PersistedState(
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
        val fatherName: String = "",
        val registeredPendingAssurance: Boolean = false,
        val events: List<AdultSecurityEvent> = emptyList(),
    )

    fun isEnabled(): Boolean {
        val state = readState() ?: return false
        if (!state.enabled || state.passwordHashB64.isBlank()) return false
        return evaluateEligibility(state) is AdultEligibilityResult.VerifiedAdult
    }

    fun isConfigured(): Boolean {
        val state = readState() ?: return false
        return state.enabled && state.passwordHashB64.isNotBlank() && state.passwordSaltB64.isNotBlank()
    }

    fun isRegisteredPendingAssurance(): Boolean {
        val state = readState() ?: return false
        return state.registeredPendingAssurance && !state.enabled
    }

    fun getAuthenticatedProfileSummary(): AdultProfileSummary? {
        if (!isSessionValid()) return null
        val state = readState() ?: return null
        return AdultProfileSummary(
            fullName = state.fullName,
            fatherName = state.fatherName,
            registeredPendingAssurance = state.registeredPendingAssurance,
        )
    }

    /**
     * Updates the owner's saved profile label fields after active authentication.
     * Raw DOB is never stored; profile fields remain encrypted at rest with AES-256-GCM.
     */
    fun updateProfile(fullName: String, fatherName: String): Result<AdultProfileSummary> {
        if (!isSessionValid()) return Result.failure(SecurityException("Authentication required."))
        val current = readState() ?: return Result.failure(IllegalStateException("Module not configured."))
        val cleanName = fullName.trim().take(80)
        val cleanFather = fatherName.trim().take(80)
        val updated = current.copy(fullName = cleanName, fatherName = cleanFather)
        return writeState(updated).map {
            appendEvent("PROFILE_UPDATED")
            touchSessionActivity()
            AdultProfileSummary(
                fullName = cleanName,
                fatherName = cleanFather,
                registeredPendingAssurance = updated.registeredPendingAssurance,
            )
        }
    }

    fun isBiometricSecondFactorEnabled(): Boolean = readState()?.biometricEnabled == true

    fun getSessionTimeoutSec(): Int = readState()?.sessionTimeoutSec ?: DEFAULT_TIMEOUT_SEC

    fun getRemainingLockoutSeconds(): Long {
        val state = readState() ?: return 0L
        val remaining = (state.lockoutUntilMs - clock()) / 1000L
        return remaining.coerceAtLeast(0L)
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
            AdultEligibilityResult.DeniedUnavailable("Age-assurance check could not be completed. Access remains disabled.")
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
        if (timeoutSec > 0) {
            sessionExpiresAtMs = now + (timeoutSec * 1000L)
        }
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

    /**
     * Validates password strength: minimum 8 characters, requires both letters and digits
     * OR 10+ characters of varied symbols/chars, rejects repeated/common weak passwords.
     */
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

    /**
     * Validates a dedicated Adult Mode PIN (6–16 characters).
     * Rejects repeated digits, common weak PINs, and ascending/descending runs.
     */
    fun validatePinStrength(pin: String): String? {
        val clean = pin.trim()
        if (clean.length < 6) {
            return "Adult Mode PIN must be at least 6 characters or digits."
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
     * Processes the Adult Mode registration form safely:
     * 1. Checks Android supervision/parental-control restrictions first.
     * 2. Calculates age strictly from Date of Birth (`YYYY-MM-DD`). Raw DOB is NEVER persisted.
     * 3. Rejects under-18 or invalid DOB immediately and keeps Adult Mode disabled.
     * 4. Validates strong PIN + exact confirmation and hashes with PBKDF2-HMAC-SHA256.
     * 5. Keeps Adult Mode FAIL-CLOSED (`PendingExternalAssurance`) unless a verified external
     *    age-assurance provider confirms eligibility (never accepts self-declared DOB/name/father's name as proof).
     */
    fun registerProfileAndPin(draft: AdultRegistrationDraft): Result<AdultRegistrationOutcome> {
        val supervision = DeviceSupervisionChecker.check(context)
        if (supervision != null) {
            appendEvent("SUPERVISION_DENIED")
            return Result.failure(SecurityException(supervision))
        }
        val age = calculateAgeYears(draft.dateOfBirthIso.trim(), clock())
            ?: return Result.failure(IllegalArgumentException("Enter a valid Date of Birth in YYYY-MM-DD format."))
        if (age < MINIMUM_AGE_YEARS) {
            appendEvent("UNDERAGE_REJECTED")
            return Result.failure(SecurityException("Access denied: You must be at least 18 years old to register for Adult Mode."))
        }
        val pinErr = validatePinStrength(draft.pin)
        if (pinErr != null) {
            return Result.failure(IllegalArgumentException(pinErr))
        }
        if (draft.pin != draft.confirmPin) {
            return Result.failure(IllegalArgumentException("Adult Mode PIN and confirmation do not match."))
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

        val salt = ByteArray(32).also { secureRandom.nextBytes(it) }
        val hash = hashCredential(draft.pin.toCharArray(), salt, DEFAULT_PBKDF2_ITERATIONS)
        val cleanName = draft.fullName.trim().take(80)
        val cleanFatherName = draft.fatherName.trim().take(80)

        return if (eligibility is AdultEligibilityResult.VerifiedAdult) {
            val updated = current.copy(
                enabled = true,
                passwordSaltB64 = Base64.encodeToString(salt, Base64.NO_WRAP),
                passwordHashB64 = Base64.encodeToString(hash, Base64.NO_WRAP),
                pbkdf2Iterations = DEFAULT_PBKDF2_ITERATIONS,
                failedAttempts = 0,
                lockoutUntilMs = 0L,
                fullName = cleanName,
                fatherName = cleanFatherName,
                registeredPendingAssurance = false,
            )
            val writeRes = writeState(updated)
            if (writeRes.isFailure) {
                return Result.failure(writeRes.exceptionOrNull() ?: IllegalStateException("Keystore error"))
            }
            appendEvent("MODULE_ENABLED")
            val token = startFreshSession(updated.sessionTimeoutSec)
            Result.success(AdultRegistrationOutcome.Activated(token))
        } else {
            // Fail-closed: save hashed PIN & optional profile metadata encrypted, but keep module DISABLED
            val reason = when (eligibility) {
                is AdultEligibilityResult.PendingExternalVerification -> eligibility.reason
                is AdultEligibilityResult.DeniedUnavailable -> eligibility.reason
                else -> "External privacy-preserving age verification is required before activation."
            }
            val pendingState = current.copy(
                enabled = false,
                passwordSaltB64 = Base64.encodeToString(salt, Base64.NO_WRAP),
                passwordHashB64 = Base64.encodeToString(hash, Base64.NO_WRAP),
                pbkdf2Iterations = DEFAULT_PBKDF2_ITERATIONS,
                failedAttempts = 0,
                lockoutUntilMs = 0L,
                fullName = cleanName,
                fatherName = cleanFatherName,
                registeredPendingAssurance = true,
            )
            val writeRes = writeState(pendingState)
            if (writeRes.isFailure) {
                return Result.failure(writeRes.exceptionOrNull() ?: IllegalStateException("Keystore error"))
            }
            appendEvent("REGISTRATION_PENDING_ASSURANCE")
            Result.success(AdultRegistrationOutcome.PendingExternalAssurance(age, reason))
        }
    }

    /**
     * Records a verified external age-assurance result (minimal metadata only:
     * never ID documents, photos, biometrics, or birthdates).
     */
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

    /**
     * Activates Adult Mode ONLY after passing supervision checks, verified age assurance,
     * and strong primary credential rules. Fails closed otherwise.
     */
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
                is AdultEligibilityResult.PendingExternalVerification -> eligibility.reason
                is AdultEligibilityResult.DeniedUnavailable -> eligibility.reason
                else -> "Eligibility verification failed."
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
            enabled = true,
            passwordSaltB64 = Base64.encodeToString(salt, Base64.NO_WRAP),
            passwordHashB64 = Base64.encodeToString(hash, Base64.NO_WRAP),
            pbkdf2Iterations = DEFAULT_PBKDF2_ITERATIONS,
            failedAttempts = 0,
            lockoutUntilMs = 0L,
        )
        val writeRes = writeState(updated)
        if (writeRes.isFailure) return Result.failure(writeRes.exceptionOrNull() ?: IllegalStateException("Keystore error"))
        appendEvent("MODULE_ENABLED")
        val token = startFreshSession(updated.sessionTimeoutSec)
        return Result.success(token)
    }

    /**
     * Authenticates primary credential with constant-time PBKDF2 verification and
     * persisted escalating brute-force lockouts.
     */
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
                is AdultEligibilityResult.PendingExternalVerification -> eligibility.reason
                is AdultEligibilityResult.DeniedUnderage -> eligibility.reason
                is AdultEligibilityResult.DeniedUnavailable -> eligibility.reason
                else -> "Access denied."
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
            val attempts = state.failedAttempts + 1
            val lockoutMs = computeLockoutDelayMs(attempts)
            val nextLockout = if (lockoutMs > 0L) now + lockoutMs else 0L
            writeState(state.copy(failedAttempts = attempts, lockoutUntilMs = nextLockout))
            appendEvent(if (lockoutMs > 0L) "LOCKOUT_TRIGGERED" else "AUTH_FAILED")
            if (lockoutMs > 0L) {
                val waitSec = (lockoutMs / 1000L).coerceAtLeast(1L)
                AdultAuthResult.LockedOut(
                    retryAfterSeconds = waitSec,
                    message = "Verification failed. Access temporarily locked for ${formatLockoutDuration(waitSec)}.",
                )
            } else {
                val remaining = (3 - attempts).coerceAtLeast(0)
                AdultAuthResult.InvalidCredential(
                    remainingBeforeDelay = remaining,
                    message = "Verification failed. Check your credential and try again.",
                )
            }
        }
    }

    /**
     * Grants a short-lived session ONLY after BiometricPrompt succeeds AND the module
     * is already enabled, eligible, and not currently locked out.
     */
    fun grantBiometricSession(): AdultAuthResult {
        val state = readState() ?: return AdultAuthResult.NotConfigured
        if (!state.enabled || !state.biometricEnabled) {
            return AdultAuthResult.Denied("Biometric second factor is not enabled.")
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

    /**
     * Changes the primary credential. Requires verifying the current credential
     * and immediately invalidates all active sessions.
     */
    fun changeCredential(currentCredential: String, newCredential: String): Result<Unit> {
        val auth = authenticate(currentCredential)
        if (auth !is AdultAuthResult.Success) {
            val msg = when (auth) {
                is AdultAuthResult.LockedOut -> auth.message
                is AdultAuthResult.InvalidCredential -> auth.message
                is AdultAuthResult.Denied -> auth.message
                AdultAuthResult.NotConfigured -> "Module is not configured."
                else -> "Current credential verification failed."
            }
            return Result.failure(SecurityException(msg))
        }
        val strengthError = validateCredentialStrength(newCredential)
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
        lockSession("CREDENTIAL_CHANGED")
        return writeState(updated).also { res ->
            if (res.isSuccess) appendEvent("CREDENTIAL_CHANGED")
        }
    }

    /**
     * Disables Adult Mode immediately, locks session, clears credential verifier,
     * and optionally deletes all isolated encrypted data.
     */
    fun disableModule(wipeIsolatedData: Boolean): Result<Unit> {
        lockSession("MODULE_DISABLED")
        if (wipeIsolatedData) {
            runCatching {
                isolatedRootDir.listFiles()?.forEach { child ->
                    if (child.name != ".nomedia") child.deleteRecursively()
                }
            }
        }
        val cleared = PersistedState(
            enabled = false,
            events = listOf(AdultSecurityEvent(clock(), if (wipeIsolatedData) "DISABLED_AND_WIPED" else "MODULE_DISABLED")),
        )
        return writeState(cleared)
    }

    /**
     * Emergency reset when owner is locked out or Keystore key was invalidated.
     * NEVER bypasses old credentials or exposes previously encrypted data.
     */
    fun emergencyResetAndWipe() {
        lockSession("EMERGENCY_RESET")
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

    // Encrypt / Decrypt helpers reused by AdultIsolatedStore (Android Keystore AES-256-GCM)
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
        sessionExpiresAtMs = if (timeoutSec > 0) now + (timeoutSec * 1000L) else now + (60L * 1000L)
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
            val jsonStr = String(decryptBytes(raw), Charsets.UTF_8)
            val o = JSONObject(jsonStr)
            val eventsArr = o.optJSONArray("events") ?: JSONArray()
            val events = buildList {
                for (i in 0 until eventsArr.length()) {
                    val eo = eventsArr.optJSONObject(i) ?: continue
                    add(AdultSecurityEvent(eo.optLong("t"), eo.optString("c")))
                }
            }
            keyInvalidatedError = null
            PersistedState(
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
                fatherName = o.optString("fatherName", ""),
                registeredPendingAssurance = o.optBoolean("regPending", false),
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
                put("fatherName", state.fatherName)
                put("regPending", state.registeredPendingAssurance)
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
            // Only reachable in pure JVM / Robolectric environments without AndroidKeyStore HAL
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
        // Fallback in-memory key strictly for JVM/Robolectric tests when AndroidKeyStore HAL is unavailable.
        // Shared across instances to mirror persistent AndroidKeyStore alias behavior across app restarts.
        @Volatile
        private var testOnlySoftwareKey: SecretKey? = null

        const val KEYSTORE_ALIAS = "kazistube_adult_mode_key_v1"
        const val MINIMUM_AGE_YEARS = 18
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        const val DEFAULT_PBKDF2_ITERATIONS = 210_000
        const val DEFAULT_TIMEOUT_SEC = 120
        const val MAX_TIMEOUT_SEC = 300
        private const val MAX_EVENT_LOG = 50

        /**
         * Accurately calculates age in completed years from an ISO `YYYY-MM-DD` date string.
         * Returns `null` if format is invalid, calendar day doesn't exist (e.g. Feb 30), or date is in the future.
         */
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
            failedAttempts >= 10 -> 60 * 60 * 1000L // 60 minutes
            failedAttempts >= 7 -> 15 * 60 * 1000L  // 15 minutes
            failedAttempts >= 5 -> 2 * 60 * 1000L   // 2 minutes
            failedAttempts >= 3 -> 30 * 1000L       // 30 seconds
            else -> 0L
        }

        fun formatLockoutDuration(seconds: Long): String = when {
            seconds >= 3600 -> "${(seconds + 59) / 3600}h"
            seconds >= 60 -> "${(seconds + 59) / 60}m"
            else -> "${seconds}s"
        }
    }
}
