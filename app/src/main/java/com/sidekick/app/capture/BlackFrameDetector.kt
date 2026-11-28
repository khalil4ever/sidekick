package com.sidekick.app.capture

import android.graphics.Bitmap

/**
 * Detects whether a captured frame is completely black (typical when the foreground app
 * sets FLAG_SECURE to block screenshots).
 */
object BlackFrameDetector {

    private const val CHANNEL_BLACK_THRESHOLD = 8
    private const val SAMPLE_GRID_SIZE = 24

    /**
     * Checks a sampled grid of pixels across the [bitmap].
     * Returns true if every sampled pixel is black (or near-black).
     */
    fun isFullyBlack(bitmap: Bitmap): Boolean {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return true

        val stepX = maxOf(1, width / SAMPLE_GRID_SIZE)
        val stepY = maxOf(1, height / SAMPLE_GRID_SIZE)

        val sampled = ArrayList<Int>(SAMPLE_GRID_SIZE * SAMPLE_GRID_SIZE)
        var y = stepY / 2
        while (y < height) {
            var x = stepX / 2
            while (x < width) {
                sampled.add(bitmap.getPixel(x, y))
                x += stepX
            }
            y += stepY
        }

        return isFullyBlackPixels(sampled.toIntArray())
    }

    /**
     * Pure JVM-testable check over ARGB_8888 pixel integers.
     */
    fun isFullyBlackPixels(argbPixels: IntArray): Boolean {
        if (argbPixels.isEmpty()) return true
        for (pixel in argbPixels) {
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            if (r > CHANNEL_BLACK_THRESHOLD || g > CHANNEL_BLACK_THRESHOLD || b > CHANNEL_BLACK_THRESHOLD) {
                return false
            }
        }
        return true
    }
}
