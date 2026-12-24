package com.example.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

object NetworkConnectivityHelper {

    fun isInternetAvailable(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        // Accept either NET_CAPABILITY_INTERNET or active transport (some emulators/VPNs lag VALIDATED)
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
    }

    fun isOnWifiOrEthernet(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    fun observeConnectivity(context: Context): Flow<Boolean> = callbackFlow {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm == null) {
            trySend(true)
            close()
            return@callbackFlow
        }

        trySend(isInternetAvailable(context))

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(isInternetAvailable(context))
            }

            override fun onLost(network: Network) {
                trySend(isInternetAvailable(context))
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                trySend(isInternetAvailable(context))
            }
        }

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(request, callback) }

        awaitClose {
            runCatching { cm.unregisterNetworkCallback(callback) }
        }
    }.distinctUntilChanged()

    /**
     * Classifies an Android WebView error code into an honest human-readable message
     * so DNS, timeout, HTTP, and offline issues are never mislabeled as "No Internet".
     */
    fun describeWebViewError(errorCode: Int, rawDescription: String, isOnline: Boolean): Pair<String, String> {
        val desc = rawDescription.trim()
        return when {
            !isOnline || desc.contains("ERR_INTERNET_DISCONNECTED", ignoreCase = true) ->
                "No Internet Connection" to "Your device appears to be offline. Reconnect to Wi-Fi or mobile data and tap Retry."
            desc.contains("ERR_ADDRESS_UNREACHABLE", ignoreCase = true) ->
                "Server Address Unreachable" to "Your device is online, but this website's IP address could not be reached. The site may be down, experiencing a temporary routing/IPv6 issue, or blocked by your ISP/network."
            desc.contains("ERR_NETWORK_CHANGED", ignoreCase = true) ->
                "Network Changed" to "Your connection switched while loading this page. Tap Retry to reload."
            errorCode == android.webkit.WebViewClient.ERROR_HOST_LOOKUP ||
                desc.contains("ERR_NAME_NOT_RESOLVED", ignoreCase = true) ->
                "Site Address Not Found" to "DNS lookup failed for this domain. Check the URL spelling, DNS settings, or try again."
            errorCode == android.webkit.WebViewClient.ERROR_TIMEOUT ||
                desc.contains("ERR_CONNECTION_TIMED_OUT", ignoreCase = true) ||
                desc.contains("TIMED_OUT", ignoreCase = true) ->
                "Connection Timed Out" to "The server took too long to respond. Try refreshing in a moment."
            errorCode == android.webkit.WebViewClient.ERROR_CONNECT ||
                desc.contains("ERR_CONNECTION_REFUSED", ignoreCase = true) ||
                desc.contains("ERR_CONNECTION_RESET", ignoreCase = true) ||
                desc.contains("ERR_CONNECTION_CLOSED", ignoreCase = true) ->
                "Could Not Connect" to "The website refused, closed, or reset the connection."
            errorCode == android.webkit.WebViewClient.ERROR_FAILED_SSL_HANDSHAKE ||
                desc.contains("ERR_CERT_", ignoreCase = true) ||
                desc.contains("ERR_SSL_", ignoreCase = true) ->
                "Secure Connection Failed" to "SSL certificate verification failed. KazisTube strictly blocks untrusted certificates."
            errorCode == android.webkit.WebViewClient.ERROR_TOO_MANY_REQUESTS ->
                "Too Many Requests" to "This website temporarily rate-limited your connection. Wait a moment and retry."
            errorCode == android.webkit.WebViewClient.ERROR_UNSUPPORTED_SCHEME ->
                "Unsupported Link" to "This link uses a scheme outside standard web browsing."
            else -> "Page Could Not Load" to desc.ifBlank { "The website returned an unexpected loading error." }
        }
    }

    /**
     * Builds accurate, honest HTTP failure messages for downloads.
     */
    fun describeHttpDownloadError(statusCode: Int, retryAfterSec: Long? = null): String = when (statusCode) {
        401 -> "Authentication required (HTTP 401). Sign in via the Browser or verify link permissions."
        403 -> "Access denied (HTTP 403). The media link may have expired, blocked hotlinking, or require browser session cookies."
        404 -> "Media not found (HTTP 404). The file may have been removed or moved."
        410 -> "Media link expired (HTTP 410). Re-open the source page to extract a fresh link."
        416 -> "Server rejected resume offset (HTTP 416). Restarting from 0 bytes is required."
        429 -> if (retryAfterSec != null && retryAfterSec > 0) {
            "Rate limited by server (HTTP 429). Try again after ${retryAfterSec}s."
        } else {
            "Rate limited by server (HTTP 429). Wait a moment and tap Retry."
        }
        in 500..599 -> "Remote server error (HTTP $statusCode). Try again shortly."
        else -> "Download rejected by server (HTTP $statusCode)."
    }

    /**
     * Formats real video dimensions honestly. Never invents fake resolutions like "1024p".
     */
    fun formatResolutionLabel(width: Int, height: Int, fallbackContainer: String = "Video"): String {
        if (width <= 0 && height <= 0) return fallbackContainer.uppercase()
        val w = if (width > 0) width else 0
        val h = if (height > 0) height else 0
        if (w > 0 && h > 0) {
            // Map standard broadcast/web video heights accurately
            val shortSide = minOf(w, h)
            val longSide = maxOf(w, h)
            return when {
                shortSide in 2100..2200 || longSide in 3800..4100 -> "4K"
                shortSide in 1400..1460 -> "1440p"
                shortSide in 1060..1100 -> "1080p"
                shortSide in 700..740 -> "720p"
                shortSide in 470..500 -> "480p"
                shortSide in 350..380 -> "360p"
                shortSide in 230..260 -> "240p"
                shortSide in 135..160 -> "144p"
                else -> "${w}×${h}"
            }
        }
        return if (h > 0) "${h}p" else "${w}px wide"
    }
}
