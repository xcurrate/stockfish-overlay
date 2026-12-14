package com.openhands.stockfishoverlay.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint

/** Warps a four-corner selection of a screenshot into a square board image. */
object BoardWarp {

    const val DEFAULT_SIZE = 1024

    fun warp(bitmap: Bitmap, source: FloatArray, size: Int = DEFAULT_SIZE): Bitmap? {
        if (source.size != 8) return null
        val side = size.toFloat()
        val destination = floatArrayOf(0f, 0f, side, 0f, side, side, 0f, side)
        val matrix = Matrix()
        if (!matrix.setPolyToPoly(source, 0, destination, 0, 4)) return null

        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(
            bitmap,
            matrix,
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
        )
        return output
    }
}
