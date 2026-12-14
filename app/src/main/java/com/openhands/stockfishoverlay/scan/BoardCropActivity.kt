package com.openhands.stockfishoverlay.scan

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Bundle
import android.widget.Button
import android.widget.Toast
import com.openhands.stockfishoverlay.FloatingWindowService
import com.openhands.stockfishoverlay.R
import com.openhands.stockfishoverlay.ui.CropOverlayView
import java.io.File
import java.io.FileOutputStream

/** Lets the user mark the four board corners and warps the selection to a square. */
class BoardCropActivity : Activity() {

    companion object {
        const val EXTRA_IMAGE_PATH = "image_path"
        private const val WARP_SIZE = 1024
        private const val MAX_SOURCE_DIMENSION = 2048
    }

    private lateinit var cropView: CropOverlayView
    private var source: Bitmap? = null
    private var resultSent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_board_crop)

        cropView = findViewById(R.id.cropView)
        val path = intent.getStringExtra(EXTRA_IMAGE_PATH)
        val bitmap = path?.let { decode(it) }
        if (bitmap == null) {
            Toast.makeText(this, R.string.scan_capture_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        source = bitmap
        cropView.setBitmap(bitmap)

        findViewById<Button>(R.id.btnCancel).setOnClickListener { cancelScan() }
        findViewById<Button>(R.id.btnNext).setOnClickListener { warpAndContinue() }
    }

    private fun decode(path: String): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        while (largest / sample > MAX_SOURCE_DIMENSION) sample *= 2

        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(path, options)
    }

    private fun warpAndContinue() {
        val bitmap = source ?: return
        val corners = cropView.getBitmapCorners()
        if (corners == null) {
            Toast.makeText(this, R.string.crop_invalid, Toast.LENGTH_SHORT).show()
            return
        }

        val warped = try {
            warp(bitmap, corners)
        } catch (_: Throwable) {
            null
        }
        if (warped == null) {
            Toast.makeText(this, R.string.crop_invalid, Toast.LENGTH_SHORT).show()
            return
        }

        val file = File(cacheDir, "board-${System.currentTimeMillis()}.png")
        val saved = try {
            FileOutputStream(file).use { warped.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (_: Throwable) {
            false
        }
        warped.recycle()
        if (!saved) {
            Toast.makeText(this, R.string.scan_capture_failed, Toast.LENGTH_SHORT).show()
            return
        }

        startActivity(
            Intent(this, PositionEditorActivity::class.java)
                .putExtra(PositionEditorActivity.EXTRA_IMAGE_PATH, file.absolutePath),
        )
    }

    private fun warp(bitmap: Bitmap, source: FloatArray): Bitmap? {
        val size = WARP_SIZE.toFloat()
        val destination = floatArrayOf(0f, 0f, size, 0f, size, size, 0f, size)
        val matrix = Matrix()
        if (!matrix.setPolyToPoly(source, 0, destination, 0, 4)) return null

        val output = Bitmap.createBitmap(WARP_SIZE, WARP_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(
            bitmap,
            matrix,
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
        )
        return output
    }

    private fun cancelScan() {
        if (!resultSent) {
            resultSent = true
            startForegroundService(
                Intent(this, FloatingWindowService::class.java)
                    .setAction(FloatingWindowService.ACTION_SCAN_CANCELLED),
            )
        }
        finish()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        cancelScan()
    }
}
