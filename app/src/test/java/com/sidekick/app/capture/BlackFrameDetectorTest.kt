package com.sidekick.app.capture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlackFrameDetectorTest {

    @Test
    fun detectsAllBlackPixels() {
        val black = IntArray(100) { 0xFF000000.toInt() }
        assertTrue(BlackFrameDetector.isFullyBlackPixels(black))
    }

    @Test
    fun detectsNearBlackPixelsWithinThreshold() {
        val nearBlack = IntArray(50) { 0xFF040506.toInt() }
        assertTrue(BlackFrameDetector.isFullyBlackPixels(nearBlack))
    }

    @Test
    fun rejectsNormalNonBlackFrame() {
        val pixels = IntArray(100) { 0xFF000000.toInt() }
        pixels[42] = 0xFF4F46E5.toInt()
        assertFalse(BlackFrameDetector.isFullyBlackPixels(pixels))
    }
}
