package com.example.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadLocation
import com.example.data.db.DownloadStatus
import com.example.data.repository.KazisRepository
import com.example.media.ManifestParsers
import com.example.media.MediaExtractorEngine
import com.example.model.DetectedMedia
import com.example.model.MediaFormatOption
import com.example.util.UrlAndFormatUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap

data class DownloadNotificationSnapshot(
    val activeCount: Int = 0,
    val primaryTitle: String = "",
    val progressPercent: Int = 0,
    val speedBytesPerSec: Long = 0L,
    val lastCompletedTitle: String? = null,
    val lastFailedMessage: String? = null,
)

class KazisDownloadManager(
    private val context: Context,
    private val repository: KazisRepository,
    private val okHttpClient: OkHttpClient,
    private val extractorEngine: MediaExtractorEngine,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val pauseFlags = ConcurrentHashMap<Long, Boolean>()
    private val cancelFlags = ConcurrentHashMap<Long, Boolean>()
    private val queueMutex = Mutex()

    private val _notificationSnapshot = MutableStateFlow(DownloadNotificationSnapshot())
    val notificationSnapshot: StateFlow<DownloadNotificationSnapshot> =
        _notificationSnapshot.asStateFlow()

    init {
        // Recover cleanly after process restarts without faking progress
        scope.launch {
            repository.pauseActiveOnStartup()
        }
    }

    suspend fun enqueueDownload(
        media: DetectedMedia,
        format: MediaFormatOption,
        customFileName: String,
        location: DownloadLocation,
    ): Result<Long> {
        if (format.isDrmProtected || media.isDrmProtected) {
            return Result.failure(IllegalStateException("This stream is DRM-protected and cannot be downloaded."))
        }
        if (format.isDash && format.requiresMuxing) {
            return Result.failure(
                IllegalStateException(
                    "DASH adaptive tracks require audio/video muxing. Configure an optional self-hosted backend or pick a direct MP4/HLS stream."
                )
            )
        }
        if (!UrlAndFormatUtils.isSafeWebUrl(format.url)) {
            return Result.failure(IllegalArgumentException("Invalid media URL."))
        }

        val settings = repository.getSettings()
        if (settings.wifiOnly && !isOnWifi()) {
            return Result.failure(IllegalStateException("Wi-Fi only mode is enabled in Settings. Connect to Wi-Fi or disable the restriction."))
        }

        val freeSpace = DownloadStorageHelper.getAvailableBytes(context)
        if (format.fileSizeBytes > 0 && format.fileSizeBytes + 20_000_000L > freeSpace) {
            return Result.failure(IllegalStateException("Insufficient storage space (${UrlAndFormatUtils.formatBytes(freeSpace)} available)."))
        }

        val ext = when {
            format.isHls -> if (format.isAudioOnly) "m4a" else "ts"
            else -> format.container.lowercase().ifBlank { "mp4" }
        }
        val finalName = UrlAndFormatUtils.sanitizeFileName(customFileName.ifBlank { media.title }, ext)

        val id = repository.insertDownload(
            DownloadEntity(
                title = media.title.ifBlank { finalName },
                sourcePageUrl = media.sourcePageUrl,
                mediaUrl = format.url,
                fileName = finalName,
                formatLabel = format.container.uppercase(),
                resolutionLabel = format.resolutionLabel,
                mimeType = format.mimeType.ifBlank { UrlAndFormatUtils.mimeTypeForExtension(ext) },
                thumbnailUrl = media.thumbnailUrl,
                totalBytes = format.fileSizeBytes,
                downloadedBytes = 0L,
                status = DownloadStatus.QUEUED.name,
                supportsResume = format.supportsResume && !format.isHls,
                isHls = format.isHls,
                downloadLocation = location.name,
            )
        )

        triggerQueueProcessing()
        DownloadForegroundService.startOrUpdate(context)
        return Result.success(id)
    }

    fun pauseDownload(id: Long) {
        pauseFlags[id] = true
        val job = activeJobs[id]
        if (job != null) {
            job.cancel()
        } else {
            scope.launch {
                repository.updateDownloadStatus(id, DownloadStatus.PAUSED, error = null)
                refreshNotificationState()
            }
        }
    }

    fun resumeDownload(id: Long) {
        scope.launch {
            val entity = repository.getDownload(id) ?: return@launch
            if (entity.isHls || !entity.supportsResume) {
                // Honestly restart from beginning if server doesn't advertise Range resume
                DownloadStorageHelper.getTempFile(context, entity.id, entity.fileName).delete()
                repository.updateDownloadProgress(
                    id = id,
                    status = DownloadStatus.QUEUED,
                    downloaded = 0L,
                    total = entity.totalBytes,
                    speed = 0L,
                    eta = -1L,
                    supportsResume = entity.supportsResume,
                )
            } else {
                repository.updateDownloadStatus(id, DownloadStatus.QUEUED, error = null)
            }
            pauseFlags.remove(id)
            cancelFlags.remove(id)
            triggerQueueProcessing()
            DownloadForegroundService.startOrUpdate(context)
        }
    }

    fun retryDownload(id: Long) {
        resumeDownload(id)
    }

    fun cancelDownload(id: Long) {
        cancelFlags[id] = true
        pauseFlags.remove(id)
        val job = activeJobs[id]
        if (job != null) {
            job.cancel()
        } else {
            scope.launch {
                val entity = repository.getDownload(id)
                if (entity != null) {
                    DownloadStorageHelper.getTempFile(context, entity.id, entity.fileName).delete()
                }
                repository.updateDownloadStatus(id, DownloadStatus.CANCELLED, error = null)
                refreshNotificationState()
            }
        }
    }

    fun deleteDownloadAndFile(entity: DownloadEntity) {
        cancelFlags[entity.id] = true
        activeJobs[entity.id]?.cancel()
        scope.launch {
            DownloadStorageHelper.deleteStoredFile(context, entity)
            repository.deleteDownload(entity.id)
            refreshNotificationState()
        }
    }

    fun clearHistory() {
        scope.launch {
            repository.clearDownloadHistory()
        }
    }

    fun triggerQueueProcessing() {
        scope.launch {
            queueMutex.withLock {
                val settings = repository.getSettings()
                val maxConcurrent = settings.maxConcurrentDownloads.coerceIn(1, 3)
                val currentlyRunning = activeJobs.size
                val slots = maxConcurrent - currentlyRunning
                if (slots <= 0) return@withLock

                val queued = repository.getQueuedDownloads().take(slots)
                for (item in queued) {
                    if (activeJobs.containsKey(item.id)) continue
                    pauseFlags.remove(item.id)
                    cancelFlags.remove(item.id)
                    val job = scope.launch {
                        try {
                            runDownloadTask(item)
                        } finally {
                            activeJobs.remove(item.id)
                            refreshNotificationState()
                            triggerQueueProcessing()
                        }
                    }
                    activeJobs[item.id] = job
                }
            }
        }
    }

    private suspend fun runDownloadTask(entity: DownloadEntity) {
        if (!isNetworkAvailable()) {
            repository.updateDownloadStatus(
                entity.id,
                DownloadStatus.FAILED,
                "Network unavailable. Check your connection and retry.",
            )
            emitFailure("Network unavailable")
            return
        }

        if (entity.isHls) {
            downloadHlsStream(entity)
        } else {
            downloadDirectFile(entity)
        }
    }

    private suspend fun downloadDirectFile(entity: DownloadEntity) {
        val tempFile = DownloadStorageHelper.getTempFile(context, entity.id, entity.fileName)
        var existingBytes = if (entity.supportsResume && tempFile.exists()) tempFile.length() else 0L

        val reqBuilder = Request.Builder()
            .url(entity.mediaUrl)
            .get()
            .header("User-Agent", MediaExtractorEngine.USER_AGENT)
        if (UrlAndFormatUtils.isSafeWebUrl(entity.sourcePageUrl)) {
            reqBuilder.header("Referer", entity.sourcePageUrl)
        }
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        try {
            repository.updateDownloadProgress(
                id = entity.id,
                status = DownloadStatus.DOWNLOADING,
                downloaded = existingBytes,
                total = entity.totalBytes,
                speed = 0L,
                eta = -1L,
                supportsResume = entity.supportsResume,
            )
            refreshNotificationState()

            okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) {
                    val message = when (resp.code) {
                        403, 401 -> "Access denied (HTTP ${resp.code}). The media link may have expired or require login."
                        404, 410 -> "Media link expired or not found (HTTP ${resp.code})."
                        416 -> {
                            existingBytes = 0L
                            tempFile.delete()
                            "Server rejected resume offset (HTTP 416). Please retry."
                        }
                        else -> "Server returned HTTP ${resp.code}."
                    }
                    repository.updateDownloadStatus(entity.id, DownloadStatus.FAILED, message)
                    emitFailure(message)
                    return
                }

                val isResumed = resp.code == 206 && existingBytes > 0L
                if (!isResumed) {
                    existingBytes = 0L
                }
                val supportsResume = resp.code == 206 ||
                    resp.header("Accept-Ranges").equals("bytes", ignoreCase = true) ||
                    entity.supportsResume

                val contentLength = resp.body?.contentLength() ?: -1L
                val totalBytes = when {
                    isResumed -> resp.header("Content-Range")
                        ?.substringAfter('/', "")?.toLongOrNull()
                        ?: if (contentLength > 0) existingBytes + contentLength else entity.totalBytes
                    contentLength > 0 -> contentLength
                    else -> entity.totalBytes
                }

                val freeSpace = DownloadStorageHelper.getAvailableBytes(context)
                if (totalBytes > 0 && (totalBytes - existingBytes) + 10_000_000L > freeSpace) {
                    val msg = "Insufficient storage space to continue download."
                    repository.updateDownloadStatus(entity.id, DownloadStatus.FAILED, msg)
                    emitFailure(msg)
                    return
                }

                val body = resp.body ?: throw IOException("Empty response body.")
                val buffer = ByteArray(64 * 1024)
                var downloaded = existingBytes
                var lastTickMs = System.currentTimeMillis()
                var bytesSinceTick = 0L
                var smoothedSpeed = 0L

                val input = body.byteStream()
                val raf = if (isResumed) RandomAccessFile(tempFile, "rw").apply { seek(existingBytes) } else null
                val fos = if (!isResumed) FileOutputStream(tempFile, false) else null

                try {
                    while (true) {
                        if (cancelFlags[entity.id] == true) throw CancellationException("Cancelled")
                        if (pauseFlags[entity.id] == true) throw CancellationException("Paused")

                        val read = input.read(buffer)
                        if (read == -1) break
                        if (raf != null) raf.write(buffer, 0, read) else fos?.write(buffer, 0, read)

                        downloaded += read
                        bytesSinceTick += read

                        val now = System.currentTimeMillis()
                        val elapsedMs = now - lastTickMs
                        if (elapsedMs >= 450L) {
                            val instantSpeed = (bytesSinceTick * 1000L) / elapsedMs.coerceAtLeast(1L)
                            smoothedSpeed = if (smoothedSpeed == 0L) instantSpeed else (smoothedSpeed * 3 + instantSpeed) / 4
                            val eta = if (totalBytes > 0 && smoothedSpeed > 0) {
                                (totalBytes - downloaded).coerceAtLeast(0L) / smoothedSpeed
                            } else -1L

                            repository.updateDownloadProgress(
                                id = entity.id,
                                status = DownloadStatus.DOWNLOADING,
                                downloaded = downloaded,
                                total = totalBytes,
                                speed = smoothedSpeed,
                                eta = eta,
                                supportsResume = supportsResume,
                            )
                            refreshNotificationState(entity.title, downloaded, totalBytes, smoothedSpeed)
                            lastTickMs = now
                            bytesSinceTick = 0L
                        }
                    }
                } finally {
                    runCatching { raf?.close() }
                    runCatching { fos?.flush(); fos?.close() }
                    runCatching { input.close() }
                }

                val saved = DownloadStorageHelper.finalizeCompletedFile(
                    context = context,
                    tempFile = tempFile,
                    fileName = entity.fileName,
                    mimeType = entity.mimeType,
                    location = entity.locationEnum,
                )
                repository.markDownloadCompleted(entity.id, saved.filePath, saved.contentUri, saved.finalSize)
                _notificationSnapshot.value = _notificationSnapshot.value.copy(
                    lastCompletedTitle = entity.title,
                    lastFailedMessage = null,
                )
            }
        } catch (_: CancellationException) {
            when {
                cancelFlags[entity.id] == true -> {
                    tempFile.delete()
                    repository.updateDownloadStatus(entity.id, DownloadStatus.CANCELLED, null)
                }
                pauseFlags[entity.id] == true -> {
                    repository.updateDownloadStatus(entity.id, DownloadStatus.PAUSED, null)
                }
                else -> repository.updateDownloadStatus(entity.id, DownloadStatus.PAUSED, null)
            }
        } catch (e: Exception) {
            val msg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Download interrupted."
            repository.updateDownloadStatus(entity.id, DownloadStatus.FAILED, msg)
            emitFailure(msg)
        } finally {
            pauseFlags.remove(entity.id)
            cancelFlags.remove(entity.id)
        }
    }

    private suspend fun downloadHlsStream(entity: DownloadEntity) {
        val tempFile = DownloadStorageHelper.getTempFile(context, entity.id, entity.fileName)
        try {
            repository.updateDownloadProgress(
                id = entity.id,
                status = DownloadStatus.DOWNLOADING,
                downloaded = 0L,
                total = -1L,
                speed = 0L,
                eta = -1L,
                supportsResume = false,
            )

            val manifestText = extractorEngine.fetchText(entity.mediaUrl, entity.sourcePageUrl, maxBytes = 1_000_000)
                ?: throw IOException("Could not fetch HLS playlist.")

            // If a master playlist URL was supplied directly, resolve the first valid variant
            val targetMediaPlaylistUrl: String
            val mediaManifestText: String
            if (manifestText.contains("#EXT-X-STREAM-INF:")) {
                val master = ManifestParsers.parseHlsPlaylist(manifestText, entity.mediaUrl)
                if (master.isEncrypted) throw IOException("Encrypted HLS stream — cannot download.")
                val chosen = master.formats.firstOrNull { !it.isDrmProtected }
                    ?: throw IOException("No downloadable variants found in HLS playlist.")
                targetMediaPlaylistUrl = chosen.url
                mediaManifestText = extractorEngine.fetchText(targetMediaPlaylistUrl, entity.sourcePageUrl, maxBytes = 1_000_000)
                    ?: throw IOException("Could not load selected HLS variant playlist.")
            } else {
                targetMediaPlaylistUrl = entity.mediaUrl
                mediaManifestText = manifestText
            }

            val parsed = ManifestParsers.parseHlsMediaPlaylist(mediaManifestText, targetMediaPlaylistUrl)
            if (parsed.isEncrypted) {
                throw IOException("This HLS stream is encrypted (EXT-X-KEY). KazisTube does not bypass DRM.")
            }
            if (parsed.isLive) {
                throw IOException("Live HLS streams cannot be downloaded as finite files.")
            }
            if (parsed.segmentUrls.isEmpty()) {
                throw IOException("No video segments found in HLS playlist.")
            }

            val totalSegments = parsed.segmentUrls.size
            var downloadedBytes = 0L
            val startTime = System.currentTimeMillis()
            val buffer = ByteArray(32 * 1024)

            FileOutputStream(tempFile, false).use { out ->
                for ((index, segmentUrl) in parsed.segmentUrls.withIndex()) {
                    if (cancelFlags[entity.id] == true) throw CancellationException("Cancelled")
                    if (pauseFlags[entity.id] == true) throw CancellationException("Paused")

                    val req = Request.Builder()
                        .url(segmentUrl)
                        .get()
                        .header("User-Agent", MediaExtractorEngine.USER_AGENT)
                        .apply {
                            if (UrlAndFormatUtils.isSafeWebUrl(entity.sourcePageUrl)) {
                                header("Referer", entity.sourcePageUrl)
                            }
                        }
                        .build()

                    okHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IOException("HLS segment ${index + 1}/$totalSegments failed (HTTP ${resp.code})")
                        }
                        val input = resp.body?.byteStream() ?: throw IOException("Empty HLS segment")
                        input.use { stream ->
                            while (true) {
                                if (cancelFlags[entity.id] == true) throw CancellationException("Cancelled")
                                val read = stream.read(buffer)
                                if (read == -1) break
                                out.write(buffer, 0, read)
                                downloadedBytes += read
                            }
                        }
                    }

                    val done = index + 1
                    val elapsedSec = ((System.currentTimeMillis() - startTime) / 1000.0).coerceAtLeast(0.5)
                    val speed = (downloadedBytes / elapsedSec).toLong()
                    val eta = if (done > 0) {
                        ((totalSegments - done) * (elapsedSec / done)).toLong()
                    } else -1L

                    repository.updateDownloadProgress(
                        id = entity.id,
                        status = DownloadStatus.DOWNLOADING,
                        downloaded = downloadedBytes,
                        total = -1L,
                        speed = speed,
                        eta = eta,
                        segTotal = totalSegments,
                        segDone = done,
                        supportsResume = false,
                    )
                    val percent = (done * 100) / totalSegments
                    _notificationSnapshot.value = DownloadNotificationSnapshot(
                        activeCount = activeJobs.size.coerceAtLeast(1),
                        primaryTitle = entity.title,
                        progressPercent = percent,
                        speedBytesPerSec = speed,
                    )
                }
            }

            val saved = DownloadStorageHelper.finalizeCompletedFile(
                context = context,
                tempFile = tempFile,
                fileName = entity.fileName,
                mimeType = entity.mimeType,
                location = entity.locationEnum,
            )
            repository.markDownloadCompleted(entity.id, saved.filePath, saved.contentUri, saved.finalSize)
            _notificationSnapshot.value = _notificationSnapshot.value.copy(
                lastCompletedTitle = entity.title,
                lastFailedMessage = null,
            )
        } catch (_: CancellationException) {
            tempFile.delete()
            val status = if (cancelFlags[entity.id] == true) DownloadStatus.CANCELLED else DownloadStatus.PAUSED
            repository.updateDownloadStatus(entity.id, status, null)
        } catch (e: Exception) {
            tempFile.delete()
            val msg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "HLS download failed."
            repository.updateDownloadStatus(entity.id, DownloadStatus.FAILED, msg)
            emitFailure(msg)
        } finally {
            pauseFlags.remove(entity.id)
            cancelFlags.remove(entity.id)
        }
    }

    private fun refreshNotificationState(
        title: String = "",
        downloaded: Long = 0L,
        total: Long = -1L,
        speed: Long = 0L,
    ) {
        val percent = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
        _notificationSnapshot.value = _notificationSnapshot.value.copy(
            activeCount = activeJobs.size,
            primaryTitle = title.ifBlank { _notificationSnapshot.value.primaryTitle },
            progressPercent = percent,
            speedBytesPerSec = speed,
        )
    }

    private fun emitFailure(message: String) {
        _notificationSnapshot.value = _notificationSnapshot.value.copy(lastFailedMessage = message)
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isOnWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
}
