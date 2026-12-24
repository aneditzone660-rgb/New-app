package com.kazistube.adultmode.browser

import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.kazistube.adultmode.data.AdultBrowserIsolationStatus
import com.kazistube.adultmode.data.AdultIsolatedStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Manages real Android WebView profile isolation using AndroidX WebKit `ProfileStore`
 * (`MULTI_PROFILE`) when supported by the installed system WebView, and reports its
 * exact capability honestly when falling back to ephemeral single-profile mode.
 */
object AdultWebViewIsolation {
    const val PROFILE_NAME = "kazistube_adult_isolated_v1"
    private const val MAX_DOWNLOAD_BYTES = 500L * 1024L * 1024L // 500 MB safety cap

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun isMultiProfileSupported(): Boolean {
        return runCatching {
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        }.getOrDefault(false)
    }

    fun getIsolationStatus(): AdultBrowserIsolationStatus {
        val supported = isMultiProfileSupported()
        return if (supported) {
            AdultBrowserIsolationStatus(
                multiProfileSupported = true,
                profileName = PROFILE_NAME,
                modeLabel = "Dedicated WebView Profile",
                details = "This device's WebView supports multi-profile isolation. Adult Mode cookies, cache, and website storage live inside a separate profile ($PROFILE_NAME) isolated from the normal KazisTube browser.",
            )
        } else {
            AdultBrowserIsolationStatus(
                multiProfileSupported = false,
                profileName = "ephemeral_fallback",
                modeLabel = "Ephemeral Fallback (No OS Multi-Profile)",
                details = "This Android WebView build does not support MULTI_PROFILE. Adult Mode disables DOM storage and caching, blocks third-party cookies, and wipes temporary session data on exit, but OS-level cookie partitioning is limited by the system WebView.",
            )
        }
    }

    /**
     * Attaches the dedicated isolated WebView profile when supported.
     * Returns true if true OS-level profile separation was applied.
     */
    fun attachIsolatedProfile(webView: WebView): Boolean {
        if (!isMultiProfileSupported()) return false
        return runCatching {
            ProfileStore.getInstance().getOrCreateProfile(PROFILE_NAME)
            WebViewCompat.setProfile(webView, PROFILE_NAME)
            true
        }.getOrDefault(false)
    }

    /**
     * Returns the isolated profile's CookieManager when MULTI_PROFILE is supported;
     * otherwise returns the shared CookieManager strictly for ephemeral cleanup warnings.
     */
    fun getIsolatedCookieManager(): CookieManager? {
        return if (isMultiProfileSupported()) {
            runCatching {
                ProfileStore.getInstance().getOrCreateProfile(PROFILE_NAME).cookieManager
            }.getOrNull()
        } else {
            null
        }
    }

    /**
     * Clears ONLY the Adult Mode WebView profile's cookies, storage, and cache.
     * Never wipes normal KazisTube browser cookies when MULTI_PROFILE is supported.
     */
    fun clearIsolatedBrowserData(
        activeWebView: WebView? = null,
        isolatedStore: AdultIsolatedStore,
    ) {
        isolatedStore.clearTempAndCache()
        runCatching {
            activeWebView?.clearCache(true)
            activeWebView?.clearHistory()
            activeWebView?.clearFormData()
        }
        if (isMultiProfileSupported()) {
            runCatching {
                val profile: Profile = ProfileStore.getInstance().getProfile(PROFILE_NAME) ?: return@runCatching
                profile.cookieManager.removeAllCookies(null)
                profile.cookieManager.flush()
                profile.webStorage.deleteAllData()
                profile.geolocationPermissions.clearAll()
            }
        } else {
            // In fallback mode we cannot safely partition cookies from the default profile;
            // only clear ephemeral WebView instance cache/history/form data here without
            // silently wiping the user's normal browser login cookies unless they ask.
            runCatching {
                WebStorage.getInstance().deleteAllData()
            }
        }
    }

    /**
     * Permanently deletes the isolated WebView profile from ProfileStore during account deletion.
     */
    fun deleteIsolatedProfileIfSupported() {
        if (!isMultiProfileSupported()) return
        runCatching {
            ProfileStore.getInstance().deleteProfile(PROFILE_NAME)
        }
    }

    /**
     * Downloads a user-requested public HTTPS asset strictly inside the isolated downloads folder
     * (never written to MediaStore, Gallery, or public Downloads).
     */
    suspend fun downloadToIsolatedStorage(
        url: String,
        suggestedFileName: String,
        isolatedStore: AdultIsolatedStore,
        onProgress: (percent: Int) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!AdultIsolatedStore.isSafeDirectoryUrl(url)) {
            return@withContext Result.failure(SecurityException("Only safe public HTTPS downloads are allowed."))
        }
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "KazisTube-Isolated/1.0")
                .build()
            val response = httpClient.newCall(request).execute()
            response.use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code} while downloading file.")
                val finalUrl = resp.request.url.toString()
                if (!AdultIsolatedStore.isSafeDirectoryUrl(finalUrl)) {
                    throw SecurityException("Redirected to an unsafe or non-HTTPS destination.")
                }
                val body = resp.body ?: error("Empty response body.")
                val contentLength = body.contentLength()
                if (contentLength > MAX_DOWNLOAD_BYTES) {
                    error("File exceeds the 500 MB isolated download safety limit.")
                }
                val target = isolatedStore.createIsolatedDownloadTarget(suggestedFileName)
                val tmp = File(isolatedStore.isolatedTempDir, "${target.name}.part")
                try {
                    body.byteStream().use { input ->
                        tmp.outputStream().use { output ->
                            val buf = ByteArray(16 * 1024)
                            var total = 0L
                            var lastPct = -1
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                total += read
                                if (total > MAX_DOWNLOAD_BYTES) {
                                    error("File exceeded the 500 MB isolated download safety limit.")
                                }
                                output.write(buf, 0, read)
                                if (contentLength > 0L) {
                                    val pct = ((total * 100L) / contentLength).toInt().coerceIn(0, 99)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        onProgress(pct)
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                    onProgress(100)
                    target
                } catch (e: Exception) {
                    tmp.delete()
                    throw e
                }
            }
        }
    }
}
