package com.example.download

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.db.DownloadEntity
import com.example.data.db.DownloadLocation
import java.io.File
import java.io.FileInputStream
import java.io.IOException

data class SavedFileResult(
    val filePath: String,
    val contentUri: String,
    val finalSize: Long,
)

object DownloadStorageHelper {

    private const val PUBLIC_SUBFOLDER = "KazisTube"

    fun getTempFile(context: Context, downloadId: Long, fileName: String): File {
        val dir = File(context.filesDir, "downloads_tmp").apply { mkdirs() }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(40)
        return File(dir, "part_${downloadId}_$safeName.tmp")
    }

    fun getPrivateDownloadsDir(context: Context): File {
        val external = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        val dir = if (external != null) File(external, PUBLIC_SUBFOLDER) else File(context.filesDir, "downloads")
        return dir.apply { mkdirs() }
    }

    fun getAvailableBytes(context: Context): Long {
        return runCatching {
            val stat = StatFs(context.filesDir.absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong
        }.getOrDefault(Long.MAX_VALUE)
    }

    /**
     * Moves or copies a completed temp file into the user's chosen storage destination.
     */
    fun finalizeCompletedFile(
        context: Context,
        tempFile: File,
        fileName: String,
        mimeType: String,
        location: DownloadLocation,
    ): SavedFileResult {
        if (!tempFile.exists() || tempFile.length() == 0L) {
            throw IOException("Downloaded file is empty.")
        }
        val finalSize = tempFile.length()

        if (location == DownloadLocation.PUBLIC_DOWNLOADS) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        "${Environment.DIRECTORY_DOWNLOADS}/$PUBLIC_SUBFOLDER",
                    )
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("Could not create MediaStore entry in Downloads.")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(tempFile).use { input ->
                            input.copyTo(out, bufferSize = 64 * 1024)
                        }
                    } ?: throw IOException("Could not open output stream for Downloads.")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    tempFile.delete()
                    return SavedFileResult(
                        filePath = "Downloads/$PUBLIC_SUBFOLDER/$fileName",
                        contentUri = uri.toString(),
                        finalSize = finalSize,
                    )
                } catch (e: Exception) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
            } else {
                // Legacy Android 7–9 (API 24–28): write to public Downloads if writable
                val pubDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    PUBLIC_SUBFOLDER,
                )
                val destDir = if (pubDir.mkdirs() || pubDir.exists()) pubDir else getPrivateDownloadsDir(context)
                val dest = uniqueFile(destDir, fileName)
                tempFile.copyTo(dest, overwrite = true)
                tempFile.delete()
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    dest,
                )
                return SavedFileResult(
                    filePath = dest.absolutePath,
                    contentUri = uri.toString(),
                    finalSize = finalSize,
                )
            }
        }

        // App-private destination
        val dest = uniqueFile(getPrivateDownloadsDir(context), fileName)
        tempFile.copyTo(dest, overwrite = true)
        tempFile.delete()
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            dest,
        )
        return SavedFileResult(
            filePath = dest.absolutePath,
            contentUri = uri.toString(),
            finalSize = finalSize,
        )
    }

    private fun uniqueFile(dir: File, desiredName: String): File {
        var candidate = File(dir, desiredName)
        if (!candidate.exists()) return candidate
        val base = desiredName.substringBeforeLast('.', desiredName)
        val ext = desiredName.substringAfterLast('.', "")
        var index = 1
        while (candidate.exists() && index < 500) {
            val name = if (ext.isNotEmpty()) "${base}_$index.$ext" else "${base}_$index"
            candidate = File(dir, name)
            index++
        }
        return candidate
    }

    fun resolveUri(context: Context, entity: DownloadEntity): Uri? {
        if (entity.contentUri.isNotBlank()) {
            return runCatching { Uri.parse(entity.contentUri) }.getOrNull()
        }
        if (entity.filePath.startsWith("/")) {
            val file = File(entity.filePath)
            if (file.exists()) {
                return runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }.getOrNull()
            }
        }
        return null
    }

    fun deleteStoredFile(context: Context, entity: DownloadEntity) {
        val temp = getTempFile(context, entity.id, entity.fileName)
        if (temp.exists()) temp.delete()

        if (entity.contentUri.startsWith("content://")) {
            runCatching {
                context.contentResolver.delete(Uri.parse(entity.contentUri), null, null)
            }
        }
        if (entity.filePath.startsWith("/")) {
            runCatching {
                val file = File(entity.filePath)
                if (file.exists()) file.delete()
            }
        }
    }

    fun buildOpenIntent(context: Context, entity: DownloadEntity): Intent? {
        val uri = resolveUri(context, entity) ?: return null
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, entity.mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildShareIntent(context: Context, entity: DownloadEntity): Intent? {
        val uri = resolveUri(context, entity) ?: return null
        val share = Intent(Intent.ACTION_SEND).apply {
            type = entity.mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, entity.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(share, "Share ${entity.title}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
