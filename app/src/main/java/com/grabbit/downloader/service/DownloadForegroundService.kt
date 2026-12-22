package com.grabbit.downloader.service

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
import com.grabbit.downloader.GrabbitApplication
import com.grabbit.downloader.MainActivity
import com.grabbit.downloader.R
import com.grabbit.downloader.data.TransferItem
import com.grabbit.downloader.data.TransferStatus

class DownloadForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel(this)

        when (intent?.action) {
            ACTION_PAUSE_ALL -> {
                val repo = (application as GrabbitApplication).repository
                repo.pauseAllActive()
                isRunning = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_STOP -> {
                isRunning = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val count = intent?.getIntExtra(EXTRA_COUNT, 1) ?: 1
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Grabbing media..." }
        val progress = intent?.getIntExtra(EXTRA_PROGRESS, 0) ?: 0
        val phase = intent?.getStringExtra(EXTRA_PHASE)

        val notification = buildNotification(this, count, title, progress, phase)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "grabbit_active_transfers"
        private const val NOTIFICATION_ID = 4201
        private const val UPDATE_THROTTLE_MS = 1000L
        private const val ACTION_SYNC = "com.grabbit.downloader.action.SYNC"
        private const val ACTION_PAUSE_ALL = "com.grabbit.downloader.action.PAUSE_ALL"
        private const val ACTION_STOP = "com.grabbit.downloader.action.STOP"
        private const val EXTRA_COUNT = "extra_count"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_PROGRESS = "extra_progress"
        private const val EXTRA_PHASE = "extra_phase"

        @Volatile
        private var isRunning = false

        @Volatile
        private var lastNotifyMs = 0L

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Active grabs",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Shows progress while files are downloading"
                }
                manager.createNotificationChannel(channel)
            }
        }

        private fun buildNotification(
            context: Context,
            activeCount: Int,
            title: String,
            progress: Int,
            phase: String?,
        ): Notification {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentIntent = PendingIntent.getActivity(
                context,
                100,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val pauseIntent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_PAUSE_ALL
            }
            val pausePendingIntent = PendingIntent.getService(
                context,
                101,
                pauseIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val contentTitle = if (activeCount == 1) {
                "Grabbing 1 item"
            } else {
                "Grabbing $activeCount items"
            }
            val contentText = if (!phase.isNullOrBlank() && progress == 0) {
                "$title • $phase"
            } else {
                if (progress > 0) "$title ($progress%)" else title
            }

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_grabbit)
                .setContentTitle(contentTitle)
                .setContentText(contentText)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
                .setContentIntent(contentIntent)
                .addAction(android.R.drawable.ic_media_pause, "Pause", pausePendingIntent)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
        }

        fun sync(context: Context, transfers: List<TransferItem>) {
            val active = transfers.filter { it.status == TransferStatus.ACTIVE }
            if (active.isEmpty()) {
                if (isRunning) {
                    isRunning = false
                    lastNotifyMs = 0L
                    runCatching {
                        context.startService(
                            Intent(context, DownloadForegroundService::class.java).apply {
                                action = ACTION_STOP
                            },
                        )
                    }
                }
                return
            }

            val now = System.currentTimeMillis()
            val top = active.first()
            if (!isRunning) {
                isRunning = true
                lastNotifyMs = now
                val intent = Intent(context, DownloadForegroundService::class.java).apply {
                    action = ACTION_SYNC
                    putExtra(EXTRA_COUNT, active.size)
                    putExtra(EXTRA_TITLE, top.title)
                    putExtra(EXTRA_PROGRESS, top.progressPercent)
                    putExtra(EXTRA_PHASE, top.statusPhase)
                }
                runCatching {
                    ContextCompat.startForegroundService(context, intent)
                }
            } else if (now - lastNotifyMs >= UPDATE_THROTTLE_MS) {
                lastNotifyMs = now
                ensureChannel(context)
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                runCatching {
                    manager.notify(
                        NOTIFICATION_ID,
                        buildNotification(context, active.size, top.title, top.progressPercent, top.statusPhase),
                    )
                }
            }
        }
    }
}
