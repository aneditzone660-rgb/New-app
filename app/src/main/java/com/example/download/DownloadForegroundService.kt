package com.example.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.KazisTubeApp
import com.example.MainActivity
import com.example.R
import com.example.util.UrlAndFormatUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Data-sync foreground service that keeps active KazisTube downloads alive when
 * the user switches apps or turns off the screen, posting clean progress,
 * completion (tap to open the file), and failure notifications.
 */
class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val initialNotification = buildProgressNotification(
            title = "KazisTube Downloads",
            content = "Preparing download queue…",
            progress = 0,
            indeterminate = true,
        )
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    initialNotification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(NOTIFICATION_ID, initialNotification)
            }
        }

        val app = application as? KazisTubeApp ?: run {
            stopSelf()
            return START_NOT_STICKY
        }

        serviceScope.launch {
            var lastCompletedIdSeen = 0L
            var lastFailedIdSeen = 0L
            app.downloadManager.notificationSnapshot.collectLatest { snap ->
                if (snap.lastCompletedId > 0L && snap.lastCompletedId != lastCompletedIdSeen && !snap.lastCompletedTitle.isNullOrBlank()) {
                    lastCompletedIdSeen = snap.lastCompletedId
                    postCompletionNotification(snap.lastCompletedId, snap.lastCompletedTitle)
                }

                if (snap.lastFailedId > 0L && snap.lastFailedId != lastFailedIdSeen && !snap.lastFailedMessage.isNullOrBlank()) {
                    lastFailedIdSeen = snap.lastFailedId
                    postFailureNotification(
                        snap.lastFailedId,
                        snap.lastFailedTitle ?: "Download failed",
                        snap.lastFailedMessage,
                    )
                }

                if (snap.activeCount > 0) {
                    val speedText = if (snap.speedBytesPerSec > 0) {
                        " • ${UrlAndFormatUtils.formatSpeed(snap.speedBytesPerSec)}"
                    } else ""
                    val title = if (snap.activeCount == 1) {
                        snap.primaryTitle.ifBlank { "Downloading media…" }
                    } else {
                        "Downloading ${snap.activeCount} files"
                    }
                    val content = if (snap.progressPercent > 0) {
                        "${snap.progressPercent}%$speedText"
                    } else {
                        "Downloading…$speedText"
                    }
                    val mgr = getSystemService(NotificationManager::class.java)
                    mgr?.notify(
                        NOTIFICATION_ID,
                        buildProgressNotification(title, content, snap.progressPercent, snap.progressPercent == 0),
                    )
                } else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildProgressNotification(
        title: String,
        content: String,
        progress: Int,
        indeterminate: Boolean,
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                putExtra(EXTRA_OPEN_DOWNLOADS, true)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_PROGRESS_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(openIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress.coerceIn(0, 100), indeterminate)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun postCompletionNotification(downloadId: Long, fileTitle: String) {
        val openIntent = PendingIntent.getActivity(
            this,
            downloadId.toInt() + 1000,
            Intent(this, MainActivity::class.java).apply {
                putExtra(EXTRA_OPEN_DOWNLOADS, true)
                putExtra(EXTRA_OPEN_DOWNLOAD_ID, downloadId)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ALERTS_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Download complete — tap to play")
            .setContentText(fileTitle)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        getSystemService(NotificationManager::class.java)
            ?.notify((downloadId and 0x7FFF).toInt() + 200, notification)
    }

    private fun postFailureNotification(downloadId: Long, fileTitle: String, reason: String) {
        val openIntent = PendingIntent.getActivity(
            this,
            downloadId.toInt() + 3000,
            Intent(this, MainActivity::class.java).apply {
                putExtra(EXTRA_OPEN_DOWNLOADS, true)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ALERTS_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Failed: $fileTitle")
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        getSystemService(NotificationManager::class.java)
            ?.notify((downloadId and 0x7FFF).toInt() + 400, notification)
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java) ?: return
            val progressChannel = NotificationChannel(
                CHANNEL_PROGRESS_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_desc)
            }
            val alertsChannel = NotificationChannel(
                CHANNEL_ALERTS_ID,
                "Download Completed & Failed",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Alerts when KazisTube finishes or fails a download"
            }
            mgr.createNotificationChannel(progressChannel)
            mgr.createNotificationChannel(alertsChannel)
        }
    }

    companion object {
        const val CHANNEL_PROGRESS_ID = "kazistube_downloads"
        const val CHANNEL_ALERTS_ID = "kazistube_download_alerts"
        const val NOTIFICATION_ID = 4101
        const val EXTRA_OPEN_DOWNLOADS = "open_downloads"
        const val EXTRA_OPEN_DOWNLOAD_ID = "open_download_id"

        fun startOrUpdate(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }
}
