package com.example.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

data class RemoteAppConfig(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val minSupportedVersionCode: Int,
    val mandatoryUpdate: Boolean,
    val updateTitle: String,
    val updateNotes: String,
    val apkDownloadUrl: String,
    val maintenanceMode: Boolean,
    val announcement: String,
    val maxConcurrentDownloads: Int,
) {
    fun hasUpdateFor(currentVersionCode: Int): Boolean = latestVersionCode > currentVersionCode
    fun requiresForceUpdate(currentVersionCode: Int): Boolean =
        mandatoryUpdate && (latestVersionCode > currentVersionCode || currentVersionCode < minSupportedVersionCode)
}

/**
 * Optional HTTPS-only client for fetching non-sensitive version, update notice,
 * and remote configuration published by the KazisTube Admin backend.
 * Contains zero embedded admin credentials or secrets.
 */
object RemoteConfigClient {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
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

    suspend fun fetchConfig(serverBaseUrl: String): Result<RemoteAppConfig> = withContext(Dispatchers.IO) {
        val base = normalizeHttpsBaseUrl(serverBaseUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Enter a valid public https:// server URL."))
        runCatching {
            val req = Request.Builder()
                .url("$base/api/app/config")
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Server returned HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val apkUrlRaw = json.optString("apk_download_url", "").trim()
                val safeApkUrl = if (apkUrlRaw.startsWith("https://", ignoreCase = true)) apkUrlRaw else ""
                RemoteAppConfig(
                    latestVersionCode = json.optInt("latest_version_code", 0),
                    latestVersionName = json.optString("latest_version_name", ""),
                    minSupportedVersionCode = json.optInt("min_supported_version_code", 1),
                    mandatoryUpdate = json.optBoolean("mandatory_update", false),
                    updateTitle = json.optString("update_title", "Update Available"),
                    updateNotes = json.optString("update_notes", ""),
                    apkDownloadUrl = safeApkUrl,
                    maintenanceMode = json.optBoolean("maintenance_mode", false),
                    announcement = json.optString("announcement", ""),
                    maxConcurrentDownloads = json.optInt("max_concurrent_downloads", 2).coerceIn(1, 3),
                )
            }
        }
    }
}
