package com.example.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Zero-dependency native Android audio+video stream merger powered by
 * android.media.MediaExtractor + android.media.MediaMuxer (API 18+).
 *
 * Avoids bundling heavy FFmpeg native binaries (saves 40-80 MB APK size) while
 * cleanly muxing compatible non-DRM MP4/H.264/HEVC video and M4A/AAC audio tracks.
 */
object MediaStreamMerger {

    private const val SAMPLE_BUFFER_BYTES = 1024 * 1024 // 1 MB max sample buffer

    fun muxVideoAndAudio(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        onCancelled: () -> Boolean = { false },
    ): Result<File> = runCatching {
        if (!videoFile.exists() || videoFile.length() == 0L) {
            throw IOException("Video track file is missing or empty.")
        }
        if (!audioFile.exists() || audioFile.length() == 0L) {
            throw IOException("Audio track file is missing or empty.")
        }

        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val videoTrackIdx = findTrackIndex(videoExtractor, "video/")
            if (videoTrackIdx < 0) {
                throw IOException("No compatible video track found to merge.")
            }
            val audioTrackIdx = findTrackIndex(audioExtractor, "audio/")
            if (audioTrackIdx < 0) {
                throw IOException("No compatible audio track found to merge.")
            }

            videoExtractor.selectTrack(videoTrackIdx)
            audioExtractor.selectTrack(audioTrackIdx)

            val videoFormat = videoExtractor.getTrackFormat(videoTrackIdx)
            val audioFormat = audioExtractor.getTrackFormat(audioTrackIdx)

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outVideoTrack = muxer.addTrack(videoFormat)
            val outAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val bufferSize = maxOf(
                SAMPLE_BUFFER_BYTES,
                videoFormat.getIntegerOrDefault(MediaFormat.KEY_MAX_INPUT_SIZE, 0),
                audioFormat.getIntegerOrDefault(MediaFormat.KEY_MAX_INPUT_SIZE, 0),
            )
            val buffer = ByteBuffer.allocate(bufferSize)
            val info = MediaCodec.BufferInfo()

            val firstVideoPts = videoExtractor.sampleTime.coerceAtLeast(0L)
            val firstAudioPts = audioExtractor.sampleTime.coerceAtLeast(0L)
            val basePtsUs = minOf(firstVideoPts, firstAudioPts)

            copySamples(videoExtractor, muxer, outVideoTrack, buffer, info, basePtsUs, onCancelled)
            copySamples(audioExtractor, muxer, outAudioTrack, buffer, info, basePtsUs, onCancelled)

            muxer.stop()
            muxer.release()
            muxer = null

            if (!outputFile.exists() || outputFile.length() == 0L) {
                throw IOException("Merged MP4 output is empty.")
            }
            outputFile
        } catch (e: Exception) {
            runCatching { outputFile.delete() }
            throw e
        } finally {
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun copySamples(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        outputTrackIndex: Int,
        buffer: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo,
        basePtsUs: Long,
        onCancelled: () -> Boolean,
    ) {
        while (true) {
            if (onCancelled()) {
                throw IOException("Merge cancelled.")
            }
            bufferInfo.offset = 0
            bufferInfo.size = extractor.readSampleData(buffer, 0)
            if (bufferInfo.size < 0) {
                bufferInfo.size = 0
                break
            }
            bufferInfo.presentationTimeUs = (extractor.sampleTime - basePtsUs).coerceAtLeast(0L)
            bufferInfo.flags = extractor.sampleFlags
            muxer.writeSampleData(outputTrackIndex, buffer, bufferInfo)
            extractor.advance()
        }
    }

    private fun findTrackIndex(extractor: MediaExtractor, mimePrefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix, ignoreCase = true)) {
                return i
            }
        }
        return -1
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, default: Int): Int =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(default) else default
}
