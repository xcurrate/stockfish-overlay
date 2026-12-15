package com.openhands.stockfishoverlay.engine

import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.move.Move
import com.github.bhlangonijr.chesslib.move.MoveList

object PredictionFormatter {

    /** Converts the first [maxPlies] UCI moves of an engine PV into numbered SAN. */
    fun format(fen: String, pv: List<String>, maxPlies: Int = 3): String {
        if (pv.isEmpty() || maxPlies <= 0) return ""
        val moves = pv.take(maxPlies)
        return try {
            val board = Board()
            board.loadFromFen(fen)
            var side = board.sideToMove
            val list = MoveList(fen)
            for (uci in moves) {
                val move = Move(uci, side)
                if (!board.legalMoves().contains(move) || !board.doMove(move)) {
                    return moves.joinToString(" ")
                }
                list.add(move)
                side = if (side == Side.WHITE) Side.BLACK else Side.WHITE
            }
            list.toSanWithMoveNumbers().trim()
        } catch (_: Throwable) {
            moves.joinToString(" ")
        }
    }
}
