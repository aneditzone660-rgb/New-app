package com.kazismodstube.admin.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * HTTPS-only API client for the KazisTube Admin backend.
 * Zero hardcoded credentials, emails, passwords, or tokens.
 */
object AdminApiClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    fun normalizeHttpsBaseUrl(raw: String): String? {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase()?.trim().orEmpty()
        if (host.isEmpty()) return null
        if (host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" || host == "169.254.169.254") {
            return null
        }
        return trimmed
    }

    private fun parseError(body: String, code: Int): String {
        val detail = runCatching { JSONObject(body).optString("detail", "") }.getOrDefault("")
        return detail.ifBlank { "Request failed (HTTP $code)" }
    }

    private suspend fun executeJson(
        baseUrl: String,
        path: String,
        method: String,
        token: String? = null,
        payload: JSONObject? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        val safeBase = normalizeHttpsBaseUrl(baseUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Enter a valid public https:// server URL."))
        runCatching {
            val builder = Request.Builder()
                .url("$safeBase$path")
                .header("Accept", "application/json")
            if (!token.isNullOrBlank()) {
                builder.header("Authorization", "Bearer $token")
            }
            extraHeaders.forEach { (k, v) -> if (v.isNotBlank()) builder.header(k, v) }
            val body = (payload?.toString() ?: "{}").toRequestBody(jsonMediaType)
            when (method) {
                "GET" -> builder.get()
                "POST" -> builder.post(body)
                "PUT" -> builder.put(body)
                else -> error("Unsupported method: $method")
            }
            client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error(parseError(text, resp.code))
                }
                if (text.isBlank()) JSONObject() else JSONObject(text)
            }
        }
    }

    suspend fun getBootstrapStatus(baseUrl: String): Result<BootstrapStatus> =
        executeJson(baseUrl, "/api/admin/bootstrap-status", "GET").map { json ->
            BootstrapStatus(
                initialized = json.optBoolean("initialized", false),
                requiresBootstrapToken = json.optBoolean("requires_bootstrap_token", false),
            )
        }

    suspend fun bootstrap(
        baseUrl: String,
        email: String,
        displayName: String,
        password: String,
        bootstrapToken: String,
        deviceId: String,
        deviceName: String,
    ): Result<AuthSessionResult> {
        val payload = JSONObject()
            .put("email", email.trim())
            .put("display_name", displayName.trim())
            .put("password", password)
            .put("device_id", deviceId)
            .put("device_name", deviceName)
            .put("bootstrap_token", bootstrapToken.trim())
        val headers = if (bootstrapToken.isNotBlank()) mapOf("X-Bootstrap-Token" to bootstrapToken.trim()) else emptyMap()
        return executeJson(baseUrl, "/api/admin/bootstrap", "POST", payload = payload, extraHeaders = headers)
            .map { parseAuthResult(it) }
    }

    suspend fun login(
        baseUrl: String,
        email: String,
        password: String,
        deviceId: String,
        deviceName: String,
    ): Result<AuthSessionResult> {
        val payload = JSONObject()
            .put("email", email.trim())
            .put("password", password)
            .put("device_id", deviceId)
            .put("device_name", deviceName)
        return executeJson(baseUrl, "/api/admin/login", "POST", payload = payload)
            .map { parseAuthResult(it) }
    }

    suspend fun logout(baseUrl: String, token: String): Result<Unit> =
        executeJson(baseUrl, "/api/admin/logout", "POST", token = token).map { Unit }

    suspend fun recoverPassword(
        baseUrl: String,
        email: String,
        recoveryCode: String,
        newPassword: String,
        revokeAllDevices: Boolean,
    ): Result<Int> {
        val payload = JSONObject()
            .put("email", email.trim())
            .put("recovery_code", recoveryCode.trim())
            .put("new_password", newPassword)
            .put("revoke_all_devices", revokeAllDevices)
        return executeJson(baseUrl, "/api/admin/recover", "POST", payload = payload)
            .map { it.optInt("revoked_sessions", 0) }
    }

    suspend fun getDashboard(baseUrl: String, token: String): Result<DashboardSummary> =
        executeJson(baseUrl, "/api/admin/dashboard", "GET", token = token).map { json ->
            DashboardSummary(
                totalUsers = json.optInt("total_users", 0),
                activeUsers = json.optInt("active_users", 0),
                activeSessions = json.optInt("active_sessions", 0),
                securityAlerts24h = json.optInt("security_alerts_24h", 0),
                downloads24h = json.optInt("downloads_24h", 0),
                totalDownloads = json.optInt("total_downloads", 0),
                latestVersionCode = json.optInt("latest_version_code", 2),
                latestVersionName = json.optString("latest_version_name", "2.0.0"),
                mandatoryUpdate = json.optBoolean("mandatory_update", false),
                maintenanceMode = json.optBoolean("maintenance_mode", false),
                currentAdminEmail = json.optString("current_admin_email", ""),
                currentAdminRole = json.optString("current_admin_role", "ADMIN"),
            )
        }

    suspend fun listUsers(baseUrl: String, token: String): Result<List<AdminUser>> =
        executeJson(baseUrl, "/api/admin/users", "GET", token = token).map { json ->
            parseJsonArray(json.optJSONArray("users")) { obj ->
                AdminUser(
                    id = obj.optInt("id"),
                    email = obj.optString("email"),
                    displayName = obj.optString("display_name"),
                    role = obj.optString("role"),
                    status = obj.optString("status"),
                    failedAttempts = obj.optInt("failed_attempts", 0),
                    createdAt = obj.optLong("created_at", 0L),
                    lastLoginAt = if (obj.isNull("last_login_at")) null else obj.optLong("last_login_at"),
                )
            }
        }

    suspend fun updateUserStatus(baseUrl: String, token: String, userId: Int, status: String): Result<Unit> =
        executeJson(
            baseUrl,
            "/api/admin/users/$userId/status",
            "POST",
            token = token,
            payload = JSONObject().put("status", status),
        ).map { Unit }

    suspend fun getVersion(baseUrl: String, token: String): Result<VersionConfig> =
        executeJson(baseUrl, "/api/admin/version", "GET", token = token).map { obj ->
            VersionConfig(
                latestVersionCode = obj.optInt("latest_version_code", 2),
                latestVersionName = obj.optString("latest_version_name", "2.0.0"),
                minSupportedVersionCode = obj.optInt("min_supported_version_code", 1),
                mandatoryUpdate = obj.optBoolean("mandatory_update", false),
                updateTitle = obj.optString("update_title", ""),
                updateNotes = obj.optString("update_notes", ""),
                apkDownloadUrl = obj.optString("apk_download_url", ""),
                updatedAt = obj.optLong("updated_at", 0L),
            )
        }

    suspend fun updateVersion(baseUrl: String, token: String, cfg: VersionConfig): Result<Unit> {
        val payload = JSONObject()
            .put("latest_version_code", cfg.latestVersionCode)
            .put("latest_version_name", cfg.latestVersionName.trim())
            .put("min_supported_version_code", cfg.minSupportedVersionCode)
            .put("mandatory_update", cfg.mandatoryUpdate)
            .put("update_title", cfg.updateTitle.trim())
            .put("update_notes", cfg.updateNotes.trim())
            .put("apk_download_url", cfg.apkDownloadUrl.trim())
        return executeJson(baseUrl, "/api/admin/version", "PUT", token = token, payload = payload).map { Unit }
    }

    suspend fun getAppConfig(baseUrl: String, token: String): Result<AppRemoteConfig> =
        executeJson(baseUrl, "/api/admin/config", "GET", token = token).map { obj ->
            AppRemoteConfig(
                maintenanceMode = obj.optBoolean("maintenance_mode", false),
                announcement = obj.optString("announcement", ""),
                maxConcurrentDownloads = obj.optInt("max_concurrent_downloads", 2),
                adultModeGloballyEnabled = obj.optBoolean("adult_mode_globally_enabled", true),
                defaultLanguage = obj.optString("default_language", "EN"),
                updatedAt = obj.optLong("updated_at", 0L),
            )
        }

    suspend fun updateAppConfig(baseUrl: String, token: String, cfg: AppRemoteConfig): Result<Unit> {
        val payload = JSONObject()
            .put("maintenance_mode", cfg.maintenanceMode)
            .put("announcement", cfg.announcement.trim())
            .put("max_concurrent_downloads", cfg.maxConcurrentDownloads)
            .put("adult_mode_globally_enabled", cfg.adultModeGloballyEnabled)
            .put("default_language", cfg.defaultLanguage)
        return executeJson(baseUrl, "/api/admin/config", "PUT", token = token, payload = payload).map { Unit }
    }

    suspend fun getStats(baseUrl: String, token: String): Result<List<StatBucket>> =
        executeJson(baseUrl, "/api/admin/stats", "GET", token = token).map { json ->
            parseJsonArray(json.optJSONArray("by_event_type")) { obj ->
                StatBucket(
                    eventType = obj.optString("event_type"),
                    count = obj.optInt("count", 0),
                )
            }
        }

    suspend fun getSecurityEvents(baseUrl: String, token: String): Result<List<SecurityEventItem>> =
        executeJson(baseUrl, "/api/admin/security-events", "GET", token = token).map { json ->
            parseJsonArray(json.optJSONArray("events")) { obj ->
                SecurityEventItem(
                    id = obj.optInt("id"),
                    severity = obj.optString("severity"),
                    eventType = obj.optString("event_type"),
                    actorEmail = obj.optString("actor_email"),
                    deviceName = obj.optString("device_name"),
                    details = obj.optString("details"),
                    createdAt = obj.optLong("created_at", 0L),
                )
            }
        }

    suspend fun getAuditLogs(baseUrl: String, token: String): Result<List<AuditLogItem>> =
        executeJson(baseUrl, "/api/admin/audit-logs", "GET", token = token).map { json ->
            parseJsonArray(json.optJSONArray("logs")) { obj ->
                AuditLogItem(
                    id = obj.optInt("id"),
                    actorEmail = obj.optString("actor_email"),
                    action = obj.optString("action"),
                    target = obj.optString("target"),
                    details = obj.optString("details"),
                    createdAt = obj.optLong("created_at", 0L),
                )
            }
        }

    suspend fun listSessions(baseUrl: String, token: String): Result<List<AdminSessionItem>> =
        executeJson(baseUrl, "/api/admin/sessions", "GET", token = token).map { json ->
            parseJsonArray(json.optJSONArray("sessions")) { obj ->
                AdminSessionItem(
                    id = obj.optInt("id"),
                    userId = obj.optInt("user_id"),
                    email = obj.optString("email"),
                    deviceId = obj.optString("device_id"),
                    deviceName = obj.optString("device_name"),
                    createdAt = obj.optLong("created_at", 0L),
                    lastSeenAt = obj.optLong("last_seen_at", 0L),
                    expiresAt = obj.optLong("expires_at", 0L),
                    revokedAt = if (obj.isNull("revoked_at")) null else obj.optLong("revoked_at"),
                    isCurrent = obj.optBoolean("is_current", false),
                    isActive = obj.optBoolean("is_active", false),
                )
            }
        }

    suspend fun revokeSession(baseUrl: String, token: String, sessionId: Int): Result<Unit> =
        executeJson(baseUrl, "/api/admin/sessions/$sessionId/revoke", "POST", token = token).map { Unit }

    suspend fun revokeAllSessions(baseUrl: String, token: String, includeCurrent: Boolean): Result<Int> =
        executeJson(
            baseUrl,
            "/api/admin/sessions/revoke-all",
            "POST",
            token = token,
            payload = JSONObject().put("include_current", includeCurrent),
        ).map { it.optInt("revoked_count", 0) }

    internal fun parseAuthResult(json: JSONObject): AuthSessionResult {
        val u = json.getJSONObject("user")
        val codesArr = json.optJSONArray("recovery_codes")
        val codes = mutableListOf<String>()
        if (codesArr != null) {
            for (i in 0 until codesArr.length()) {
                codes.add(codesArr.optString(i))
            }
        }
        return AuthSessionResult(
            accessToken = json.getString("access_token"),
            sessionId = json.optInt("session_id", 0),
            expiresAt = json.optLong("expires_at", 0L),
            user = AdminUser(
                id = u.optInt("id"),
                email = u.optString("email"),
                displayName = u.optString("display_name"),
                role = u.optString("role"),
                status = u.optString("status"),
            ),
            recoveryCodes = codes,
        )
    }

    private fun <T> parseJsonArray(array: JSONArray?, mapper: (JSONObject) -> T): List<T> {
        if (array == null) return emptyList()
        val out = ArrayList<T>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            out.add(mapper(obj))
        }
        return out
    }
}
