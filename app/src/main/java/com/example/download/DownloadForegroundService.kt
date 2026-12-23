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
 * the user switches apps or turns off the screen, posting clean progress notifications.
 */
class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val initialNotification = buildNotification(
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
            var lastCompletedSeen: String? = null
            app.downloadManager.notificationSnapshot.collectLatest { snap ->
                if (!snap.lastCompletedTitle.isNullOrBlank() && snap.lastCompletedTitle != lastCompletedSeen) {
                    lastCompletedSeen = snap.lastCompletedTitle
                    postCompletionNotification(snap.lastCompletedTitle)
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
                        buildNotification(title, content, snap.progressPercent, snap.progressPercent == 0),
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

    private fun buildNotification(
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

        return NotificationCompat.Builder(this, CHANNEL_ID)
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

    private fun postCompletionNotification(fileTitle: String) {
        val openIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).apply {
                putExtra(EXTRA_OPEN_DOWNLOADS, true)
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Download complete")
            .setContentText(fileTitle)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        getSystemService(NotificationManager::class.java)
            ?.notify((System.currentTimeMillis() and 0x7FFF).toInt() + 100, notification)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_desc)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "kazistube_downloads"
        const val NOTIFICATION_ID = 4101
        const val EXTRA_OPEN_DOWNLOADS = "open_downloads"

        fun startOrUpdate(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }
}
