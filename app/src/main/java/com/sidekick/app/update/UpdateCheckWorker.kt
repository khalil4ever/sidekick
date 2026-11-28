package com.sidekick.app.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sidekick.app.BuildConfig
import com.sidekick.app.data.SidekickPreferences
import com.sidekick.app.util.NetworkUtils
import java.util.concurrent.TimeUnit

/**
 * Periodic 24-hour background update check powered by WorkManager.
 * Stays silent on failure and notifies the user if a newer GitHub Release is available.
 */
class UpdateCheckWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = SidekickPreferences(applicationContext)
        if (!prefs.autoCheckUpdates) return Result.success()
        if (!NetworkUtils.isInternetAvailable(applicationContext)) return Result.success()

        val client = GitHubReleaseClient()
        val checkResult = client.checkLatestRelease(
            repoSlug = prefs.updateRepo,
            installedVersionName = BuildConfig.VERSION_NAME
        )

        prefs.lastUpdateCheckMs = System.currentTimeMillis()

        if (checkResult is UpdateCheckResult.UpdateAvailable) {
            UpdateNotifications.showUpdateAvailable(
                context = applicationContext,
                tagName = checkResult.release.tagName
            )
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "sidekick_periodic_update_check"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
