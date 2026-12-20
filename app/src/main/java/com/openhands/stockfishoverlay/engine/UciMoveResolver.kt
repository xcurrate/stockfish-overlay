package com.openhands.stockfishoverlay.engine

import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.move.Move
import java.util.Locale

object UciMoveResolver {

    fun resolve(board: Board, uci: String): Move? {
        if (uci.length < 4) return null
        val from = square(uci.substring(0, 2)) ?: return null
        val to = square(uci.substring(2, 4)) ?: return null
        val candidates = board.legalMoves().filter { it.from == from && it.to == to }
        if (candidates.isEmpty()) return null

        val requested = if (uci.length >= 5) promotionFor(board, uci[4]) else Piece.NONE
        val queen = if (board.getSideToMove() == Side.WHITE) Piece.WHITE_QUEEN else Piece.BLACK_QUEEN
        return candidates.firstOrNull { requested != Piece.NONE && it.getPromotion() == requested }
            ?: candidates.firstOrNull { it.getPromotion() == queen }
            ?: candidates.first()
    }

    private fun square(name: String): Square? = try {
        Square.valueOf(name.uppercase(Locale.US))
    } catch (_: Throwable) {
        null
    }

    private fun promotionFor(board: Board, letter: Char): Piece {
        val white = board.getSideToMove() == Side.WHITE
        return when (letter.lowercaseChar()) {
            'q' -> if (white) Piece.WHITE_QUEEN else Piece.BLACK_QUEEN
            'r' -> if (white) Piece.WHITE_ROOK else Piece.BLACK_ROOK
            'b' -> if (white) Piece.WHITE_BISHOP else Piece.BLACK_BISHOP
            'n' -> if (white) Piece.WHITE_KNIGHT else Piece.BLACK_KNIGHT
            else -> Piece.NONE
        }
    }
}
