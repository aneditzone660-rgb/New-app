package com.example.gallery

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class GallerySortMode(val label: String) {
    NEWEST("Newest"),
    OLDEST("Oldest"),
    NAME("Name"),
}

data class GalleryMediaItem(
    val uri: String,
    val displayName: String,
    val mimeType: String,
    val isVideo: Boolean,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val bucketName: String = "",
)

object MediaStoreGalleryLoader {

    fun requiredMediaPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun hasGalleryPermission(context: Context): Boolean {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                val img = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                val vid = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
                val partial = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
                img || vid || partial
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                val img = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                val vid = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
                img || vid
            }
            else -> ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    suspend fun loadSharedMedia(context: Context, sortMode: GallerySortMode): List<GalleryMediaItem> =
        withContext(Dispatchers.IO) {
            if (!hasGalleryPermission(context)) return@withContext emptyList()
            val items = mutableListOf<GalleryMediaItem>()
            items.addAll(queryImages(context))
            items.addAll(queryVideos(context))
            // Guarantee Private Store paths are never exposed even if anything strange occurs
            val filtered = items.filterNot {
                it.displayName.endsWith(".kvlt", ignoreCase = true) ||
                    it.bucketName.contains("private_vault", ignoreCase = true)
            }
            when (sortMode) {
                GallerySortMode.NEWEST -> filtered.sortedByDescending { it.dateAddedSec }
                GallerySortMode.OLDEST -> filtered.sortedBy { it.dateAddedSec }
                GallerySortMode.NAME -> filtered.sortedBy { it.displayName.lowercase() }
            }
        }

    private fun queryImages(context: Context): List<GalleryMediaItem> {
        val list = mutableListOf<GalleryMediaItem>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val mimeCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val sizeCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val dateCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val wCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val hCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                val bCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                while (c.moveToNext() && list.size < 400) {
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(idCol))
                    list.add(
                        GalleryMediaItem(
                            uri = uri.toString(),
                            displayName = c.getString(nameCol).orEmpty().ifBlank { "Image" },
                            mimeType = c.getString(mimeCol).orEmpty().ifBlank { "image/jpeg" },
                            isVideo = false,
                            sizeBytes = c.getLong(sizeCol),
                            dateAddedSec = c.getLong(dateCol),
                            width = c.getInt(wCol),
                            height = c.getInt(hCol),
                            bucketName = c.getString(bCol).orEmpty(),
                        )
                    )
                }
            }
        }
        return list
    }

    private fun queryVideos(context: Context): List<GalleryMediaItem> {
        val list = mutableListOf<GalleryMediaItem>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
        )
        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC",
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val mimeCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val sizeCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val dateCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val durCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val wCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val hCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val bCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                while (c.moveToNext() && list.size < 400) {
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, c.getLong(idCol))
                    list.add(
                        GalleryMediaItem(
                            uri = uri.toString(),
                            displayName = c.getString(nameCol).orEmpty().ifBlank { "Video" },
                            mimeType = c.getString(mimeCol).orEmpty().ifBlank { "video/mp4" },
                            isVideo = true,
                            sizeBytes = c.getLong(sizeCol),
                            dateAddedSec = c.getLong(dateCol),
                            durationMs = c.getLong(durCol),
                            width = c.getInt(wCol),
                            height = c.getInt(hCol),
                            bucketName = c.getString(bCol).orEmpty(),
                        )
                    )
                }
            }
        }
        return list
    }

    suspend fun loadThumbnailBitmap(
        context: Context,
        uriString: String,
        isVideo: Boolean,
        durationMs: Long = 0L,
        sizePx: Int = 360,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext null

        // 1. Android 10+ native MediaStore thumbnail loader (fastest & respects EXIF/rotation)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val nativeThumb = runCatching {
                context.contentResolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
            }.getOrNull()
            if (nativeThumb != null) return@withContext nativeThumb
        }

        // 2. Fallback: MediaMetadataRetriever for videos (tries 10% mark, then 1s, then sync frame)
        if (isVideo) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val targetUs = when {
                    durationMs > 2_000L -> (durationMs * 100L).coerceAtLeast(1_000_000L) // 10% in microseconds
                    durationMs > 0L -> (durationMs * 500L)
                    else -> 1_000_000L
                }
                val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        targetUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        sizePx,
                        sizePx,
                    ) ?: retriever.getScaledFrameAtTime(
                        0L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        sizePx,
                        sizePx,
                    )
                } else {
                    retriever.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
                if (frame != null) return@withContext frame
            } catch (_: Exception) {
                // Handled by graceful UI fallback
            } finally {
                runCatching { retriever.release() }
            }
        }
        null
    }

    fun deleteMediaUri(context: Context, uriString: String): Boolean {
        return runCatching {
            val rows = context.contentResolver.delete(Uri.parse(uriString), null, null)
            rows > 0
        }.getOrDefault(false)
    }
}
