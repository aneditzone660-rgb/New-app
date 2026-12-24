package com.example.download

import android.content.Context
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadLocation
import com.example.data.db.DownloadStatus
import com.example.data.repository.KazisRepository
import com.example.media.ManifestParsers
import com.example.media.MediaExtractorEngine
import com.example.media.MediaIntegrityValidator
import com.example.media.MediaStreamMerger
import com.example.model.DetectedMedia
import com.example.model.MediaFormatOption
import com.example.util.NetworkConnectivityHelper
import com.example.util.UrlAndFormatUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
    val lastCompletedId: Long = 0L,
    val lastCompletedTitle: String? = null,
    val lastFailedId: Long = 0L,
    val lastFailedTitle: String? = null,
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
        if (format.requiresMuxing && format.audioStreamUrl.isBlank()) {
            return Result.failure(
                IllegalStateException(
                    "DASH/video-only adaptive tracks require audio/video muxing. Configure an optional self-hosted backend or pick a direct MP4/HLS stream."
                )
            )
        }
        if (format.isHls && format.audioStreamUrl.isNotBlank()) {
            return Result.failure(
                IllegalStateException(
                    "This HLS stream stores audio in a separate playlist that requires an external muxer. Pick a combined stream or configure the optional self-hosted backend."
                )
            )
        }
        if (!UrlAndFormatUtils.isSafeWebUrl(format.url)) {
            return Result.failure(IllegalArgumentException("Invalid media URL."))
        }

        // Prevent duplicate downloads
        val duplicate = repository.findDuplicateDownload(
            url = format.url,
            pageUrl = media.sourcePageUrl,
            resolution = format.resolutionLabel,
            format = format.container.uppercase(),
        )
        if (duplicate != null) {
            return Result.failure(
                IllegalStateException("Already in Downloads (${duplicate.statusEnum.name.lowercase()}): ${duplicate.title}")
            )
        }

        val settings = repository.getSettings()
        if (settings.wifiOnly && !NetworkConnectivityHelper.isOnWifiOrEthernet(context)) {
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
                extractionMeta = if (format.audioStreamUrl.isNotBlank() && !format.isHls) {
                    "MUX|${format.audioStreamUrl}"
                } else {
                    media.source.name
                },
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
        scope.launch {
            val entity = repository.getDownload(id) ?: return@launch
            // If last failure was an expired/blocked link, attempt one fresh re-extraction from sourcePageUrl
            if (entity.lastHttpCode in listOf(401, 403, 404, 410) &&
                entity.sourcePageUrl != entity.mediaUrl &&
                UrlAndFormatUtils.isSafeWebUrl(entity.sourcePageUrl)
            ) {
                val settings = repository.getSettings()
                val refreshed = extractorEngine.refreshExpiredUrl(
                    sourcePageUrl = entity.sourcePageUrl,
                    preferredResolution = entity.resolutionLabel,
                    backendUrl = settings.extractorBackendUrl,
                )
                if (!refreshed.isNullOrBlank()) {
                    repository.refreshDownloadMediaUrl(id, refreshed)
                }
            }
            resumeDownload(id)
        }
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
        scope.launch { repository.clearDownloadHistory() }
    }

    fun triggerQueueProcessing() {
        scope.launch {
            queueMutex.withLock {
                val settings = repository.getSettings()
                val maxConcurrent = settings.maxConcurrentDownloads.coerceIn(1, 3)
                val slots = maxConcurrent - activeJobs.size
                if (slots <= 0) return@withLock

                val queued = repository.getQueuedDownloads().take(slots)
                for (item in queued) {
                    if (activeJobs.containsKey(item.id)) continue
                    pauseFlags.remove(item.id)
                    cancelFlags.remove(item.id)
                    val job = scope.launch {
                        try {
                            runDownloadTask(item, allowReextract = true)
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

    private suspend fun runDownloadTask(entity: DownloadEntity, allowReextract: Boolean) {
        if (!NetworkConnectivityHelper.isInternetAvailable(context)) {
            repository.updateDownloadStatus(
                entity.id,
                DownloadStatus.FAILED,
                "Network unavailable. Check your connection and tap Retry.",
                httpCode = 0,
            )
            emitFailure(entity.id, entity.title, "Network unavailable")
            return
        }

        if (entity.isHls) {
            downloadHlsStream(entity)
        } else if (entity.extractionMeta.startsWith("MUX|")) {
            val audioUrl = entity.extractionMeta.removePrefix("MUX|").trim()
            downloadAndMuxMp4Pair(entity, audioUrl)
        } else {
            downloadDirectFile(entity, allowReextract)
        }
    }

    private suspend fun downloadAndMuxMp4Pair(entity: DownloadEntity, audioUrl: String) {
        val tempVideo = DownloadStorageHelper.getTempFile(context, entity.id, "v_${entity.fileName}")
        val tempAudio = DownloadStorageHelper.getTempFile(context, entity.id, "a_${entity.fileName}.m4a")
        val tempMerged = DownloadStorageHelper.getTempFile(context, entity.id, entity.fileName)
        try {
            if (!UrlAndFormatUtils.isSafeWebUrl(audioUrl)) {
                throw IOException("Invalid companion audio stream URL.")
            }
            repository.updateDownloadProgress(
                id = entity.id,
                status = DownloadStatus.DOWNLOADING,
                downloaded = 0L,
                total = -1L,
                speed = 0L,
                eta = -1L,
                supportsResume = false,
            )
            refreshNotificationState(entity.title)

            var downloadedBytes = 0L
            val startedMs = System.currentTimeMillis()
            val buffer = ByteArray(64 * 1024)

            suspend fun fetchTrack(url: String, dest: java.io.File) {
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .apply { extractorEngine.applyPermittedHeaders(this, url, entity.sourcePageUrl) }
                    .build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) {
                        throw IOException(NetworkConnectivityHelper.describeHttpDownloadError(resp.code))
                    }
                    val input = resp.body?.byteStream() ?: throw IOException("Empty media track response.")
                    input.use { stream ->
                        FileOutputStream(dest, false).use { fos ->
                            while (true) {
                                if (cancelFlags[entity.id] == true) throw CancellationException("Cancelled")
                                if (pauseFlags[entity.id] == true) throw CancellationException("Paused")
                                val read = stream.read(buffer)
                                if (read == -1) break
                                fos.write(buffer, 0, read)
                                downloadedBytes += read
                            }
                            fos.flush()
                        }
                    }
                }
            }

            fetchTrack(entity.mediaUrl, tempVideo)
            fetchTrack(audioUrl, tempAudio)

            val mergeRes = MediaStreamMerger.muxVideoAndAudio(
                videoFile = tempVideo,
                audioFile = tempAudio,
                outputFile = tempMerged,
                onCancelled = { cancelFlags[entity.id] == true || pauseFlags[entity.id] == true },
            )
            mergeRes.getOrThrow()

            val validation = MediaIntegrityValidator.validateDownloadedFile(tempMerged, expectedAudioOnly = false)
            if (!validation.isValid) {
                throw IOException(validation.errorReason ?: "Merged MP4 failed integrity verification.")
            }

            val base = entity.fileName.substringBeforeLast('.', entity.fileName)
            val outName = "$base.mp4"
            val settings = repository.getSettings()
            val saved = DownloadStorageHelper.finalizeCompletedFile(
                context = context,
                tempFile = tempMerged,
                fileName = outName,
                mimeType = "video/mp4",
                location = entity.locationEnum,
                safTreeUri = settings.defaultTreeUri,
            )
            repository.markDownloadCompleted(
                id = entity.id,
                filePath = saved.filePath,
                contentUri = saved.contentUri,
                finalBytes = saved.finalSize,
                fileName = outName,
                mimeType = "video/mp4",
                formatLabel = "MP4",
            )
            val elapsed = ((System.currentTimeMillis() - startedMs) / 1000L).coerceAtLeast(1L)
            refreshNotificationState(entity.title, saved.finalSize, saved.finalSize, saved.finalSize / elapsed)
            _notificationSnapshot.value = _notificationSnapshot.value.copy(
                lastCompletedId = entity.id,
                lastCompletedTitle = entity.title,
                lastFailedMessage = null,
            )
        } catch (_: CancellationException) {
            val status = if (cancelFlags[entity.id] == true) DownloadStatus.CANCELLED else DownloadStatus.PAUSED
            repository.updateDownloadStatus(entity.id, status, null)
        } catch (e: Exception) {
            val msg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Audio/video merge failed."
            repository.updateDownloadStatus(entity.id, DownloadStatus.FAILED, msg)
            emitFailure(entity.id, entity.title, msg)
        } finally {
            tempVideo.delete()
            tempAudio.delete()
            tempMerged.delete()
            pauseFlags.remove(entity.id)
            cancelFlags.remove(entity.id)
        }
    }

    private suspend fun downloadDirectFile(entity: DownloadEntity, allowReextract: Boolean) {
        val tempFile = DownloadStorageHelper.getTempFile(context, entity.id, entity.fileName)
        var existingBytes = if (entity.supportsResume && tempFile.exists()) tempFile.length() else 0L

        val reqBuilder = Request.Builder()
            .url(entity.mediaUrl)
            .get()
            .apply { extractorEngine.applyPermittedHeaders(this, entity.mediaUrl, entity.sourcePageUrl) }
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
                    // Attempt legitimate one-shot URL refresh on expired/blocked links
                    if (allowReextract &&
                        resp.code in listOf(401, 403, 404, 410) &&
                        entity.sourcePageUrl != entity.mediaUrl &&
                        UrlAndFormatUtils.isSafeWebUrl(entity.sourcePageUrl)
                    ) {
                        val settings = repository.getSettings()
                        val freshUrl = extractorEngine.refreshExpiredUrl(
                            sourcePageUrl = entity.sourcePageUrl,
                            preferredResolution = entity.resolutionLabel,
                            backendUrl = settings.extractorBackendUrl,
                        )
                        if (!freshUrl.isNullOrBlank() && freshUrl != entity.mediaUrl) {
                            tempFile.delete()
                            repository.refreshDownloadMediaUrl(entity.id, freshUrl)
                            val refreshed = repository.getDownload(entity.id) ?: return
                            downloadDirectFile(refreshed, allowReextract = false)
                            return
                        }
                    }

                    if (resp.code == 416) {
                        tempFile.delete()
                    }
                    val retryAfter = resp.header("Retry-After")?.toLongOrNull()
                    val message = NetworkConnectivityHelper.describeHttpDownloadError(resp.code, retryAfter)
                    repository.updateDownloadStatus(entity.id, DownloadStatus.FAILED, message, httpCode = resp.code)
                    emitFailure(entity.id, entity.title, message)
                    return
                }

                // Pre-flight verification: never save an HTML error/login page as a video file
                val contentType = resp.header("Content-Type").orEmpty().substringBefore(';').trim()
                if (contentType.startsWith("text/html", ignoreCase = true) ||
                    contentType.startsWith("application/json", ignoreCase = true)
                ) {
                    tempFile.delete()
                    val message = "Server returned $contentType instead of media. The link may have expired or require login."
                    repository.updateDownloadStatus(entity.id, DownloadStatus.FAILED, message, httpCode = resp.code)
                    emitFailure(entity.id, entity.title, message)
                    return
                }

                val isResumed = resp.code == 206 && existingBytes > 0L
                if (!isResumed) existingBytes = 0L
                val supportsResume = resp.code == 206 ||
                    resp.header("Accept-Ranges").equals("bytes", ignoreCase = true)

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
                    emitFailure(entity.id, entity.title, msg)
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

                // Critical integrity & black-screen prevention gate BEFORE marking COMPLETED
                val isExpectedAudio = entity.mimeType.startsWith("audio/", ignoreCase = true)
                val validation = MediaIntegrityValidator.validateDownloadedFile(tempFile, isExpectedAudio)
                if (!validation.isValid) {
                    tempFile.delete()
                    val reason = validation.errorReason ?: "Downloaded file failed media integrity verification."
                    repository.updateDownloadStatus(entity.id, DownloadStatus.FAILED, reason)
                    emitFailure(entity.id, entity.title, reason)
                    return
                }

                // Use REAL detected container extension & MIME (never mislabel WebM/error as MP4!)
                val realContainer = validation.container
                val correctedMime = realContainer?.mimeType ?: entity.mimeType
                val correctedFileName = if (realContainer != null) {
                    val base = entity.fileName.substringBeforeLast('.', entity.fileName)
                    "$base.${realContainer.extension}"
                } else entity.fileName

                val settings = repository.getSettings()
                val saved = DownloadStorageHelper.finalizeCompletedFile(
                    context = context,
                    tempFile = tempFile,
                    fileName = correctedFileName,
                    mimeType = correctedMime,
                    location = entity.locationEnum,
                    safTreeUri = settings.defaultTreeUri,
                )
                repository.markDownloadCompleted(
                    id = entity.id,
                    filePath = saved.filePath,
                    contentUri = saved.contentUri,
                    finalBytes = saved.finalSize,
                    fileName = correctedFileName,
                    mimeType = correctedMime,
                    formatLabel = realContainer?.formatLabel ?: entity.formatLabel,
                )
                _notificationSnapshot.value = _notificationSnapshot.value.copy(
                    lastCompletedId = entity.id,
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
                else -> repository.updateDownloadStatus(entity.id, DownloadStatus.PAUSED, null)
            }
        } catch (e: Exception) {
            tempFile.delete()
            val msg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Download interrupted."
            repository.updateDownloadStatus(entity.id, DownloadStatus.FAILED, msg)
            emitFailure(entity.id, entity.title, msg)
        } finally {
            pauseFlags.remove(entity.id)
            cancelFlags.remove(entity.id)
        }
    }

    private suspend fun downloadHlsStream(entity: DownloadEntity, allowPlaylistRefresh: Boolean = true) {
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

            // Use fetchTextWithFinalUrl so relative segment URIs resolve against the ACTUAL
            // post-redirect CDN URL instead of a stale pre-redirect URL (prevents HTTP 404).
            val fetchedManifest = extractorEngine.fetchTextWithFinalUrl(
                entity.mediaUrl,
                entity.sourcePageUrl,
                maxBytes = 1_500_000,
            ) ?: throw IOException("Could not fetch HLS playlist (server may have blocked or expired the link).")

            val targetMediaPlaylistUrl: String
            val mediaManifestText: String
            if (fetchedManifest.body.contains("#EXT-X-STREAM-INF:")) {
                val master = ManifestParsers.parseHlsPlaylist(fetchedManifest.body, fetchedManifest.finalUrl)
                if (master.isEncrypted) throw IOException("Encrypted HLS stream — cannot download.")
                val downloadable = master.formats.filter { !it.isDrmProtected }
                val chosen = downloadable.firstOrNull {
                    it.resolutionLabel.equals(entity.resolutionLabel, ignoreCase = true)
                } ?: downloadable.firstOrNull()
                    ?: throw IOException("No downloadable variants found in HLS playlist.")

                val fetchedVariant = extractorEngine.fetchTextWithFinalUrl(
                    chosen.url,
                    entity.sourcePageUrl.ifBlank { fetchedManifest.finalUrl },
                    maxBytes = 1_500_000,
                ) ?: throw IOException("Could not load selected HLS variant playlist.")
                targetMediaPlaylistUrl = fetchedVariant.finalUrl
                mediaManifestText = fetchedVariant.body
            } else {
                targetMediaPlaylistUrl = fetchedManifest.finalUrl
                mediaManifestText = fetchedManifest.body
            }

            val parsed = ManifestParsers.parseHlsMediaPlaylist(mediaManifestText, targetMediaPlaylistUrl)
            if (parsed.isEncrypted) throw IOException("This HLS stream is encrypted (EXT-X-KEY). KazisTube does not bypass DRM.")
            if (parsed.isLive) throw IOException("Live HLS streams cannot be downloaded as finite files.")
            if (parsed.segments.isEmpty()) throw IOException("No video segments found in HLS playlist.")

            val totalSegments = parsed.segments.size
            var downloadedBytes = 0L
            val startTime = System.currentTimeMillis()
            val buffer = ByteArray(32 * 1024)

            FileOutputStream(tempFile, false).use { out ->
                // If playlist uses fragmented MP4 (#EXT-X-MAP), download & prepend init segment first
                // so the output file has valid track headers instead of playing as a black screen.
                if (!parsed.initSegmentUrl.isNullOrBlank()) {
                    val initReq = Request.Builder()
                        .url(parsed.initSegmentUrl)
                        .get()
                        .apply {
                            extractorEngine.applyPermittedHeaders(this, parsed.initSegmentUrl, targetMediaPlaylistUrl)
                            parsed.initSegmentRangeHeader?.let { header("Range", it) }
                        }
                        .build()
                    okHttpClient.newCall(initReq).execute().use { resp ->
                        if (!resp.isSuccessful && resp.code != 206) {
                            throw IOException("Failed to fetch HLS init segment (HTTP ${resp.code}).")
                        }
                        resp.body?.byteStream()?.use { stream ->
                            stream.copyTo(out, bufferSize = 32 * 1024)
                        }
                    }
                }

                for ((index, segment) in parsed.segments.withIndex()) {
                    if (cancelFlags[entity.id] == true) throw CancellationException("Cancelled")
                    if (pauseFlags[entity.id] == true) throw CancellationException("Paused")

                    var attempt = 0
                    var segmentSucceeded = false
                    var lastHttpStatus = 0
                    var lastError: IOException? = null

                    while (attempt < 3 && !segmentSucceeded) {
                        if (cancelFlags[entity.id] == true) throw CancellationException("Cancelled")
                        if (pauseFlags[entity.id] == true) throw CancellationException("Paused")
                        attempt++

                        val req = Request.Builder()
                            .url(segment.url)
                            .get()
                            .apply {
                                extractorEngine.applyPermittedHeaders(this, segment.url, targetMediaPlaylistUrl)
                                segment.httpRangeHeader?.let { header("Range", it) }
                            }
                            .build()

                        try {
                            okHttpClient.newCall(req).execute().use { resp ->
                                lastHttpStatus = resp.code
                                if (!resp.isSuccessful && resp.code != 206) {
                                    val isTransient = resp.code == 429 || resp.code in 500..599
                                    if (isTransient && attempt < 3) {
                                        delay(500L * attempt)
                                        return@use
                                    }
                                    // Permanent 404/401/403/410 on segment 1: try one fresh playlist re-extraction
                                    if (index == 0 && allowPlaylistRefresh &&
                                        resp.code in listOf(401, 403, 404, 410) &&
                                        entity.sourcePageUrl != entity.mediaUrl &&
                                        UrlAndFormatUtils.isSafeWebUrl(entity.sourcePageUrl)
                                    ) {
                                        val settings = repository.getSettings()
                                        val freshUrl = extractorEngine.refreshExpiredUrl(
                                            sourcePageUrl = entity.sourcePageUrl,
                                            preferredResolution = entity.resolutionLabel,
                                            backendUrl = settings.extractorBackendUrl,
                                        )
                                        if (!freshUrl.isNullOrBlank() && freshUrl != entity.mediaUrl) {
                                            tempFile.delete()
                                            repository.refreshDownloadMediaUrl(entity.id, freshUrl)
                                            val refreshed = repository.getDownload(entity.id) ?: return
                                            downloadHlsStream(refreshed, allowPlaylistRefresh = false)
                                            return
                                        }
                                    }
                                    throw IOException(
                                        "HLS segment ${index + 1}/$totalSegments failed: " +
                                            NetworkConnectivityHelper.describeHttpDownloadError(resp.code)
                                    )
                                }

                                val input = resp.body?.byteStream() ?: throw IOException("Empty HLS segment")
                                input.use { stream ->
                                    var checkedHeader = false
                                    while (true) {
                                        if (cancelFlags[entity.id] == true) throw CancellationException("Cancelled")
                                        val read = stream.read(buffer)
                                        if (read == -1) break
                                        if (!checkedHeader) {
                                            checkedHeader = true
                                            if (!MediaIntegrityValidator.isValidHlsSegmentHeader(buffer, read)) {
                                                throw IOException("HLS segment ${index + 1} returned invalid or HTML error data.")
                                            }
                                        }
                                        out.write(buffer, 0, read)
                                        downloadedBytes += read
                                    }
                                }
                                segmentSucceeded = true
                            }
                        } catch (ioe: IOException) {
                            lastError = ioe
                            val isPermanentHttp = lastHttpStatus in listOf(400, 401, 403, 404, 410)
                            if (isPermanentHttp || attempt >= 3) {
                                throw ioe
                            }
                            delay(500L * attempt)
                        }
                    }
                    if (!segmentSucceeded) {
                        throw lastError ?: IOException("HLS segment ${index + 1}/$totalSegments failed.")
                    }

                    val done = index + 1
                    val elapsedSec = ((System.currentTimeMillis() - startTime) / 1000.0).coerceAtLeast(0.5)
                    val speed = (downloadedBytes / elapsedSec).toLong()
                    val eta = if (done > 0) ((totalSegments - done) * (elapsedSec / done)).toLong() else -1L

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
                    _notificationSnapshot.value = DownloadNotificationSnapshot(
                        activeCount = activeJobs.size.coerceAtLeast(1),
                        primaryTitle = entity.title,
                        progressPercent = (done * 100) / totalSegments,
                        speedBytesPerSec = speed,
                    )
                }
                out.flush()
            }

            // Validate assembled HLS file before marking COMPLETED
            val isExpectedAudio = entity.mimeType.startsWith("audio/", ignoreCase = true)
            val validation = MediaIntegrityValidator.validateDownloadedFile(tempFile, isExpectedAudio)
            if (!validation.isValid) {
                tempFile.delete()
                val reason = validation.errorReason ?: "Assembled HLS video failed integrity check."
                repository.updateDownloadStatus(entity.id, DownloadStatus.FAILED, reason)
                emitFailure(entity.id, entity.title, reason)
                return
            }

            val realContainer = validation.container
            val outMime = realContainer?.mimeType ?: entity.mimeType
            val outName = if (realContainer != null) {
                val base = entity.fileName.substringBeforeLast('.', entity.fileName)
                "$base.${realContainer.extension}"
            } else entity.fileName

            val settings = repository.getSettings()
            val saved = DownloadStorageHelper.finalizeCompletedFile(
                context = context,
                tempFile = tempFile,
                fileName = outName,
                mimeType = outMime,
                location = entity.locationEnum,
                safTreeUri = settings.defaultTreeUri,
            )
            repository.markDownloadCompleted(
                id = entity.id,
                filePath = saved.filePath,
                contentUri = saved.contentUri,
                finalBytes = saved.finalSize,
                fileName = outName,
                mimeType = outMime,
                formatLabel = realContainer?.formatLabel ?: entity.formatLabel,
            )
            _notificationSnapshot.value = _notificationSnapshot.value.copy(
                lastCompletedId = entity.id,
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
            emitFailure(entity.id, entity.title, msg)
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

    private fun emitFailure(id: Long, title: String, message: String) {
        _notificationSnapshot.value = _notificationSnapshot.value.copy(
            lastFailedId = id,
            lastFailedTitle = title,
            lastFailedMessage = message,
        )
    }
}
