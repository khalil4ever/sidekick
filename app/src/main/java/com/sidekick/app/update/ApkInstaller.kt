package com.sidekick.app.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.io.File

/**
 * Installs downloaded APKs via Android's [PackageInstaller] API and manages
 * private cache cleanup and "Install unknown apps" permission checks.
 */
object ApkInstaller {

    const val ACTION_INSTALL_STATUS = "com.sidekick.app.action.PACKAGE_INSTALL_STATUS"
    const val EXTRA_APK_PATH = "extra_apk_path"

    fun updatesCacheDir(context: Context): File = File(context.cacheDir, "updates")

    fun canRequestPackageInstalls(context: Context): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun createUnknownSourcesSettingsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * Streams [apkFile] into a [PackageInstaller.Session] and commits it.
     * Android displays its own system install confirmation dialog via [PackageInstallStatusReceiver].
     */
    fun installApk(context: Context, apkFile: File): Result<Unit> {
        if (!apkFile.exists()) {
            return Result.failure(IllegalStateException("Downloaded APK not found."))
        }

        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)

        var sessionId = -1
        return try {
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                apkFile.inputStream().use { input ->
                    session.openWrite("sidekick_update.apk", 0L, apkFile.length()).use { output ->
                        input.copyTo(output, bufferSize = 16 * 1024)
                        session.fsync(output)
                    }
                }

                val statusIntent = Intent(context, PackageInstallStatusReceiver::class.java).apply {
                    action = ACTION_INSTALL_STATUS
                    putExtra(EXTRA_APK_PATH, apkFile.absolutePath)
                }

                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }

                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    statusIntent,
                    flags
                )
                session.commit(pendingIntent.intentSender)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            if (sessionId != -1) {
                try {
                    installer.abandonSession(sessionId)
                } catch (_: Exception) {
                }
            }
            Result.failure(e)
        }
    }

    fun cleanupCachedApks(context: Context) {
        val dir = updatesCacheDir(context)
        if (dir.exists()) {
            dir.listFiles()?.forEach { file ->
                try {
                    file.delete()
                } catch (_: Exception) {
                }
            }
        }
    }
}
