package com.sidekick.app.capture

import android.content.Intent

/**
 * Process-local, in-memory handoff for MediaProjection consent result between
 * Activities and SidekickOverlayService.
 */
object MediaProjectionHolder {
    @Volatile
    var resultCode: Int? = null
        private set

    @Volatile
    var resultData: Intent? = null
        private set

    fun set(code: Int, data: Intent) {
        resultCode = code
        resultData = data
    }

    fun consume(): Pair<Int, Intent>? {
        val code = resultCode ?: return null
        val data = resultData ?: return null
        resultCode = null
        resultData = null
        return code to data
    }

    fun hasPendingGrant(): Boolean = resultCode != null && resultData != null

    fun clear() {
        resultCode = null
        resultData = null
    }
}
