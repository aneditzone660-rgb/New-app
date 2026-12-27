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
import com.kazistube.adultmode.data.AdultSiteAvailability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Manages real Android WebView profile isolation using AndroidX WebKit `ProfileStore`
 * (`MULTI_PROFILE`) when supported by the installed system WebView, and reports its
 * exact capability honestly when falling back to ephemeral single-profile mode.
 */
object AdultWebViewIsolation {
    const val PROFILE_NAME = "kazistube_adult_isolated_v1"
    const val ISOLATED_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
    private const val MAX_DOWNLOAD_BYTES = 500L * 1024L * 1024L // 500 MB safety cap

    private val BINARY_OR_MEDIA_EXTENSIONS = setOf(
        "mp4", "m4v", "webm", "mkv", "avi", "mov",
        "mp3", "m4a", "ogg", "aac", "wav", "flac",
        "pdf", "zip", "jpg", "jpeg", "png", "webp", "gif",
    )

    private val BLOCKED_DOWNLOAD_CONTENT_TYPES = setOf(
        "text/html",
        "application/xhtml+xml",
        "application/json",
        "application/xml",
        "text/xml",
        "text/plain",
    )

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .cookieJar(okhttp3.CookieJar.NO_COOKIES)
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
     * otherwise returns null so normal browser cookies are never read or leaked.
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

    fun destroyWebViewSafely(webView: WebView?) {
        if (webView == null) return
        runCatching {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.clearCache(true)
            webView.clearHistory()
            webView.clearFormData()
            webView.destroy()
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
        clearIsolatedBrowserData(
            activeWebViews = listOfNotNull(activeWebView),
            isolatedStore = isolatedStore,
        )
    }

    fun clearIsolatedBrowserData(
        activeWebViews: Collection<WebView>,
        isolatedStore: AdultIsolatedStore,
    ) {
        isolatedStore.clearTempAndCache()
        activeWebViews.forEach { wv ->
            runCatching {
                wv.stopLoading()
                wv.clearCache(true)
                wv.clearHistory()
                wv.clearFormData()
            }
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

    fun isBlockedDownloadContentType(contentType: String?, fileName: String): Boolean {
        val baseMime = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        if (baseMime.isEmpty()) return false
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return ext in BINARY_OR_MEDIA_EXTENSIONS && baseMime in BLOCKED_DOWNLOAD_CONTENT_TYPES
    }

    fun formatHttpDownloadError(code: Int): String = when (code) {
        401 -> "Download unauthorized (HTTP 401). Sign in or refresh the page."
        403 -> "Access denied (HTTP 403). The link may require an active session or be expired."
        404 -> "File not found (HTTP 404)."
        410 -> "Download link expired (HTTP 410)."
        429 -> "Too many requests (HTTP 429). Please retry later."
        in 500..599 -> "Server error (HTTP $code). Please retry later."
        else -> "HTTP $code while downloading file."
    }

    fun classifyAvailabilityCode(code: Int): AdultSiteAvailability = when (code) {
        in 200..399 -> AdultSiteAvailability.Reachable(code)
        401 -> AdultSiteAvailability.Restricted(code, "Authentication required (HTTP 401)")
        403 -> AdultSiteAvailability.Restricted(code, "Access restricted or bot-protected (HTTP 403)")
        451 -> AdultSiteAvailability.Restricted(code, "Unavailable for legal reasons (HTTP 451)")
        404, 410 -> AdultSiteAvailability.Unavailable("Page not found (HTTP $code)")
        429 -> AdultSiteAvailability.Restricted(code, "Rate limited (HTTP 429)")
        in 500..599 -> AdultSiteAvailability.Unavailable("Server error (HTTP $code)")
        else -> AdultSiteAvailability.Unavailable("Unexpected status (HTTP $code)")
    }

    /**
     * Checks live reachability of a safe public HTTPS shortcut on demand without
     * loading the full page into WebView or leaking normal browser cookies.
     * Never bypasses SSL/TLS validation.
     */
    suspend fun checkWebsiteAvailability(url: String): AdultSiteAvailability = withContext(Dispatchers.IO) {
        if (!AdultIsolatedStore.isSafeDirectoryUrl(url)) {
            return@withContext AdultSiteAvailability.Unavailable("Blocked non-HTTPS or unsafe URL")
        }
        runCatching {
            var currentUrl = url
            var useGetRange = false
            var hops = 0
            while (hops <= 5) {
                val reqBuilder = Request.Builder()
                    .url(currentUrl)
                    .header("User-Agent", ISOLATED_USER_AGENT)
                if (useGetRange) {
                    reqBuilder.get().header("Range", "bytes=0-0")
                } else {
                    reqBuilder.head()
                }
                val code: Int
                val location: String?
                probeClient.newCall(reqBuilder.build()).execute().use { resp ->
                    code = resp.code
                    location = resp.header("Location")
                }
                if (code in setOf(301, 302, 303, 307, 308) && !location.isNullOrBlank()) {
                    val resolvedNext = runCatching {
                        java.net.URI(currentUrl).resolve(location).toASCIIString()
                    }.getOrNull()
                    if (resolvedNext == null || !AdultIsolatedStore.isSafeDirectoryUrl(resolvedNext)) {
                        return@withContext AdultSiteAvailability.Unavailable("Redirected to non-HTTPS or unsafe host")
                    }
                    currentUrl = resolvedNext
                    hops++
                    continue
                }
                if (!useGetRange && (code == 405 || code == 501)) {
                    useGetRange = true
                    continue
                }
                return@withContext classifyAvailabilityCode(code)
            }
            AdultSiteAvailability.Unavailable("Too many redirects")
        }.getOrElse { err ->
            val msg = when (err) {
                is javax.net.ssl.SSLException -> "SSL certificate check failed"
                is java.net.UnknownHostException -> "Domain could not be resolved"
                is java.net.SocketTimeoutException -> "Connection timed out"
                else -> err.message?.take(60)?.ifBlank { "Unreachable" } ?: "Unreachable"
            }
            AdultSiteAvailability.Unavailable(msg)
        }
    }

    /**
     * Downloads a user-requested public HTTPS asset strictly inside the isolated downloads folder
     * (never written to MediaStore, Gallery, or public Downloads).
     * Cookies are attached ONLY from the isolated WebView profile — never from the normal browser.
     */
    suspend fun downloadToIsolatedStorage(
        url: String,
        suggestedFileName: String,
        isolatedStore: AdultIsolatedStore,
        referer: String? = null,
        onProgress: (percent: Int) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!AdultIsolatedStore.isSafeDirectoryUrl(url)) {
            return@withContext Result.failure(SecurityException("Only safe public HTTPS downloads are allowed."))
        }
        runCatching {
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", ISOLATED_USER_AGENT)
            if (!referer.isNullOrBlank() && AdultIsolatedStore.isSafeDirectoryUrl(referer)) {
                reqBuilder.header("Referer", referer)
            }
            // Strictly read cookies ONLY from the isolated profile when supported
            val isolatedCookie = runCatching { getIsolatedCookieManager()?.getCookie(url) }.getOrNull()
            if (!isolatedCookie.isNullOrBlank()) {
                reqBuilder.header("Cookie", isolatedCookie)
            }
            val response = httpClient.newCall(reqBuilder.build()).execute()
            response.use { resp ->
                if (!resp.isSuccessful) error(formatHttpDownloadError(resp.code))
                val finalUrl = resp.request.url.toString()
                if (!AdultIsolatedStore.isSafeDirectoryUrl(finalUrl)) {
                    throw SecurityException("Redirected to an unsafe or non-HTTPS destination.")
                }
                val contentType = resp.header("Content-Type")
                if (isBlockedDownloadContentType(contentType, suggestedFileName)) {
                    error("Server returned a webpage or error payload ($contentType) instead of a downloadable file.")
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
                                coroutineContext.ensureActive()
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
