package com.openhands.stockfishoverlay.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.openhands.stockfishoverlay.R
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/** Shows a screenshot and lets the user drag four corners around the chess board. */
class CropOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var bitmap: Bitmap? = null
    private val corners = Array(4) { PointF() }
    private var dragIndex = -1
    private var initialized = false

    private val boardRect = RectF()
    private val dimPath = Path()
    private val quadPath = Path()

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dimPaint = Paint().apply { color = Color.parseColor("#66000000") }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = Color.parseColor("#FF00C853")
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val handleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = Color.parseColor("#FF2E7D32")
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = dp(12f)
        textAlign = Paint.Align.CENTER
        setShadowLayer(dp(2f), 0f, dp(1f), Color.BLACK)
    }
    private val hintText = context.getString(R.string.crop_hint)

    init {
        isClickable = true
    }

    fun setBitmap(value: Bitmap) {
        bitmap = value
        initialized = false
        updateBoardRect()
        resetCorners()
        invalidate()
    }

    /** Returns TL, TR, BR, BL in bitmap pixel coordinates, or null when not ready. */
    fun getBitmapCorners(): FloatArray? {
        val bmp = bitmap ?: return null
        val scale = fitScale(bmp)
        if (scale <= 0f) return null
        val ordered = orderCorners(corners)
        val result = FloatArray(8)
        for (i in 0 until 4) {
            result[i * 2] = ((ordered[i].x - boardRect.left) / scale).coerceIn(0f, bmp.width.toFloat())
            result[i * 2 + 1] = ((ordered[i].y - boardRect.top) / scale).coerceIn(0f, bmp.height.toFloat())
        }
        return result
    }

    private fun fitScale(bmp: Bitmap): Float {
        if (width == 0 || height == 0) return 0f
        return min(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
    }

    private fun updateBoardRect() {
        val bmp = bitmap ?: return
        val scale = fitScale(bmp)
        if (scale <= 0f) return
        val w = bmp.width * scale
        val h = bmp.height * scale
        val left = (width - w) / 2f
        val top = (height - h) / 2f
        boardRect.set(left, top, left + w, top + h)
    }

    private fun resetCorners() {
        if (bitmap == null) return
        updateBoardRect()
        if (boardRect.width() <= 0f || boardRect.height() <= 0f) return
        val inset = min(boardRect.width(), boardRect.height()) * 0.08f
        val left = boardRect.left + inset
        val top = boardRect.top + inset
        val right = boardRect.right - inset
        val bottom = boardRect.bottom - inset
        val side = min(right - left, bottom - top)
        val cx = (left + right) / 2f
        val cy = (top + bottom) / 2f
        corners[0].set(cx - side / 2f, cy - side / 2f)
        corners[1].set(cx + side / 2f, cy - side / 2f)
        corners[2].set(cx + side / 2f, cy + side / 2f)
        corners[3].set(cx - side / 2f, cy + side / 2f)
        initialized = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (bitmap != null) resetCorners()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap ?: return
        if (!initialized) resetCorners()
        canvas.drawBitmap(bmp, null, boardRect, bitmapPaint)

        dimPath.reset()
        dimPath.fillType = Path.FillType.EVEN_ODD
        dimPath.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        addQuad(dimPath)
        canvas.drawPath(dimPath, dimPaint)

        quadPath.reset()
        addQuad(quadPath)
        canvas.drawPath(quadPath, linePaint)

        for (i in 0 until 4) {
            val point = corners[i]
            canvas.drawCircle(point.x, point.y, dp(10f), handlePaint)
            canvas.drawCircle(point.x, point.y, dp(10f), handleStroke)
        }

        canvas.drawText(hintText, width / 2f, boardRect.top + dp(22f), hintPaint)
    }

    private fun addQuad(path: Path) {
        path.moveTo(corners[0].x, corners[0].y)
        path.lineTo(corners[1].x, corners[1].y)
        path.lineTo(corners[2].x, corners[2].y)
        path.lineTo(corners[3].x, corners[3].y)
        path.close()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragIndex = nearestCorner(event.x, event.y)
                if (dragIndex < 0) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragIndex < 0) return false
                val x = event.x.coerceIn(boardRect.left, boardRect.right)
                val y = event.y.coerceIn(boardRect.top, boardRect.bottom)
                corners[dragIndex].set(x, y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragIndex < 0) return false
                dragIndex = -1
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
        }
        return false
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun nearestCorner(x: Float, y: Float): Int {
        var best = -1
        var bestDistance = dp(32f)
        for (i in 0 until 4) {
            val distance = hypot(x - corners[i].x, y - corners[i].y)
            if (distance < bestDistance) {
                bestDistance = distance
                best = i
            }
        }
        return best
    }

    /** Orders the quad clockwise starting near the top-left. */
    private fun orderCorners(points: Array<PointF>): Array<PointF> {
        val cx = points.sumOf { it.x.toDouble() }.toFloat() / points.size
        val cy = points.sumOf { it.y.toDouble() }.toFloat() / points.size
        val sorted = points.sortedBy { atan2((it.y - cy).toDouble(), (it.x - cx).toDouble()) }
        val start = sorted.indices.minByOrNull { sorted[it].x + sorted[it].y } ?: 0
        return Array(4) { sorted[(start + it) % 4] }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
