package com.sidekick.app.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.sidekick.app.MainActivity
import com.sidekick.app.R
import com.sidekick.app.util.PermissionUtils

/**
 * Posts notifications for background update availability and post-update reconnection.
 */
object UpdateNotifications {

    private const val CHANNEL_ID = "sidekick_updates_channel"
    private const val NOTIF_UPDATE_AVAILABLE = 4301
    private const val NOTIF_UPDATED_RECONNECT = 4302

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Sidekick Updates",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifies when a new Sidekick version is available or after an update."
        }
        manager.createNotificationChannel(channel)
    }

    fun showUpdateAvailable(context: Context, tagName: String) {
        if (!PermissionUtils.hasNotificationPermission(context)) return
        ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_SHOW_UPDATE_DIALOG, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIF_UPDATE_AVAILABLE,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Sidekick update available")
            .setContentText("Version $tagName is ready. Tap to review and update.")
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIF_UPDATE_AVAILABLE, notification)
    }

    fun showUpdatedReconnect(context: Context) {
        if (!PermissionUtils.hasNotificationPermission(context)) return
        ensureChannel(context)

        val reconnectIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_RECONNECT_AFTER_UPDATE, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIF_UPDATED_RECONNECT,
            reconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Sidekick updated. Tap to reconnect")
            .setContentText("Open Sidekick to re-enable screen capture and the floating bubble.")
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIF_UPDATED_RECONNECT, notification)
    }
}
