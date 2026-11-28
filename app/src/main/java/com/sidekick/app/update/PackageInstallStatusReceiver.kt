package com.sidekick.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File

/**
 * Receives [PackageInstaller] session commit callbacks:
 * - Launches Android's system install confirmation screen on [PackageInstaller.STATUS_PENDING_USER_ACTION].
 * - Deletes the cached APK file once the install finishes or fails.
 */
class PackageInstallStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val apkPath = intent.getStringExtra(ApkInstaller.EXTRA_APK_PATH)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(confirmIntent)
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                deleteApk(context, apkPath)
            }

            else -> {
                // Clean up on user cancellation or failure
                deleteApk(context, apkPath)
            }
        }
    }

    private fun deleteApk(context: Context, apkPath: String?) {
        if (!apkPath.isNullOrBlank()) {
            try {
                File(apkPath).delete()
            } catch (_: Exception) {
            }
        }
        ApkInstaller.cleanupCachedApks(context)
    }
}
