package com.openhands.stockfishoverlay.scan

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler

/**
 * Keeps a MediaProjection alive so the overlay can grab a fresh frame for each
 * "quick scan" without asking the user for screen-capture consent every time.
 */
class ScreenCaptureSession(
    private val projection: MediaProjection,
    private val width: Int,
    private val height: Int,
    densityDpi: Int,
    private val handler: Handler,
) : AutoCloseable {

    private val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
    private val display: VirtualDisplay = projection.createVirtualDisplay(
        "stockfish-live-scan",
        width,
        height,
        densityDpi,
        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
        reader.surface,
        null,
        handler,
    )

    private var pending: ((Bitmap?) -> Unit)? = null
    private var timeout: Runnable? = null
    private var closed = false

    init {
        reader.setOnImageAvailableListener({ r ->
            val callback = pending ?: return@setOnImageAvailableListener
            val image = try {
                r.acquireLatestImage()
            } catch (_: Throwable) {
                null
            } ?: return@setOnImageAvailableListener
            deliver(image, callback)
        }, handler)
    }

    fun discardPending() {
        while (true) {
            val image = try {
                reader.acquireLatestImage()
            } catch (_: Throwable) {
                null
            } ?: break
            image.close()
        }
    }

    fun capture(onResult: (Bitmap?) -> Unit) {
        if (closed) {
            onResult(null)
            return
        }
        if (pending != null) {
            onResult(null)
            return
        }
        pending = onResult
        val timeoutRunnable = Runnable {
            val callback = pending ?: return@Runnable
            pending = null
            timeout = null
            callback(null)
        }
        timeout = timeoutRunnable
        handler.postDelayed(timeoutRunnable, CAPTURE_TIMEOUT_MS)

        // A frame may already be waiting; otherwise the listener delivers the next
        // frame produced after the overlay is hidden.
        val image = try {
            reader.acquireLatestImage()
        } catch (_: Throwable) {
            null
        }
        if (image != null) {
            pending = null
            handler.removeCallbacks(timeoutRunnable)
            timeout = null
            deliver(image, onResult)
        }
    }

    private fun deliver(image: android.media.Image, callback: (Bitmap?) -> Unit) {
        val bitmap = try {
            ScreenCapture.imageToBitmap(image, width, height)
        } catch (_: Throwable) {
            null
        } finally {
            image.close()
        }
        callback(bitmap)
    }

    override fun close() {
        if (closed) return
        closed = true
        timeout?.let { handler.removeCallbacks(it) }
        timeout = null
        pending = null
        try {
            reader.close()
        } catch (_: Throwable) {
        }
        try {
            display.release()
        } catch (_: Throwable) {
        }
        try {
            projection.stop()
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val CAPTURE_TIMEOUT_MS = 5000L
    }
}
