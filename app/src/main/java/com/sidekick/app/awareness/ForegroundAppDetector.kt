package com.sidekick.app.awareness

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import com.sidekick.app.util.PermissionUtils

/**
 * Detects the currently active foreground app package name using UsageStatsManager.
 * Completely optional: returns null if Usage Access permission has not been granted.
 */
class ForegroundAppDetector(private val context: Context) {

    private val usageStatsManager: UsageStatsManager? =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    /**
     * Returns the most recent foreground app package name, or null if permission is denied
     * or no recent foreground event is available.
     */
    fun getForegroundPackageName(): String? {
        if (!PermissionUtils.hasUsageAccessPermission(context)) return null
        val manager = usageStatsManager ?: return null

        val endTime = System.currentTimeMillis()
        val startTime = endTime - LOOKBACK_WINDOW_MS

        return try {
            val events = manager.queryEvents(startTime, endTime) ?: return null
            val event = UsageEvents.Event()
            var latestPackage: String? = null
            var latestTimestamp = 0L

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val isForeground = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
                } else {
                    @Suppress("DEPRECATION")
                    event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
                }
                if (isForeground && event.timeStamp >= latestTimestamp) {
                    latestTimestamp = event.timeStamp
                    latestPackage = event.packageName
                }
            }
            latestPackage
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val LOOKBACK_WINDOW_MS = 60_000L * 5 // 5 minutes
    }
}
