package com.sidekick.app.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator

/**
 * Non-touchable, full-screen overlay view that draws pulsing glowing rounded-rectangle rings
 * with numbered step badges (1, 2, 3) and short labels over the app underneath.
 */
class HighlightOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private var highlights: List<ScreenHighlight> = emptyList()
    private var ringColor: Int = Color.parseColor("#00E5FF")
    private var pulseFraction: Float = 0f

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 9f * density
        maskFilter = BlurMaskFilter(10f * density, BlurMaskFilter.Blur.NORMAL)
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
    }

    private val badgeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = Color.WHITE
    }

    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 13f * density
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }

    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(220, 15, 23, 42)
    }

    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12f * density
        isFakeBoldText = true
    }

    private val rectF = RectF()
    private val labelRectF = RectF()

    private val pulseAnimator: ValueAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 900L
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
        interpolator = AccelerateDecelerateInterpolator()
        addUpdateListener { anim ->
            pulseFraction = anim.animatedValue as Float
            invalidate()
        }
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        applyRingColor(ringColor)
    }

    fun setHighlights(items: List<ScreenHighlight>, colorArgb: Int) {
        highlights = items
        applyRingColor(colorArgb)
        if (items.isNotEmpty()) {
            if (!pulseAnimator.isRunning) {
                pulseAnimator.start()
            }
        } else {
            pulseAnimator.cancel()
        }
        invalidate()
    }

    fun clearHighlights() {
        highlights = emptyList()
        pulseAnimator.cancel()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        pulseAnimator.cancel()
        super.onDetachedFromWindow()
    }

    private fun applyRingColor(colorArgb: Int) {
        ringColor = colorArgb
        ringPaint.color = colorArgb
        glowPaint.color = colorArgb
        badgeFillPaint.color = colorArgb
        // Choose dark text if ring color is very bright (e.g. white or amber)
        val luminance = (0.299 * Color.red(colorArgb) +
            0.587 * Color.green(colorArgb) +
            0.114 * Color.blue(colorArgb)) / 255.0
        badgeTextPaint.color = if (luminance > 0.72) Color.parseColor("#0F172A") else Color.WHITE
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (highlights.isEmpty()) return

        val cornerRadius = 14f * density
        val badgeRadius = 13f * density
        val pulseExpand = pulseFraction * 3.5f * density
        val glowAlpha = (110 + (120 * pulseFraction)).toInt().coerceIn(80, 240)
        glowPaint.alpha = glowAlpha

        highlights.forEach { item ->
            // Outer pulsing glow
            rectF.set(
                item.left - pulseExpand,
                item.top - pulseExpand,
                item.right + pulseExpand,
                item.bottom + pulseExpand
            )
            canvas.drawRoundRect(rectF, cornerRadius, cornerRadius, glowPaint)

            // Crisp inner ring
            rectF.set(item.left, item.top, item.right, item.bottom)
            canvas.drawRoundRect(rectF, cornerRadius, cornerRadius, ringPaint)

            // Numbered step badge at top-left corner of the ring
            val badgeCx = (item.left + badgeRadius * 0.6f).coerceIn(badgeRadius, width - badgeRadius)
            val badgeCy = (item.top - badgeRadius * 0.3f).coerceIn(badgeRadius, height - badgeRadius)
            canvas.drawCircle(badgeCx, badgeCy, badgeRadius, badgeFillPaint)
            canvas.drawCircle(badgeCx, badgeCy, badgeRadius, badgeBorderPaint)

            val stepText = item.step.toString()
            val textOffsetY = (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
            canvas.drawText(stepText, badgeCx, badgeCy - textOffsetY, badgeTextPaint)

            // Short label pill next to the badge
            if (item.label.isNotBlank()) {
                val padH = 8f * density
                val padV = 4f * density
                val textWidth = labelTextPaint.measureText(item.label)
                val pillWidth = textWidth + padH * 2f
                val pillHeight = (labelTextPaint.descent() - labelTextPaint.ascent()) + padV * 2f

                var pillLeft = badgeCx + badgeRadius + 6f * density
                if (pillLeft + pillWidth > width - 8f * density) {
                    pillLeft = (badgeCx - badgeRadius - 6f * density - pillWidth)
                        .coerceAtLeast(8f * density)
                }
                val pillTop = (badgeCy - pillHeight / 2f)
                    .coerceIn(8f * density, (height - pillHeight - 8f * density).coerceAtLeast(8f * density))

                labelRectF.set(pillLeft, pillTop, pillLeft + pillWidth, pillTop + pillHeight)
                canvas.drawRoundRect(labelRectF, 10f * density, 10f * density, labelBgPaint)
                canvas.drawText(
                    item.label,
                    pillLeft + padH,
                    pillTop + padV - labelTextPaint.ascent(),
                    labelTextPaint
                )
            }
        }
    }
}
