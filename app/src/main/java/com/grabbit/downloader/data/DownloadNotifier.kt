package com.grabbit.downloader.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.grabbit.downloader.MainActivity
import com.grabbit.downloader.R

object DownloadNotifier {

    private const val CHANNEL_ID = "grabbit_saved"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_saved),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.notification_channel_saved_desc)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun notifySaved(context: Context, id: String, title: String, category: MediaCategory) {
        val contentText = when (category) {
            MediaCategory.MUSIC -> "\"${title}\" (song) is ready to play offline."
            MediaCategory.VIDEO -> "\"${title}\" (video) is ready to play offline."
            MediaCategory.IMAGE -> "\"${title}\" (image) is saved."
        }
        notify(context, id.hashCode(), "Grabbed!", contentText)
    }

    fun notifyUpdated(context: Context, version: String) =
        notify(context, "updated".hashCode(), "Grabbit is up to date", "Version $version is installed. Tap to open.")

    private fun notify(context: Context, id: Int, title: String, text: String) {
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            id,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_grabbit)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(id, notification)
        }
    }
}
