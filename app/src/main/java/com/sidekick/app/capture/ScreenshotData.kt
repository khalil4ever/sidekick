package com.sidekick.app.capture

import android.util.Base64

/**
 * In-memory screenshot payload. Never persisted to disk.
 */
data class ScreenshotData(
    val jpegBytes: ByteArray,
    val width: Int,
    val height: Int,
    val displayWidth: Int = width,
    val displayHeight: Int = height,
    val capturedAtMs: Long = System.currentTimeMillis(),
    val foregroundPackage: String? = null
) {
    val mimeType: String get() = "image/jpeg"

    fun toBase64(): String = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ScreenshotData) return false
        return jpegBytes.contentEquals(other.jpegBytes) &&
            width == other.width &&
            height == other.height &&
            displayWidth == other.displayWidth &&
            displayHeight == other.displayHeight &&
            capturedAtMs == other.capturedAtMs &&
            foregroundPackage == other.foregroundPackage
    }

    override fun hashCode(): Int {
        var result = jpegBytes.contentHashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + capturedAtMs.hashCode()
        result = 31 * result + (foregroundPackage?.hashCode() ?: 0)
        return result
    }
}
