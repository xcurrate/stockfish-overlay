package com.openhands.stockfishoverlay.scan

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper

/** Captures exactly one frame from a [MediaProjection] and stops the projection. */
object ScreenCapture {

    private const val TIMEOUT_MS = 5000L

    fun capture(
        projection: MediaProjection,
        width: Int,
        height: Int,
        densityDpi: Int,
        onResult: (Bitmap?) -> Unit,
    ) {
        val handler = Handler(Looper.getMainLooper())
        var finished = false
        var reader: ImageReader? = null
        var virtualDisplay: VirtualDisplay? = null

        fun cleanup() {
            try {
                virtualDisplay?.release()
            } catch (_: Throwable) {
            }
            try {
                reader?.close()
            } catch (_: Throwable) {
            }
            try {
                projection.stop()
            } catch (_: Throwable) {
            }
            virtualDisplay = null
            reader = null
        }

        fun finish(bitmap: Bitmap?) {
            if (finished) return
            finished = true
            cleanup()
            onResult(bitmap)
        }

        try {
            val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            reader = imageReader
            imageReader.setOnImageAvailableListener({ r ->
                val image = try {
                    r.acquireLatestImage()
                } catch (_: Throwable) {
                    null
                }
                if (image == null) return@setOnImageAvailableListener
                val bitmap = try {
                    imageToBitmap(image, width, height)
                } catch (_: Throwable) {
                    null
                } finally {
                    image.close()
                }
                finish(bitmap)
            }, handler)

            virtualDisplay = projection.createVirtualDisplay(
                "stockfish-scan",
                width,
                height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.surface,
                null,
                handler,
            )

            handler.postDelayed({ finish(null) }, TIMEOUT_MS)
        } catch (_: Throwable) {
            finish(null)
        }
    }

    internal fun imageToBitmap(image: Image, width: Int, height: Int): Bitmap {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * width
        val paddedWidth = width + rowPadding / pixelStride

        val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(plane.buffer)
        if (paddedWidth == width) return padded

        val cropped = Bitmap.createBitmap(padded, 0, 0, width, height)
        padded.recycle()
        return cropped
    }
}
