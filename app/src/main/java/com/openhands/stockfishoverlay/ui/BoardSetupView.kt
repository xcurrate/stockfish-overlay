package com.openhands.stockfishoverlay.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.openhands.stockfishoverlay.scan.FenBuilder
import kotlin.math.min

/**
 * Shows the warped board image with an editable 8x8 overlay. The captured image is
 * only a reference; [squares] is the source of truth used to build the FEN.
 */
class BoardSetupView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var onChanged: (() -> Unit)? = null

    private var bitmap: Bitmap? = null
    private val squares = arrayOfNulls<Char>(64)
    private val uncertain = BooleanArray(64)
    private val boardRect = RectF()
    private val cellRectValue = RectF()
    private var cellSize = 0f
    private var selected: Int? = null
    private var currentPiece: Char? = null
    private var eraseMode = false
    private var rotated = false

    private data class Snapshot(val squares: Array<Char?>, val uncertain: BooleanArray)

    private val undoStack = ArrayDeque<Snapshot>()
    private val redoStack = ArrayDeque<Snapshot>()
    private var suppressHistory = false

    companion object {
        private const val MAX_HISTORY = 100
    }

    private val emptyBoardColor = Color.parseColor("#FFF5F5F5")
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = Color.parseColor("#66000000")
    }
    private val selectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#66FFEB3B")
    }
    private val whiteFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val whiteStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = Color.BLACK
    }
    private val blackFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.FILL
        color = Color.BLACK
    }
    private val blackStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = Color.WHITE
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = Color.parseColor("#FF2E7D32")
    }
    private val uncertainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5f)
        color = Color.parseColor("#FFFF9800")
    }

    init {
        isClickable = true
    }

    fun setBitmap(value: Bitmap) {
        bitmap = value
        invalidate()
    }

    fun setInitialPosition() {
        recordHistory()
        FenBuilder.initialPosition().copyInto(squares)
        uncertain.fill(false)
        selected = null
        invalidate()
        onChanged?.invoke()
    }

    fun clearBoard() {
        recordHistory()
        squares.fill(null)
        uncertain.fill(false)
        selected = null
        invalidate()
        onChanged?.invoke()
    }

    fun setSquares(newSquares: Array<Char?>, newUncertain: BooleanArray? = null) {
        require(newSquares.size == 64) { "Expected 64 squares" }
        recordHistory()
        newSquares.copyInto(squares)
        if (newUncertain != null && newUncertain.size == 64) {
            newUncertain.copyInto(uncertain)
        } else {
            uncertain.fill(false)
        }
        selected = null
        invalidate()
        onChanged?.invoke()
    }

    fun setCurrentPiece(piece: Char?) {
        currentPiece = piece
        eraseMode = false
    }

    fun setEraseMode() {
        currentPiece = null
        eraseMode = true
    }

    fun toggleRotation() {
        rotated = !rotated
        selected = null
        invalidate()
    }

    fun isRotated(): Boolean = rotated

    fun getSquares(): Array<Char?> = squares.copyOf()

    fun canUndo(): Boolean = undoStack.isNotEmpty()

    fun canRedo(): Boolean = redoStack.isNotEmpty()

    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        val current = Snapshot(squares.copyOf(), uncertain.copyOf())
        val target = undoStack.removeLast()
        redoStack.addLast(current)
        while (redoStack.size > MAX_HISTORY) redoStack.removeFirst()
        restoreSnapshot(target)
        return true
    }

    fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        val current = Snapshot(squares.copyOf(), uncertain.copyOf())
        val target = redoStack.removeLast()
        undoStack.addLast(current)
        while (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        restoreSnapshot(target)
        return true
    }

    private fun recordHistory() {
        if (suppressHistory) return
        undoStack.addLast(Snapshot(squares.copyOf(), uncertain.copyOf()))
        while (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        redoStack.clear()
    }

    private fun restoreSnapshot(snapshot: Snapshot) {
        suppressHistory = true
        snapshot.squares.copyInto(squares)
        snapshot.uncertain.copyInto(uncertain)
        selected = null
        suppressHistory = false
        invalidate()
        onChanged?.invoke()
    }

    fun selectedCell(): Int? = selected

    fun setPieceAt(cell: Int, piece: Char?) {
        if (cell !in 0..63) return
        recordHistory()
        squares[cell] = piece
        uncertain[cell] = false
        selected = cell
        invalidate()
        onChanged?.invoke()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, width)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val side = min(w, h).toFloat()
        val left = (w - side) / 2f
        val top = (h - side) / 2f
        boardRect.set(left, top, left + side, top + side)
        cellSize = side / 8f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap
        if (bmp != null) {
            canvas.save()
            if (rotated) canvas.rotate(180f, boardRect.centerX(), boardRect.centerY())
            canvas.drawBitmap(bmp, null, boardRect, bitmapPaint)
            canvas.restore()
        } else {
            canvas.drawColor(emptyBoardColor)
        }

        for (i in 0..8) {
            val x = boardRect.left + i * cellSize
            val y = boardRect.top + i * cellSize
            canvas.drawLine(x, boardRect.top, x, boardRect.bottom, gridPaint)
            canvas.drawLine(boardRect.left, y, boardRect.right, y, gridPaint)
        }

        selected?.let { cell ->
            canvas.drawRect(cellRect(cell), selectPaint)
        }

        val textSize = cellSize * 0.72f
        whiteFill.textSize = textSize
        whiteStroke.textSize = textSize
        blackFill.textSize = textSize
        blackStroke.textSize = textSize
        for (index in 0 until 64) {
            val piece = squares[index] ?: continue
            val rect = cellRect(index)
            val cx = rect.centerX()
            val cy = rect.centerY() - (whiteFill.ascent() + whiteFill.descent()) / 2f
            val glyph = glyphFor(piece)
            if (piece.isUpperCase()) {
                canvas.drawText(glyph, cx, cy, whiteFill)
                canvas.drawText(glyph, cx, cy, whiteStroke)
            } else {
                canvas.drawText(glyph, cx, cy, blackFill)
                canvas.drawText(glyph, cx, cy, blackStroke)
            }
        }

        val inset = dp(2f)
        for (index in 0 until 64) {
            if (!uncertain[index]) continue
            val rect = cellRect(index)
            canvas.drawRect(
                rect.left + inset,
                rect.top + inset,
                rect.right - inset,
                rect.bottom - inset,
                uncertainPaint,
            )
        }

        canvas.drawRect(boardRect, borderPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> return true
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                val cell = cellAt(event.x, event.y)
                if (cell != null) {
                    selected = cell
                    if (eraseMode || currentPiece != null || uncertain[cell]) recordHistory()
                    uncertain[cell] = false
                    if (eraseMode) {
                        squares[cell] = null
                        onChanged?.invoke()
                    } else {
                        currentPiece?.let {
                            squares[cell] = it
                            onChanged?.invoke()
                        }
                    }
                    invalidate()
                }
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return false
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun cellRect(cell: Int): RectF {
        var rank = cell / 8
        var file = cell % 8
        if (rotated) {
            rank = 7 - rank
            file = 7 - file
        }
        val left = boardRect.left + file * cellSize
        val top = boardRect.top + rank * cellSize
        cellRectValue.set(left, top, left + cellSize, top + cellSize)
        return cellRectValue
    }

    private fun cellAt(x: Float, y: Float): Int? {
        if (!boardRect.contains(x, y) || cellSize <= 0f) return null
        var file = ((x - boardRect.left) / cellSize).toInt().coerceIn(0, 7)
        var rank = ((y - boardRect.top) / cellSize).toInt().coerceIn(0, 7)
        if (rotated) {
            file = 7 - file
            rank = 7 - rank
        }
        return rank * 8 + file
    }

    private fun glyphFor(piece: Char): String = when (piece) {
        'K' -> "\u2654"
        'Q' -> "\u2655"
        'R' -> "\u2656"
        'B' -> "\u2657"
        'N' -> "\u2658"
        'P' -> "\u2659"
        'k' -> "\u265A"
        'q' -> "\u265B"
        'r' -> "\u265C"
        'b' -> "\u265D"
        'n' -> "\u265E"
        'p' -> "\u265F"
        else -> ""
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
