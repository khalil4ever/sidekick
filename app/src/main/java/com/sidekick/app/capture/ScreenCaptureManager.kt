package com.sidekick.app.capture

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

sealed class CaptureResult {
    data class Success(val screenshot: ScreenshotData) : CaptureResult()
    data object ProjectionStopped : CaptureResult()
    data object BlockedBySecureApp : CaptureResult()
    data class Error(val message: String) : CaptureResult()
}

/**
 * Captures the entire device screen in memory using [MediaProjection] + [VirtualDisplay] + [ImageReader].
 *
 * - Never writes screenshots to disk.
 * - Listens to [MediaProjection.Callback.onStop] and notifies [onProjectionStopped].
 * - Detects fully-black frames (FLAG_SECURE) via [BlackFrameDetector].
 */
class ScreenCaptureManager(
    private val context: Context,
    private val onProjectionStopped: () -> Unit
) {
    private val projectionManager =
        context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var mediaProjection: MediaProjection? = null
    private val isActive = AtomicBoolean(false)

    private val captureThread = HandlerThread("SidekickCaptureThread").apply { start() }
    private val captureHandler = Handler(captureThread.looper)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            isActive.set(false)
            mediaProjection = null
            mainHandler.post { onProjectionStopped() }
        }
    }

    fun isProjectionActive(): Boolean = isActive.get() && mediaProjection != null

    fun attachProjection(resultCode: Int, data: Intent): Boolean {
        stopProjection(notifyListener = false)
        return try {
            val projection = projectionManager.getMediaProjection(resultCode, data) ?: return false
            projection.registerCallback(projectionCallback, captureHandler)
            mediaProjection = projection
            isActive.set(true)
            true
        } catch (_: SecurityException) {
            isActive.set(false)
            mediaProjection = null
            false
        } catch (_: IllegalStateException) {
            isActive.set(false)
            mediaProjection = null
            false
        }
    }

    /**
     * Captures a single full-screen frame into memory as a compressed JPEG [ScreenshotData].
     */
    suspend fun captureScreen(foregroundPackage: String? = null): CaptureResult =
        withContext(Dispatchers.Default) {
            val projection = mediaProjection
            if (!isActive.get() || projection == null) {
                return@withContext CaptureResult.ProjectionStopped
            }

            val (screenWidth, screenHeight, densityDpi) = getDisplayDimensions()
            val scale = computeCaptureScale(screenWidth, screenHeight)
            val targetWidth = maxOf(1, (screenWidth * scale).toInt())
            val targetHeight = maxOf(1, (screenHeight * scale).toInt())

            var imageReader: ImageReader? = null
            var virtualDisplay: VirtualDisplay? = null

            try {
                imageReader = ImageReader.newInstance(
                    targetWidth,
                    targetHeight,
                    PixelFormat.RGBA_8888,
                    2
                )

                val frameDeferred = CompletableDeferred<Bitmap?>()
                val delivered = AtomicBoolean(false)

                imageReader.setOnImageAvailableListener({ reader ->
                    if (!delivered.compareAndSet(false, true)) {
                        reader.acquireLatestImage()?.close()
                        return@setOnImageAvailableListener
                    }
                    var image: Image? = null
                    try {
                        image = reader.acquireLatestImage()
                        val bitmap = image?.let { imageToBitmap(it, targetWidth, targetHeight) }
                        frameDeferred.complete(bitmap)
                    } catch (e: Exception) {
                        frameDeferred.complete(null)
                    } finally {
                        image?.close()
                    }
                }, captureHandler)

                virtualDisplay = projection.createVirtualDisplay(
                    "SidekickScreenCapture",
                    targetWidth,
                    targetHeight,
                    densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    imageReader.surface,
                    null,
                    captureHandler
                )

                val bitmap = withTimeoutOrNull(CAPTURE_TIMEOUT_MS) {
                    frameDeferred.await()
                } ?: return@withContext CaptureResult.Error(
                    "Timed out while reading the screen. Please try again."
                )

                try {
                    if (BlackFrameDetector.isFullyBlack(bitmap)) {
                        return@withContext CaptureResult.BlockedBySecureApp
                    }

                    val jpegBytes = ByteArrayOutputStream().use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                        out.toByteArray()
                    }

                    CaptureResult.Success(
                        ScreenshotData(
                            jpegBytes = jpegBytes,
                            width = bitmap.width,
                            height = bitmap.height,
                            displayWidth = screenWidth,
                            displayHeight = screenHeight,
                            foregroundPackage = foregroundPackage
                        )
                    )
                } finally {
                    bitmap.recycle()
                }
            } catch (e: SecurityException) {
                isActive.set(false)
                mediaProjection = null
                mainHandler.post { onProjectionStopped() }
                CaptureResult.ProjectionStopped
            } catch (e: IllegalStateException) {
                isActive.set(false)
                mediaProjection = null
                mainHandler.post { onProjectionStopped() }
                CaptureResult.ProjectionStopped
            } catch (e: Exception) {
                CaptureResult.Error(e.message ?: "Unable to capture screen.")
            } finally {
                try {
                    virtualDisplay?.release()
                } catch (_: Exception) {
                }
                try {
                    imageReader?.close()
                } catch (_: Exception) {
                }
            }
        }

    fun stopProjection(notifyListener: Boolean = false) {
        val current = mediaProjection
        mediaProjection = null
        isActive.set(false)
        if (current != null) {
            try {
                current.unregisterCallback(projectionCallback)
                current.stop()
            } catch (_: Exception) {
            }
        }
        if (notifyListener) {
            mainHandler.post { onProjectionStopped() }
        }
    }

    fun release() {
        stopProjection(notifyListener = false)
        captureThread.quitSafely()
    }

    private fun imageToBitmap(image: Image, width: Int, height: Int): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * width

        val paddedBitmap = Bitmap.createBitmap(
            width + rowPadding / pixelStride,
            height,
            Bitmap.Config.ARGB_8888
        )
        paddedBitmap.copyPixelsFromBuffer(buffer)

        if (paddedBitmap.width == width && paddedBitmap.height == height) {
            return paddedBitmap
        }
        val cropped = Bitmap.createBitmap(paddedBitmap, 0, 0, width, height)
        paddedBitmap.recycle()
        return cropped
    }

    private fun getDisplayDimensions(): Triple<Int, Int, Int> {
        val densityDpi = context.resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            Triple(bounds.width(), bounds.height(), densityDpi)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        }
    }

    private fun computeCaptureScale(width: Int, height: Int): Float {
        val longestEdge = maxOf(width, height)
        return if (longestEdge > MAX_CAPTURE_EDGE_PX) {
            MAX_CAPTURE_EDGE_PX.toFloat() / longestEdge.toFloat()
        } else {
            1f
        }
    }

    companion object {
        private const val CAPTURE_TIMEOUT_MS = 3_000L
        private const val MAX_CAPTURE_EDGE_PX = 1600
        private const val JPEG_QUALITY = 80
    }
}
