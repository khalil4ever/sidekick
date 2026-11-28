package com.sidekick.app.overlay

import com.sidekick.app.ai.HighlightBox

/**
 * Pure screen-coordinate rectangle (in pixels relative to the highlight overlay window).
 */
data class ScreenHighlight(
    val step: Int,
    val label: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

/**
 * Describes the mapping from screenshot pixel dimensions to the physical display and
 * overlay window coordinates (accounting for status bar, navigation bar, and display cutout offsets).
 */
data class DisplayGeometry(
    val screenshotWidth: Int,
    val screenshotHeight: Int,
    val displayWidth: Int,
    val displayHeight: Int,
    val windowOffsetX: Int = 0,
    val windowOffsetY: Int = 0,
    val insetLeft: Int = 0,
    val insetTop: Int = 0,
    val insetRight: Int = 0,
    val insetBottom: Int = 0
)

/**
 * Converts Gemini's normalized `box_2d` ([ymin, xmin, ymax, xmax] in 0..1000) into
 * padded (~8%) screen pixel rectangles, skipping invalid or off-screen boxes.
 */
object HighlightCoordinateMapper {

    private const val NORMALIZED_MAX = 1000f
    private const val MIN_NORMALIZED_SPAN = 8
    private const val BOX_PADDING_RATIO = 0.08f
    private const val MIN_PIXEL_SIZE = 12f

    fun mapHighlights(
        boxes: List<HighlightBox>,
        geometry: DisplayGeometry
    ): List<ScreenHighlight> {
        if (geometry.screenshotWidth <= 0 || geometry.screenshotHeight <= 0) return emptyList()
        if (geometry.displayWidth <= 0 || geometry.displayHeight <= 0) return emptyList()

        return boxes
            .sortedBy { it.step }
            .mapNotNull { box -> mapSingle(box, geometry) }
    }

    fun mapSingle(
        box: HighlightBox,
        geometry: DisplayGeometry
    ): ScreenHighlight? {
        if (box.box2d.size != 4) return null

        val yMin = box.box2d[0]
        val xMin = box.box2d[1]
        val yMax = box.box2d[2]
        val xMax = box.box2d[3]

        // Reject out-of-range or inverted boxes
        if (xMin < 0 || yMin < 0 || xMax > 1000 || yMax > 1000) return null
        if (xMax - xMin < MIN_NORMALIZED_SPAN || yMax - yMin < MIN_NORMALIZED_SPAN) return null

        // Convert normalized 0..1000 -> screenshot pixels -> physical display pixels
        val scaleX = geometry.displayWidth.toFloat() / geometry.screenshotWidth.toFloat()
        val scaleY = geometry.displayHeight.toFloat() / geometry.screenshotHeight.toFloat()

        val shotLeft = (xMin / NORMALIZED_MAX) * geometry.screenshotWidth
        val shotTop = (yMin / NORMALIZED_MAX) * geometry.screenshotHeight
        val shotRight = (xMax / NORMALIZED_MAX) * geometry.screenshotWidth
        val shotBottom = (yMax / NORMALIZED_MAX) * geometry.screenshotHeight

        val rawLeft = shotLeft * scaleX - geometry.windowOffsetX
        val rawTop = shotTop * scaleY - geometry.windowOffsetY
        val rawRight = shotRight * scaleX - geometry.windowOffsetX
        val rawBottom = shotBottom * scaleY - geometry.windowOffsetY

        // Pad ~8% larger than the detected box
        val boxW = rawRight - rawLeft
        val boxH = rawBottom - rawTop
        val padX = boxW * BOX_PADDING_RATIO
        val padY = boxH * BOX_PADDING_RATIO

        val minX = geometry.insetLeft.toFloat().coerceAtLeast(0f)
        val minY = geometry.insetTop.toFloat().coerceAtLeast(0f)
        val maxX = (geometry.displayWidth - geometry.windowOffsetX - geometry.insetRight)
            .toFloat()
            .coerceAtLeast(minX)
        val maxY = (geometry.displayHeight - geometry.windowOffsetY - geometry.insetBottom)
            .toFloat()
            .coerceAtLeast(minY)

        // If the entire box lies outside the visible display bounds, skip it
        if (rawRight <= minX || rawLeft >= maxX || rawBottom <= minY || rawTop >= maxY) {
            return null
        }

        val left = (rawLeft - padX).coerceIn(minX, maxX)
        val top = (rawTop - padY).coerceIn(minY, maxY)
        val right = (rawRight + padX).coerceIn(minX, maxX)
        val bottom = (rawBottom + padY).coerceIn(minY, maxY)

        if (right - left < MIN_PIXEL_SIZE || bottom - top < MIN_PIXEL_SIZE) {
            return null
        }

        return ScreenHighlight(
            step = box.step.coerceAtLeast(1),
            label = box.label.trim(),
            left = left,
            top = top,
            right = right,
            bottom = bottom
        )
    }
}
