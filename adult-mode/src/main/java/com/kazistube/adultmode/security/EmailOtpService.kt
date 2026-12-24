package com.kazistube.adultmode.security

import com.kazistube.adultmode.data.AdultIsolatedStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

sealed class EmailOtpSendResult {
    /**
     * Provider accepted the send request and emailed a 6-digit code.
     * [serverManaged] is true when the backend generates and verifies the OTP itself,
     * false when the caller/provider delegates hashed local challenge tracking.
     */
    data class Sent(
        val expiresInSeconds: Int = DEFAULT_EXPIRES_IN_SECONDS,
        val cooldownSeconds: Int = DEFAULT_COOLDOWN_SECONDS,
        val serverManaged: Boolean = true,
        val message: String = "A 6-digit verification code has been sent to your email. It expires in 5 minutes.",
    ) : EmailOtpSendResult()

    companion object {
        const val DEFAULT_EXPIRES_IN_SECONDS = 300
        const val DEFAULT_COOLDOWN_SECONDS = 60
    }

    data class Cooldown(val retryAfterSeconds: Long, val message: String) : EmailOtpSendResult()
    data class NotConfigured(val message: String) : EmailOtpSendResult()
    data class Failed(val message: String, val retryable: Boolean = true) : EmailOtpSendResult()
}

sealed class EmailOtpVerifyResult {
    data class Verified(
        val email: String,
        val verifiedAtMs: Long,
        val message: String = "Email verified successfully.",
    ) : EmailOtpVerifyResult()

    data class InvalidCode(val remainingAttempts: Int, val message: String) : EmailOtpVerifyResult()
    data class Expired(val message: String) : EmailOtpVerifyResult()
    data class LockedOut(val retryAfterSeconds: Long, val message: String) : EmailOtpVerifyResult()
    data class Failed(val message: String, val retryable: Boolean = true) : EmailOtpVerifyResult()
}

/**
 * Contract for sending and verifying 6-digit Email OTP codes.
 * Implementations must NEVER hardcode bypass codes or report success unless delivery succeeded.
 */
interface EmailOtpProvider {
    val isConfigured: Boolean
    suspend fun sendOtp(email: String): EmailOtpSendResult
    suspend fun verifyOtp(email: String, code: String): EmailOtpVerifyResult
}

/**
 * Default fail-closed provider used when no HTTPS OTP backend URL is configured.
 * Honestly reports the missing backend configuration with a clear retryable message.
 */
object UnconfiguredEmailOtpProvider : EmailOtpProvider {
    override val isConfigured: Boolean = false

    override suspend fun sendOtp(email: String): EmailOtpSendResult {
        return EmailOtpSendResult.NotConfigured(
            "Email OTP service is not configured in this build. Connect an HTTPS verification backend (ADULT_OTP_BASE_URL) to send real 6-digit codes, then tap Retry."
        )
    }

    override suspend fun verifyOtp(email: String, code: String): EmailOtpVerifyResult {
        return EmailOtpVerifyResult.Failed(
            "Email OTP verification service is unavailable. Connect an HTTPS verification backend and request a new code.",
            retryable = true,
        )
    }
}

/**
 * Real HTTPS OkHttp client for a privacy-preserving Email OTP backend.
 * Expected endpoints:
 * - POST {baseUrl}/send-otp    { "email": "user@example.com" }
 * - POST {baseUrl}/verify-otp  { "email": "user@example.com", "code": "123456" }
 */
class HttpEmailOtpProvider(
    rawBaseUrl: String,
    private val client: OkHttpClient = defaultClient(),
) : EmailOtpProvider {

    private val normalizedBaseUrl: String? = rawBaseUrl
        .trim()
        .trimEnd('/')
        .takeIf { it.isNotEmpty() && AdultIsolatedStore.isSafeDirectoryUrl(it) }

    override val isConfigured: Boolean
        get() = normalizedBaseUrl != null

    override suspend fun sendOtp(email: String): EmailOtpSendResult = withContext(Dispatchers.IO) {
        val base = normalizedBaseUrl
            ?: return@withContext UnconfiguredEmailOtpProvider.sendOtp(email)

        runCatching {
            val payload = JSONObject().put("email", email).toString()
            val request = Request.Builder()
                .url("$base/send-otp")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .header("Accept", "application/json")
                .build()

            client.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(rawBody) }.getOrNull()
                if (resp.isSuccessful) {
                    val ttl = json?.optInt("expiresInSeconds", EmailOtpSendResult.DEFAULT_EXPIRES_IN_SECONDS)
                        ?.coerceIn(60, 1800)
                        ?: EmailOtpSendResult.DEFAULT_EXPIRES_IN_SECONDS
                    EmailOtpSendResult.Sent(
                        expiresInSeconds = ttl,
                        cooldownSeconds = json?.optInt("cooldownSeconds", EmailOtpSendResult.DEFAULT_COOLDOWN_SECONDS)
                            ?.coerceIn(15, 300)
                            ?: EmailOtpSendResult.DEFAULT_COOLDOWN_SECONDS,
                        serverManaged = true,
                        message = json?.optString("message").orEmpty()
                            .ifBlank { "A 6-digit verification code has been sent to your email. It expires in ${ttl / 60} minutes." },
                    )
                } else {
                    val detail = json?.optString("message")
                        ?.ifBlank { json.optString("detail") }
                        .orEmpty()
                        .ifBlank { "Unable to send verification code (HTTP ${resp.code}). Please retry." }
                    when (resp.code) {
                        429 -> {
                            val wait = json?.optLong("retryAfterSeconds", 60L)?.coerceAtLeast(1L) ?: 60L
                            EmailOtpSendResult.Cooldown(wait, detail)
                        }
                        503 -> EmailOtpSendResult.NotConfigured(detail)
                        else -> EmailOtpSendResult.Failed(detail, retryable = true)
                    }
                }
            }
        }.getOrElse {
            EmailOtpSendResult.Failed(
                "Could not reach the email verification server. Check your internet connection and tap Retry.",
                retryable = true,
            )
        }
    }

    override suspend fun verifyOtp(email: String, code: String): EmailOtpVerifyResult = withContext(Dispatchers.IO) {
        val base = normalizedBaseUrl
            ?: return@withContext UnconfiguredEmailOtpProvider.verifyOtp(email, code)

        runCatching {
            val payload = JSONObject()
                .put("email", email)
                .put("code", code)
                .toString()
            val request = Request.Builder()
                .url("$base/verify-otp")
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .header("Accept", "application/json")
                .build()

            client.newCall(request).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(rawBody) }.getOrNull()
                if (resp.isSuccessful && (json?.optBoolean("verified", true) == true)) {
                    EmailOtpVerifyResult.Verified(
                        email = email,
                        verifiedAtMs = System.currentTimeMillis(),
                        message = json?.optString("message").orEmpty()
                            .ifBlank { "Email verified successfully." },
                    )
                } else {
                    val detail = json?.optString("message")
                        ?.ifBlank { json.optString("detail") }
                        .orEmpty()
                        .ifBlank { "Invalid or expired verification code. Please try again." }
                    when (resp.code) {
                        410 -> EmailOtpVerifyResult.Expired(detail)
                        429 -> EmailOtpVerifyResult.LockedOut(
                            json?.optLong("retryAfterSeconds", 60L)?.coerceAtLeast(1L) ?: 60L,
                            detail,
                        )
                        400, 401 -> EmailOtpVerifyResult.InvalidCode(
                            json?.optInt("remainingAttempts", 0)?.coerceAtLeast(0) ?: 0,
                            detail,
                        )
                        else -> EmailOtpVerifyResult.Failed(detail, retryable = true)
                    }
                }
            }
        }.getOrElse {
            EmailOtpVerifyResult.Failed(
                "Could not reach the email verification server. Check your connection and tap Retry.",
                retryable = true,
            )
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        fun createFromBaseUrl(rawBaseUrl: String): EmailOtpProvider {
            val clean = rawBaseUrl.trim()
            return if (clean.isEmpty()) UnconfiguredEmailOtpProvider else HttpEmailOtpProvider(clean)
        }
    }
}
