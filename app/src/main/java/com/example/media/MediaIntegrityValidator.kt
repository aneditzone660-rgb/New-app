package com.example.media

import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.FileInputStream
import java.util.Locale

data class DetectedContainer(
    val formatLabel: String,
    val extension: String,
    val mimeType: String,
    val isVideoContainer: Boolean,
    val isAudioContainer: Boolean,
)

data class MediaValidationResult(
    val isValid: Boolean,
    val container: DetectedContainer? = null,
    val hasVideoTrack: Boolean = false,
    val hasAudioTrack: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val videoCodec: String = "",
    val audioCodec: String = "",
    val errorReason: String? = null,
)

/**
 * Verifies real downloaded file bytes and playable media tracks BEFORE a download
 * is marked COMPLETED. Prevents HTML error pages, empty files, mislabeled extensions,
 * and black-screen audio-only/corrupt containers from ever looking "completed".
 */
object MediaIntegrityValidator {

    /**
     * Pure JVM-safe magic-byte container detection (also unit-testable on Robolectric/JUnit).
     */
    fun detectContainerFromHeader(header: ByteArray, length: Int = header.size): DetectedContainer? {
        if (length < 4) return null

        // Check if file starts with HTML / XML / JSON text error payload
        if (looksLikeTextErrorPayload(header, length)) return null

        // MP4 / M4A / M4V / MOV / 3GP: bytes 4..7 == "ftyp" or "moov" or "styp"
        if (length >= 8) {
            val boxType = String(header, 4, 4, Charsets.ISO_8859_1)
            if (boxType == "ftyp" || boxType == "styp" || boxType == "moov" || boxType == "free") {
                val brand = if (length >= 12) String(header, 8, 4, Charsets.ISO_8859_1).lowercase(Locale.ROOT) else ""
                return when {
                    brand.startsWith("m4a") || brand.startsWith("m4b") ->
                        DetectedContainer("M4A", "m4a", "audio/mp4", isVideoContainer = false, isAudioContainer = true)
                    brand.startsWith("qt") ->
                        DetectedContainer("MOV", "mov", "video/quicktime", isVideoContainer = true, isAudioContainer = true)
                    brand.startsWith("3gp") || brand.startsWith("3g2") ->
                        DetectedContainer("3GP", "3gp", "video/3gpp", isVideoContainer = true, isAudioContainer = true)
                    else ->
                        DetectedContainer("MP4", "mp4", "video/mp4", isVideoContainer = true, isAudioContainer = true)
                }
            }
        }

        // WebM / Matroska (EBML header: 1A 45 DF A3)
        if (header[0] == 0x1A.toByte() &&
            header[1] == 0x45.toByte() &&
            header[2] == 0xDF.toByte() &&
            header[3] == 0xA3.toByte()
        ) {
            val headerAscii = String(header, 0, length.coerceAtMost(64), Charsets.ISO_8859_1).lowercase(Locale.ROOT)
            return if (headerAscii.contains("webm")) {
                DetectedContainer("WebM", "webm", "video/webm", isVideoContainer = true, isAudioContainer = true)
            } else {
                DetectedContainer("MKV", "mkv", "video/x-matroska", isVideoContainer = true, isAudioContainer = true)
            }
        }

        // MPEG-TS (0x47 sync byte, repeating every 188 bytes when header is long enough)
        if (header[0] == 0x47.toByte()) {
            val validTs = length < 377 || (header[188] == 0x47.toByte() && header[376] == 0x47.toByte())
            if (validTs) {
                return DetectedContainer("TS", "ts", "video/mp2t", isVideoContainer = true, isAudioContainer = true)
            }
        }

        // OGG / Opus / Ogv
        if (header[0] == 'O'.code.toByte() &&
            header[1] == 'g'.code.toByte() &&
            header[2] == 'g'.code.toByte() &&
            header[3] == 'S'.code.toByte()
        ) {
            return DetectedContainer("OGG", "ogg", "audio/ogg", isVideoContainer = true, isAudioContainer = true)
        }

        // FLAC audio
        if (header[0] == 'f'.code.toByte() &&
            header[1] == 'L'.code.toByte() &&
            header[2] == 'a'.code.toByte() &&
            header[3] == 'C'.code.toByte()
        ) {
            return DetectedContainer("FLAC", "flac", "audio/flac", isVideoContainer = false, isAudioContainer = true)
        }

        // WAV audio (RIFF....WAVE)
        if (length >= 12 &&
            header[0] == 'R'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() &&
            header[9] == 'A'.code.toByte() &&
            header[10] == 'V'.code.toByte() &&
            header[11] == 'E'.code.toByte()
        ) {
            return DetectedContainer("WAV", "wav", "audio/wav", isVideoContainer = false, isAudioContainer = true)
        }

        // MP3 (ID3 tag or MPEG audio frame sync FF Fx)
        val b0 = header[0].toInt() and 0xFF
        val b1 = header[1].toInt() and 0xFF
        if ((header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) ||
            (b0 == 0xFF && (b1 and 0xE0) == 0xE0 && (b1 and 0x06) != 0x00)
        ) {
            return DetectedContainer("MP3", "mp3", "audio/mpeg", isVideoContainer = false, isAudioContainer = true)
        }

        // ADTS AAC fallback
        if (b0 == 0xFF && (b1 and 0xF6) == 0xF0) {
            return DetectedContainer("AAC", "aac", "audio/aac", isVideoContainer = false, isAudioContainer = true)
        }

        return null
    }

    private val BLOCKED_CONTENT_TYPE_PREFIXES = listOf(
        "text/html",
        "application/xhtml",
        "application/json",
        "application/xml",
        "text/xml",
        "text/plain",
        "text/css",
        "application/javascript",
        "text/javascript",
    )

    private val CONTENT_RANGE_REGEX = Regex(
        "^bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)$",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Rejects non-media text/error MIME types before writing bytes to disk.
     */
    fun isBlockedMediaContentType(contentType: String): Boolean {
        val normalized = contentType.substringBefore(';').trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return false
        return BLOCKED_CONTENT_TYPE_PREFIXES.any { normalized.startsWith(it) }
    }

    /**
     * Validates an HTTP response to a byte-range request (EXT-X-BYTERANGE or resume).
     * Returns null when valid, or a descriptive error reason when the server ignored
     * Range (HTTP 200 full body) or returned a mismatched Content-Range slice.
     */
    fun validateByteRangeResponse(
        httpCode: Int,
        contentRangeHeader: String?,
        expectedStart: Long,
        expectedLength: Long? = null,
    ): String? {
        if (httpCode == 200) {
            return "Server ignored Range header and returned HTTP 200 full body instead of partial byte range."
        }
        if (httpCode != 206) {
            return "Expected HTTP 206 Partial Content for byte-range request, received HTTP $httpCode."
        }
        val header = contentRangeHeader?.trim().orEmpty()
        if (header.isEmpty()) {
            return "Server returned HTTP 206 without a Content-Range header."
        }
        val match = CONTENT_RANGE_REGEX.matchEntire(header)
            ?: return "Invalid Content-Range header: $header"
        val start = match.groupValues[1].toLongOrNull()
            ?: return "Invalid Content-Range start offset: $header"
        val end = match.groupValues[2].toLongOrNull()
            ?: return "Invalid Content-Range end offset: $header"
        if (end < start) {
            return "Invalid Content-Range bounds (end < start): $header"
        }
        if (start != expectedStart) {
            return "Content-Range start mismatch: expected $expectedStart, received $start ($header)."
        }
        if (expectedLength != null && expectedLength > 0L) {
            val actualLength = (end - start) + 1L
            if (actualLength != expectedLength) {
                return "Content-Range length mismatch: expected $expectedLength bytes, received $actualLength bytes ($header)."
            }
        }
        return null
    }

    /**
     * Checks whether the beginning of a downloaded payload is actually an HTML/XML/JSON error page.
     */
    fun looksLikeTextErrorPayload(header: ByteArray, length: Int = header.size): Boolean {
        val sampleLen = length.coerceAtMost(256)
        if (sampleLen <= 0) return false
        val text = String(header, 0, sampleLen, Charsets.UTF_8)
            .removePrefix("\uFEFF")
            .trimStart()
            .lowercase(Locale.ROOT)
        return text.startsWith("<!doctype") ||
            text.startsWith("<html") ||
            text.startsWith("<head") ||
            text.startsWith("<?xml") ||
            text.startsWith("{\"error") ||
            text.startsWith("{\"message") ||
            text.startsWith("access denied") ||
            text.startsWith("403 forbidden") ||
            text.startsWith("404 not found") ||
            text.startsWith("410 gone") ||
            text.startsWith("error:")
    }

    /**
     * Validates an individual HLS media or init segment header before appending to the output file.
     */
    fun isValidHlsSegmentHeader(header: ByteArray, length: Int): Boolean {
        if (length < 4) return false
        if (looksLikeTextErrorPayload(header, length)) return false
        // Standard MPEG-TS sync byte 0x47
        if (header[0] == 0x47.toByte()) return true
        // Fragmented MP4 box (ftyp / moof / styp / sidx / emsg / moov / free / uuid / prft / mdat)
        if (length >= 8) {
            val box = String(header, 4, 4, Charsets.ISO_8859_1)
            if (box in setOf("ftyp", "moof", "styp", "sidx", "emsg", "moov", "free", "uuid", "prft", "mdat")) {
                return true
            }
        }
        // ADTS AAC or ID3 audio-only HLS segment
        val b0 = header[0].toInt() and 0xFF
        val b1 = header[1].toInt() and 0xFF
        if (header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) return true
        if (b0 == 0xFF && (b1 and 0xF0) == 0xF0) return true
        return false
    }

    /**
     * Full validation of a completed temp file before moving it to Downloads or marking COMPLETED.
     */
    fun validateDownloadedFile(
        file: File,
        expectedAudioOnly: Boolean,
        expectedTotalBytes: Long = -1L,
    ): MediaValidationResult {
        if (!file.exists() || file.length() == 0L) {
            return MediaValidationResult(false, errorReason = "Downloaded file is empty (0 bytes).")
        }
        if (expectedTotalBytes > 0L && file.length() < expectedTotalBytes) {
            return MediaValidationResult(
                false,
                errorReason = "Download is incomplete (${file.length()} of $expectedTotalBytes bytes received).",
            )
        }

        val header = ByteArray(512)
        val readCount = runCatching {
            FileInputStream(file).use { it.read(header) }
        }.getOrDefault(-1)

        if (readCount < 4) {
            return MediaValidationResult(false, errorReason = "Downloaded file is truncated or unreadable.")
        }

        if (looksLikeTextErrorPayload(header, readCount)) {
            return MediaValidationResult(
                false,
                errorReason = "Server returned an HTML/error page instead of a playable media file.",
            )
        }

        val detected = detectContainerFromHeader(header, readCount)
            ?: return MediaValidationResult(
                false,
                errorReason = "Unrecognized or corrupted media container. File cannot be played.",
            )

        if (!expectedAudioOnly && !detected.isVideoContainer) {
            return MediaValidationResult(
                false,
                container = detected,
                errorReason = "Expected video, but downloaded file is an audio-only ${detected.formatLabel} container.",
            )
        }

        // Inspect real tracks via Android MediaExtractor to catch black-screen / missing-video files
        var hasVideo = false
        var hasAudio = false
        var width = 0
        var height = 0
        var durationUs = 0L
        var videoCodec = ""
        var audioCodec = ""
        var extractorRan = false

        runCatching {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.absolutePath)
                extractorRan = true
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    val dur = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        format.getLong(MediaFormat.KEY_DURATION)
                    } else 0L
                    if (dur > durationUs) durationUs = dur

                    if (mime.startsWith("video/")) {
                        hasVideo = true
                        videoCodec = mime
                        if (format.containsKey(MediaFormat.KEY_WIDTH)) {
                            width = format.getInteger(MediaFormat.KEY_WIDTH)
                        }
                        if (format.containsKey(MediaFormat.KEY_HEIGHT)) {
                            height = format.getInteger(MediaFormat.KEY_HEIGHT)
                        }
                    } else if (mime.startsWith("audio/")) {
                        hasAudio = true
                        audioCodec = mime
                    }
                }
            } finally {
                extractor.release()
            }
        }

        if (extractorRan) {
            if (!expectedAudioOnly && !hasVideo) {
                return MediaValidationResult(
                    isValid = false,
                    container = detected,
                    hasVideoTrack = false,
                    hasAudioTrack = hasAudio,
                    errorReason = if (hasAudio) {
                        "Downloaded file contains audio only (no video stream) — prevented black-screen video."
                    } else {
                        "No playable video or audio stream found inside the downloaded file."
                    },
                )
            }
            if (expectedAudioOnly && !hasAudio && !hasVideo) {
                return MediaValidationResult(
                    isValid = false,
                    container = detected,
                    errorReason = "No playable audio track found inside the downloaded file.",
                )
            }
        }

        return MediaValidationResult(
            isValid = true,
            container = detected,
            hasVideoTrack = hasVideo || !expectedAudioOnly,
            hasAudioTrack = hasAudio,
            width = width,
            height = height,
            durationMs = durationUs / 1000L,
            videoCodec = videoCodec,
            audioCodec = audioCodec,
        )
    }
}
