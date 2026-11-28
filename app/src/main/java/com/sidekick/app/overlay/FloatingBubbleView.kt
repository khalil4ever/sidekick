package com.sidekick.app.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat
import com.sidekick.app.R

/**
 * Compact draggable floating bubble rendered in a TYPE_APPLICATION_OVERLAY window.
 * Shows a small amber indicator dot if MediaProjection has stopped and needs reconnection.
 */
class FloatingBubbleView(context: Context) : FrameLayout(context) {

    private val statusDot: ImageView

    init {
        val density = resources.displayMetrics.density
        val sizePx = (BUBBLE_SIZE_DP * density).toInt()
        val iconPaddingPx = (12 * density).toInt()

        layoutParams = LayoutParams(sizePx, sizePx)

        val circleBackground = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#4F46E5"))
            setStroke((2 * density).toInt(), Color.parseColor("#E0E7FF"))
        }
        background = circleBackground
        elevation = 10 * density
        contentDescription = "Open Sidekick assistant"

        val iconView = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_notification))
            setColorFilter(Color.WHITE)
            setPadding(iconPaddingPx, iconPaddingPx, iconPaddingPx, iconPaddingPx)
        }
        addView(iconView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val dotSizePx = (14 * density).toInt()
        statusDot = ImageView(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#F59E0B"))
                setStroke((2 * density).toInt(), Color.WHITE)
            }
            visibility = GONE
        }
        val dotParams = LayoutParams(dotSizePx, dotSizePx, Gravity.TOP or Gravity.END).apply {
            topMargin = (2 * density).toInt()
            marginEnd = (2 * density).toInt()
        }
        addView(statusDot, dotParams)
    }

    fun setReconnectRequired(reconnectRequired: Boolean) {
        statusDot.visibility = if (reconnectRequired) VISIBLE else GONE
        contentDescription = if (reconnectRequired) {
            "Sidekick screen capture paused. Tap to reconnect."
        } else {
            "Open Sidekick assistant"
        }
    }

    companion object {
        const val BUBBLE_SIZE_DP = 56
    }
}
