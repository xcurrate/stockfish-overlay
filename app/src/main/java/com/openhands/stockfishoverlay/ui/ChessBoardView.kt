package com.openhands.stockfishoverlay.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.File
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.PieceType
import com.github.bhlangonijr.chesslib.Rank
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.move.Move
import com.openhands.stockfishoverlay.engine.UciMoveResolver
import kotlin.math.sqrt

/**
 * Draws a chess board from a chesslib [Board] and lets the user move pieces by tapping.
 * Only legal moves (as computed by chesslib) are accepted. Promotions default to a queen.
 */
class ChessBoardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    companion object {
        const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
    }

    var onPositionChanged: ((Board) -> Unit)? = null

    var board: Board = Board()
        private set

    var flipped: Boolean = false
        private set

    private var selected: Square? = null
    private var targets: List<Move> = emptyList()
    private var lastMove: Move? = null
    private var bestFrom: Square? = null
    private var bestTo: Square? = null
    private var predictionArrows: List<Pair<Square, Square>> = emptyList()

    private val squarePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pieceFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val pieceStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
    }
    private val coordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val bestArrowColor = Color.parseColor("#CC00C853")
    private val arrowLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = bestArrowColor
    }
    private val arrowHead = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = bestArrowColor
    }

    private val predictionColors = intArrayOf(
        Color.parseColor("#E500C853"),
        Color.parseColor("#E5FF9800"),
        Color.parseColor("#E52196F3"),
    )

    private val lightColor = Color.parseColor("#E8D5B0")
    private val darkColor = Color.parseColor("#8C6A45")
    private val selectionColor = Color.parseColor("#80FFEB3B")
    private val targetColor = Color.parseColor("#5500E676")
    private val lastMoveColor = Color.parseColor("#5581D4FA")
    private val whitePiece = Color.parseColor("#FFFFFF")
    private val blackPiece = Color.parseColor("#111111")
    private val whitePieceOutline = Color.parseColor("#222222")
    private val blackPieceOutline = Color.parseColor("#E6E6E6")

    init {
        board.loadFromFen(START_FEN)
    }

    fun currentFen(): String = board.getFen()

    fun whiteToMove(): Boolean = board.getSideToMove() == Side.WHITE

    fun setFen(fen: String): Boolean {
        try {
            board.loadFromFen(fen.trim())
            clearSelection()
            lastMove = null
            clearBestMove()
        } catch (_: Throwable) {
            return false
        }
        try {
            onPositionChanged?.invoke(board)
        } catch (_: Throwable) {
            // Analysis failures must not make a valid FEN look invalid.
        }
        return true
    }

    fun reset() {
        board.loadFromFen(START_FEN)
        clearSelection()
        lastMove = null
        clearBestMove()
        onPositionChanged?.invoke(board)
    }

    fun flip() {
        flipped = !flipped
        invalidate()
    }

    fun setBestMove(from: Square, to: Square) {
        predictionArrows = emptyList()
        bestFrom = from
        bestTo = to
        invalidate()
    }

    fun setPredictionArrows(arrows: List<Pair<Square, Square>>) {
        predictionArrows = arrows.take(3)
        bestFrom = null
        bestTo = null
        invalidate()
    }

    fun hasPredictionArrows(): Boolean = predictionArrows.isNotEmpty()

    fun firstPredictionArrow(): Pair<Square, Square>? = predictionArrows.firstOrNull()

    fun clearPredictionArrows() {
        predictionArrows = emptyList()
        invalidate()
    }

    fun clearBestMove() {
        bestFrom = null
        bestTo = null
        predictionArrows = emptyList()
        invalidate()
    }

    fun playUci(uci: String): Boolean {
        val move = UciMoveResolver.resolve(board, uci) ?: return false
        return performMove(move)
    }

    fun undo() {
        if (board.undoMove() != null) {
            clearSelection()
            lastMove = null
            clearBestMove()
            onPositionChanged?.invoke(board)
        }
    }

    private fun clearSelection() {
        selected = null
        targets = emptyList()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = when (MeasureSpec.getMode(widthMeasureSpec)) {
            MeasureSpec.UNSPECIFIED -> (resources.displayMetrics.density * 280).toInt()
            else -> MeasureSpec.getSize(widthMeasureSpec)
        }
        setMeasuredDimension(width, width)
    }

    override fun onDraw(canvas: Canvas) {
        if (width == 0) return
        val size = minOf(width, height).toFloat()
        val originX = (width - size) / 2f
        val originY = (height - size) / 2f
        val cell = size / 8f

        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val square = squareForCell(col, row)
                val light = isLight(square)
                squarePaint.color = if (light) lightColor else darkColor
                val left = originX + col * cell
                val top = originY + row * cell
                canvas.drawRect(left, top, left + cell, top + cell, squarePaint)

                val highlight = when {
                    selected == square -> selectionColor
                    targets.any { it.to == square } -> targetColor
                    lastMove?.from == square || lastMove?.to == square -> lastMoveColor
                    else -> 0
                }
                if (highlight != 0) {
                    highlightPaint.color = highlight
                    canvas.drawRect(left, top, left + cell, top + cell, highlightPaint)
                }
            }
        }

        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val square = squareForCell(col, row)
                val piece = board.getPiece(square)
                if (piece == Piece.NONE) continue
                val cx = originX + col * cell + cell / 2f
                val cy = originY + row * cell + cell / 2f
                val textSize = cell * 0.74f
                pieceFill.textSize = textSize
                pieceStroke.textSize = textSize
                pieceStroke.strokeWidth = cell * 0.045f
                val baseline = cy - (pieceFill.ascent() + pieceFill.descent()) / 2f
                val isWhite = piece.getPieceSide() == Side.WHITE
                pieceFill.color = if (isWhite) whitePiece else blackPiece
                pieceStroke.color = if (isWhite) whitePieceOutline else blackPieceOutline
                val glyph = glyphFor(piece)
                canvas.drawText(glyph, cx, baseline, pieceStroke)
                canvas.drawText(glyph, cx, baseline, pieceFill)
            }
        }

        drawCoordinates(canvas, originX, originY, cell)
        drawBestMoveArrow(canvas, originX, originY, cell)
        drawPredictionArrows(canvas, originX, originY, cell)
    }

    private fun drawBestMoveArrow(canvas: Canvas, originX: Float, originY: Float, cell: Float) {
        val from = bestFrom ?: return
        val to = bestTo ?: return
        drawArrow(canvas, from, to, bestArrowColor, originX, originY, cell, 0.13f)
    }

    private fun drawPredictionArrows(canvas: Canvas, originX: Float, originY: Float, cell: Float) {
        // Draw the last move first so the next move stays readable on top.
        for (i in predictionArrows.indices.reversed()) {
            val (from, to) = predictionArrows[i]
            drawArrow(
                canvas,
                from,
                to,
                predictionColors[i % predictionColors.size],
                originX,
                originY,
                cell,
                if (i == 0) 0.13f else 0.10f,
            )
        }
    }

    private fun drawArrow(
        canvas: Canvas,
        from: Square,
        to: Square,
        color: Int,
        originX: Float,
        originY: Float,
        cell: Float,
        strokeFactor: Float,
    ) {
        val (fromCol, fromRow) = cellForSquare(from)
        val (toCol, toRow) = cellForSquare(to)
        val startX = originX + fromCol * cell + cell / 2f
        val startY = originY + fromRow * cell + cell / 2f
        val endX = originX + toCol * cell + cell / 2f
        val endY = originY + toRow * cell + cell / 2f

        val dx = endX - startX
        val dy = endY - startY
        val length = sqrt(dx * dx + dy * dy)
        if (length < 1f) return
        val ux = dx / length
        val uy = dy / length

        val headLength = cell * 0.40f
        val headHalfWidth = cell * 0.26f
        val shaftStartX = startX + ux * cell * 0.16f
        val shaftStartY = startY + uy * cell * 0.16f
        val baseX = endX - ux * headLength
        val baseY = endY - uy * headLength

        arrowLine.color = color
        arrowLine.strokeWidth = cell * strokeFactor
        canvas.drawLine(shaftStartX, shaftStartY, baseX, baseY, arrowLine)

        arrowHead.color = color
        val perpX = -uy
        val perpY = ux
        val head = Path()
        head.moveTo(endX, endY)
        head.lineTo(baseX + perpX * headHalfWidth, baseY + perpY * headHalfWidth)
        head.lineTo(baseX - perpX * headHalfWidth, baseY - perpY * headHalfWidth)
        head.close()
        canvas.drawPath(head, arrowHead)
    }

    private fun drawCoordinates(canvas: Canvas, originX: Float, originY: Float, cell: Float) {
        coordPaint.textSize = cell * 0.16f
        for (col in 0 until 8) {
            val square = squareForCell(col, 7)
            coordPaint.color = if (isLight(square)) darkColor else lightColor
            canvas.drawText(
                fileIndex(square).plus('a'.code).toChar().toString(),
                originX + col * cell + cell / 2f,
                originY + 8 * cell - cell * 0.08f,
                coordPaint,
            )
        }
        for (row in 0 until 8) {
            val square = squareForCell(0, row)
            coordPaint.color = if (isLight(square)) darkColor else lightColor
            canvas.drawText(
                (rankIndex(square) + 1).toString(),
                originX + cell * 0.12f,
                originY + row * cell + cell * 0.22f,
                coordPaint,
            )
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return true
        val square = squareAt(event.x, event.y) ?: return true
        performClick()
        val current = selected

        if (current != null) {
            val candidates = targets.filter { it.to == square }
            val candidate = candidates.firstOrNull {
                it.getPromotion() == Piece.WHITE_QUEEN || it.getPromotion() == Piece.BLACK_QUEEN
            } ?: candidates.firstOrNull()
            if (candidate != null) {
                performMove(candidate)
                return true
            }
        }

        val piece = board.getPiece(square)
        if (piece != Piece.NONE && piece.getPieceSide() == board.getSideToMove()) {
            selected = square
            targets = board.legalMoves().filter { it.from == square }
        } else {
            clearSelection()
        }
        invalidate()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun performMove(move: Move): Boolean {
        if (!board.doMove(move)) return false
        lastMove = move
        clearSelection()
        clearBestMove()
        onPositionChanged?.invoke(board)
        return true
    }

    private fun squareAt(x: Float, y: Float): Square? {
        val size = minOf(width, height).toFloat()
        val originX = (width - size) / 2f
        val originY = (height - size) / 2f
        val localX = x - originX
        val localY = y - originY
        if (localX < 0 || localY < 0 || localX >= size || localY >= size) return null
        val cell = size / 8f
        val col = (localX / cell).toInt().coerceIn(0, 7)
        val row = (localY / cell).toInt().coerceIn(0, 7)
        return squareForCell(col, row)
    }

    private fun squareForCell(col: Int, row: Int): Square {
        val rankIndex = if (flipped) row else 7 - row
        val fileIndex = if (flipped) 7 - col else col
        return Square.encode(Rank.values()[rankIndex], File.values()[fileIndex])
    }

    private fun cellForSquare(square: Square): Pair<Int, Int> {
        val rank = rankIndex(square)
        val file = fileIndex(square)
        return if (flipped) Pair(7 - file, rank) else Pair(file, 7 - rank)
    }

    private fun rankIndex(square: Square): Int = square.getRank().ordinal

    private fun fileIndex(square: Square): Int = square.getFile().ordinal

    private fun isLight(square: Square): Boolean = (rankIndex(square) + fileIndex(square)) % 2 == 1

    private fun glyphFor(piece: Piece): String = when (piece.getPieceType()) {
        PieceType.KING -> "\u265A"
        PieceType.QUEEN -> "\u265B"
        PieceType.ROOK -> "\u265C"
        PieceType.BISHOP -> "\u265D"
        PieceType.KNIGHT -> "\u265E"
        PieceType.PAWN -> "\u265F"
        else -> ""
    }
}
