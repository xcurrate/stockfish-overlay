package com.openhands.stockfishoverlay.engine

import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.Piece
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class UciMoveResolverTest {

    @Test
    fun resolvesNormalMove() {
        val board = Board()
        val move = UciMoveResolver.resolve(board, "e2e4")
        assertNotNull(move)
        assertEquals("e2e4", move!!.toString().lowercase())
    }

    @Test
    fun rejectsIllegalMove() {
        val board = Board()
        assertNull(UciMoveResolver.resolve(board, "e2e5"))
    }

    @Test
    fun resolvesCastling() {
        val board = Board()
        board.loadFromFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        val move = UciMoveResolver.resolve(board, "e1g1")
        assertNotNull(move)
        assertEquals("e1g1", move!!.toString().lowercase())
    }

    @Test
    fun resolvesEnPassant() {
        val board = Board()
        board.loadFromFen("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1")
        val move = UciMoveResolver.resolve(board, "e5d6")
        assertNotNull(move)
        assertEquals("e5d6", move!!.toString().lowercase())
    }

    @Test
    fun resolvesRequestedPromotion() {
        val board = Board()
        board.loadFromFen("4k3/P7/8/8/8/8/8/4K3 w - - 0 1")
        val move = UciMoveResolver.resolve(board, "a7a8n")
        assertNotNull(move)
        assertEquals(Piece.WHITE_KNIGHT, move!!.getPromotion())
    }

    @Test
    fun defaultsPromotionToQueen() {
        val board = Board()
        board.loadFromFen("4k3/P7/8/8/8/8/8/4K3 w - - 0 1")
        val move = UciMoveResolver.resolve(board, "a7a8")
        assertNotNull(move)
        assertEquals(Piece.WHITE_QUEEN, move!!.getPromotion())
    }
}
