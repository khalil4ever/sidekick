package com.sidekick.app.overlay

import com.sidekick.app.ai.HighlightBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlightCoordinateMapperTest {

    private val geometry = DisplayGeometry(
        screenshotWidth = 640,
        screenshotHeight = 1280,
        displayWidth = 1080,
        displayHeight = 2160,
        windowOffsetX = 0,
        windowOffsetY = 0,
        insetLeft = 0,
        insetTop = 80,
        insetRight = 0,
        insetBottom = 40
    )

    @Test
    fun convertsNormalizedBoxToScaledPaddedPixels() {
        // Box covering x=200..400, y=500..700 in 0..1000
        // Unpadded display coords: left=216, right=432 (w=216), top=1080, bottom=1512 (h=432)
        // 8% padding: padX=17.28, padY=34.56
        val box = HighlightBox(step = 1, label = "Play this", box2d = listOf(500, 200, 700, 400))
        val mapped = HighlightCoordinateMapper.mapSingle(box, geometry)

        assertNotNull(mapped)
        assertEquals(1, mapped!!.step)
        assertEquals("Play this", mapped.label)
        assertEquals(216f - 216f * 0.08f, mapped.left, 0.5f)
        assertEquals(432f + 216f * 0.08f, mapped.right, 0.5f)
        assertEquals(1080f - 432f * 0.08f, mapped.top, 0.5f)
        assertEquals(1512f + 432f * 0.08f, mapped.bottom, 0.5f)
    }

    @Test
    fun skipsInvalidAndOutOfRangeBoxes() {
        val invalidBoxes = listOf(
            HighlightBox(1, "Negative", listOf(-10, 100, 200, 300)),
            HighlightBox(2, "Over1000", listOf(100, 100, 1200, 300)),
            HighlightBox(3, "Inverted", listOf(500, 400, 300, 600)),
            HighlightBox(4, "TooSmall", listOf(500, 500, 502, 503)),
            HighlightBox(5, "WrongSize", listOf(100, 200, 300))
        )

        val mapped = HighlightCoordinateMapper.mapHighlights(invalidBoxes, geometry)
        assertTrue(mapped.isEmpty())
    }

    @Test
    fun skipsBoxCompletelyHiddenBehindInset() {
        // Box is at y=0..20 -> display y=0..43.2, completely above insetTop=80
        val offscreenBox = HighlightBox(1, "Cutout", listOf(0, 100, 20, 300))
        assertNull(HighlightCoordinateMapper.mapSingle(offscreenBox, geometry))
    }
}
