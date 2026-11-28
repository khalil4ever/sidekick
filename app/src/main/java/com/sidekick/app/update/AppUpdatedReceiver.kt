package com.sidekick.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Fires immediately after Sidekick is updated via APK install (MY_PACKAGE_REPLACED).
 * Cleans up cached APKs and posts "Sidekick updated. Tap to reconnect" so the user
 * can re-enable screen capture and the floating bubble.
 */
class AppUpdatedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        ApkInstaller.cleanupCachedApks(context)
        UpdateNotifications.showUpdatedReconnect(context)
    }
}
