package com.sidekick.app.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.sidekick.app.data.SidekickPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * Manages the floating bubble and compact Compose panel windows via [WindowManager].
 *
 * Features:
 * - Draggable bubble that snaps smoothly to left or right edge and persists position.
 * - Fades to 50% opacity when idle; restores to 100% on interaction.
 * - Survives configuration changes / screen rotation.
 * - Hides cleanly for ~150ms before screenshots so the bubble never appears in captures.
 * - Hides automatically when a blocked app (banking / password manager) is open.
 */
class OverlayController(
    private val context: Context,
    private val preferences: SidekickPreferences,
    private val uiState: StateFlow<OverlayPanelUiState>,
    private val onBubbleTapped: () -> Unit,
    private val onQuestionChange: (String) -> Unit,
    private val onHelpMeClick: () -> Unit,
    private val onRefreshScreenClick: () -> Unit,
    private val onClearHighlightsClick: () -> Unit,
    private val onAlysionModeChange: (com.sidekick.app.skills.AlysionMode) -> Unit,
    private val onReconnectClick: () -> Unit,
    private val onOpenSettingsClick: () -> Unit,
    private val onRetryClick: () -> Unit,
    private val onClearChatClick: () -> Unit,
    private val onHighlightsDismissed: () -> Unit = {}
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var bubbleView: FloatingBubbleView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelView: ComposeView? = null
    private var panelLifecycleOwner: OverlayLifecycleOwner? = null
    private var highlightView: HighlightOverlayView? = null

    private var isPanelOpen = false
    private var hasActiveHighlights = false
    private var isHiddenForBlockedApp = false
    private var isTemporarilyHiddenForCapture = false

    private val idleFadeRunnable = Runnable {
        bubbleView?.animate()?.alpha(IDLE_ALPHA)?.setDuration(250L)?.start()
    }

    private val autoDismissHighlightsRunnable = Runnable {
        clearHighlights()
    }

    fun showBubble() {
        if (bubbleView != null) {
            updateVisibility()
            return
        }

        val (screenW, screenH) = getDisplaySize()
        val bubblePx = (FloatingBubbleView.BUBBLE_SIZE_DP * context.resources.displayMetrics.density).toInt()
        val marginPx = (EDGE_MARGIN_DP * context.resources.displayMetrics.density).toInt()

        val initialX = if (preferences.bubbleSnappedRight) {
            screenW - bubblePx - marginPx
        } else {
            marginPx
        }
        val initialY = (preferences.bubbleYFraction * (screenH - bubblePx)).toInt()
            .coerceIn(marginPx, maxOf(marginPx, screenH - bubblePx - marginPx))

        val params = WindowManager.LayoutParams(
            bubblePx,
            bubblePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }

        val view = FloatingBubbleView(context)
        attachDragAndTapListener(view, params)

        bubbleView = view
        bubbleParams = params
        windowManager.addView(view, params)
        updateVisibility()
        scheduleIdleFade()
    }

    fun setReconnectRequired(required: Boolean) {
        mainHandler.post {
            bubbleView?.setReconnectRequired(required)
        }
    }

    /**
     * Converts normalized `box_2d` coordinates using the exact screenshot dimensions plus
     * real display bounds and system bar / display cutout offsets, then renders pulsing rings
     * in a full-screen pass-through overlay for 8 seconds.
     *
     * @return the number of valid on-screen highlights actually rendered.
     */
    fun showHighlights(
        boxes: List<com.sidekick.app.ai.HighlightBox>,
        screenshot: com.sidekick.app.capture.ScreenshotData
    ): Int {
        if (isHiddenForBlockedApp || boxes.isEmpty() || !preferences.showHighlights) {
            clearHighlights()
            return 0
        }

        ensureHighlightWindowAttached()
        val view = highlightView ?: return 0

        val geometry = computeDisplayGeometry(screenshot, view)
        val mapped = HighlightCoordinateMapper.mapHighlights(boxes, geometry)
        if (mapped.isEmpty()) {
            clearHighlights()
            return 0
        }

        hasActiveHighlights = true
        mainHandler.removeCallbacks(autoDismissHighlightsRunnable)
        view.setHighlights(mapped, preferences.highlightColorArgb)
        updateVisibility()
        mainHandler.postDelayed(autoDismissHighlightsRunnable, HIGHLIGHT_AUTO_DISMISS_MS)
        return mapped.size
    }

    fun clearHighlights() {
        mainHandler.removeCallbacks(autoDismissHighlightsRunnable)
        val wasActive = hasActiveHighlights
        hasActiveHighlights = false
        highlightView?.clearHighlights()
        updateVisibility()
        if (wasActive) {
            onHighlightsDismissed()
        }
    }

    fun openPanel() {
        if (isPanelOpen) return
        if (isHiddenForBlockedApp) return

        val lifecycleOwner = OverlayLifecycleOwner().apply {
            onCreate()
            onStart()
            onResume()
        }

        val composeView = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setContent {
                val state by uiState.collectAsState()
                AssistantPanelContent(
                    state = state,
                    onQuestionChange = onQuestionChange,
                    onHelpMeClick = onHelpMeClick,
                    onRefreshScreenClick = onRefreshScreenClick,
                    onClearHighlightsClick = onClearHighlightsClick,
                    onAlysionModeChange = onAlysionModeChange,
                    onReconnectClick = onReconnectClick,
                    onOpenSettingsClick = onOpenSettingsClick,
                    onRetryClick = onRetryClick,
                    onClearChatClick = onClearChatClick,
                    onCloseClick = { closePanel() }
                )
            }
        }

        val panelParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            @Suppress("DEPRECATION")
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        panelLifecycleOwner = lifecycleOwner
        panelView = composeView
        isPanelOpen = true
        windowManager.addView(composeView, panelParams)
        updateVisibility()
    }

    fun closePanel() {
        if (!isPanelOpen) return
        isPanelOpen = false
        val view = panelView
        panelView = null
        if (view != null) {
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
        panelLifecycleOwner?.let {
            it.onPause()
            it.onStop()
            it.onDestroy()
        }
        panelLifecycleOwner = null
        updateVisibility()
        scheduleIdleFade()
    }

    fun isPanelOpen(): Boolean = isPanelOpen

    /**
     * Hides bubble, panel, AND highlight overlay for ~150ms before capturing so nothing from
     * Sidekick ever appears in the screenshot, executes [captureBlock], then restores visibility.
     */
    suspend fun <T> withOverlaysHiddenForCapture(captureBlock: suspend () -> T): T {
        isTemporarilyHiddenForCapture = true
        mainHandler.post { updateVisibility() }
        delay(PRE_CAPTURE_HIDE_DELAY_MS)
        return try {
            captureBlock()
        } finally {
            isTemporarilyHiddenForCapture = false
            mainHandler.post {
                updateVisibility()
                if (!isPanelOpen) {
                    scheduleIdleFade()
                }
            }
        }
    }

    fun setHiddenForBlockedApp(hidden: Boolean) {
        if (isHiddenForBlockedApp == hidden) return
        isHiddenForBlockedApp = hidden
        mainHandler.post {
            if (hidden) {
                clearHighlights()
                if (isPanelOpen) {
                    closePanel()
                }
            }
            updateVisibility()
        }
    }

    /**
     * Called on device rotation / screen size change so the bubble stays cleanly
     * snapped to its edge and any stale highlights are cleared.
     */
    fun onConfigurationChanged() {
        clearHighlights()
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        val (screenW, screenH) = getDisplaySize()
        val bubblePx = params.width
        val marginPx = (EDGE_MARGIN_DP * context.resources.displayMetrics.density).toInt()

        params.x = if (preferences.bubbleSnappedRight) {
            screenW - bubblePx - marginPx
        } else {
            marginPx
        }
        params.y = (preferences.bubbleYFraction * (screenH - bubblePx)).toInt()
            .coerceIn(marginPx, maxOf(marginPx, screenH - bubblePx - marginPx))

        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
        }
    }

    fun destroy() {
        mainHandler.removeCallbacks(idleFadeRunnable)
        mainHandler.removeCallbacks(autoDismissHighlightsRunnable)
        closePanel()
        val hView = highlightView
        highlightView = null
        hasActiveHighlights = false
        if (hView != null) {
            try {
                windowManager.removeView(hView)
            } catch (_: Exception) {
            }
        }
        val view = bubbleView
        bubbleView = null
        bubbleParams = null
        if (view != null) {
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
        }
    }

    private fun ensureHighlightWindowAttached() {
        if (highlightView != null) return
        val view = HighlightOverlayView(context)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        highlightView = view
        try {
            windowManager.addView(view, params)
        } catch (_: Exception) {
            highlightView = null
        }
    }

    private fun computeDisplayGeometry(
        screenshot: com.sidekick.app.capture.ScreenshotData,
        overlayView: View
    ): DisplayGeometry {
        val (displayW, displayH) = getDisplaySize()
        val location = IntArray(2)
        overlayView.getLocationOnScreen(location)

        var insetLeft = 0
        var insetTop = 0
        var insetRight = 0
        var insetBottom = 0

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val sysInsets = metrics.windowInsets.getInsetsIgnoringVisibility(
                android.view.WindowInsets.Type.displayCutout()
            )
            // Only apply cutout insets as safe clamp bounds; status/nav bar offsets are
            // already reflected in overlayView's locationOnScreen when FLAG_LAYOUT_IN_SCREEN is set.
            insetLeft = sysInsets.left
            insetTop = sysInsets.top
            insetRight = sysInsets.right
            insetBottom = sysInsets.bottom
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val cutout = overlayView.rootWindowInsets?.displayCutout
            if (cutout != null) {
                insetLeft = cutout.safeInsetLeft
                insetTop = cutout.safeInsetTop
                insetRight = cutout.safeInsetRight
                insetBottom = cutout.safeInsetBottom
            }
        }

        return DisplayGeometry(
            screenshotWidth = screenshot.width,
            screenshotHeight = screenshot.height,
            displayWidth = if (screenshot.displayWidth > 0) screenshot.displayWidth else displayW,
            displayHeight = if (screenshot.displayHeight > 0) screenshot.displayHeight else displayH,
            windowOffsetX = location[0],
            windowOffsetY = location[1],
            insetLeft = insetLeft,
            insetTop = insetTop,
            insetRight = insetRight,
            insetBottom = insetBottom
        )
    }

    private fun updateVisibility() {
        val hideAll = isHiddenForBlockedApp || isTemporarilyHiddenForCapture
        bubbleView?.visibility = if (hideAll || isPanelOpen) View.GONE else View.VISIBLE
        panelView?.visibility = if (hideAll) View.INVISIBLE else View.VISIBLE
        highlightView?.visibility =
            if (hideAll || !hasActiveHighlights) View.GONE else View.VISIBLE
    }

    private fun wakeBubbleOpacity() {
        mainHandler.removeCallbacks(idleFadeRunnable)
        bubbleView?.animate()?.cancel()
        bubbleView?.alpha = ACTIVE_ALPHA
    }

    private fun scheduleIdleFade() {
        mainHandler.removeCallbacks(idleFadeRunnable)
        mainHandler.postDelayed(idleFadeRunnable, IDLE_FADE_DELAY_MS)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragAndTapListener(
        view: FloatingBubbleView,
        params: WindowManager.LayoutParams
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    wakeBubbleOpacity()
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        val (screenW, screenH) = getDisplaySize()
                        params.x = (initialX + dx).coerceIn(0, maxOf(0, screenW - params.width))
                        params.y = (initialY + dy).coerceIn(0, maxOf(0, screenH - params.height))
                        try {
                            windowManager.updateViewLayout(view, params)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        onBubbleTapped()
                    } else {
                        snapToEdgeAndSave(view, params)
                        scheduleIdleFade()
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    snapToEdgeAndSave(view, params)
                    scheduleIdleFade()
                    true
                }

                else -> false
            }
        }
    }

    private fun snapToEdgeAndSave(
        view: FloatingBubbleView,
        params: WindowManager.LayoutParams
    ) {
        val (screenW, screenH) = getDisplaySize()
        val marginPx = (EDGE_MARGIN_DP * context.resources.displayMetrics.density).toInt()
        val bubbleCenterX = params.x + params.width / 2
        val snapRight = bubbleCenterX >= screenW / 2
        val targetX = if (snapRight) screenW - params.width - marginPx else marginPx

        val usableHeight = maxOf(1, screenH - params.height)
        val yFraction = params.y.toFloat() / usableHeight.toFloat()
        preferences.bubbleSnappedRight = snapRight
        preferences.bubbleYFraction = yFraction

        val startX = params.x
        ValueAnimator.ofInt(startX, targetX).apply {
            duration = 200L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                try {
                    if (view.isAttachedToWindow) {
                        windowManager.updateViewLayout(view, params)
                    }
                } catch (_: Exception) {
                }
            }
            start()
        }
    }

    private fun getDisplaySize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels to metrics.heightPixels
        }
    }

    companion object {
        private const val EDGE_MARGIN_DP = 10
        private const val ACTIVE_ALPHA = 1.0f
        private const val IDLE_ALPHA = 0.5f
        private const val IDLE_FADE_DELAY_MS = 3_000L
        private const val PRE_CAPTURE_HIDE_DELAY_MS = 150L
        private const val HIGHLIGHT_AUTO_DISMISS_MS = 8_000L
    }
}
