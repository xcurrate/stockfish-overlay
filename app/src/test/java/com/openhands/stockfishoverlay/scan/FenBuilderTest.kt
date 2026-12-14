package com.openhands.stockfishoverlay.scan

import com.github.bhlangonijr.chesslib.Board
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FenBuilderTest {

    @Test
    fun initialPositionFen() {
        val squares = FenBuilder.initialPosition()
        assertEquals(
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
            FenBuilder.toFen(squares, true, "KQkq", "-"),
        )
    }

    @Test
    fun emptyPositionFen() {
        assertEquals(
            "8/8/8/8/8/8/8/8 w - - 0 1",
            FenBuilder.toFen(FenBuilder.emptyPosition(), true, "", "-"),
        )
    }

    @Test
    fun piecePlacementFen() {
        val squares = FenBuilder.emptyPosition()
        squares[0] = 'r'
        squares[4] = 'k'
        squares[7] = 'r'
        squares[56] = 'R'
        squares[59] = 'Q'
        squares[60] = 'K'
        squares[63] = 'R'
        assertEquals(
            "r3k2r/8/8/8/8/8/8/R2QK2R b KQkq - 0 1",
            FenBuilder.toFen(squares, false, "KQkq", "-"),
        )
    }

    @Test
    fun castlingRightsAreSanitized() {
        val squares = FenBuilder.emptyPosition()
        squares[60] = 'K'
        squares[4] = 'k'
        assertEquals(
            "4k3/8/8/8/8/8/8/4K3 w - - 0 1",
            FenBuilder.toFen(squares, true, "KQkq", "-"),
        )
    }

    @Test
    fun enPassantIsNormalized() {
        assertEquals(
            "8/8/8/8/8/8/8/8 w - e3 0 1",
            FenBuilder.toFen(FenBuilder.emptyPosition(), true, "", "E3"),
        )
    }

    @Test
    fun validationRejectsMissingKing() {
        assertNotNull(FenBuilder.validate(FenBuilder.emptyPosition(), "", "-"))
    }

    @Test
    fun validationRejectsPawnOnFirstRank() {
        val squares = FenBuilder.emptyPosition()
        squares[60] = 'K'
        squares[4] = 'k'
        squares[56] = 'P'
        assertNotNull(FenBuilder.validate(squares, "", "-"))
    }

    @Test
    fun validationRejectsAdjacentKings() {
        val squares = FenBuilder.emptyPosition()
        squares[60] = 'K'
        squares[52] = 'k'
        assertNotNull(FenBuilder.validate(squares, "", "-"))
    }

    @Test
    fun validationAcceptsInitialPosition() {
        assertNull(FenBuilder.validate(FenBuilder.initialPosition(), "KQkq", "-"))
    }

    @Test
    fun validationAcceptsBlankEnPassant() {
        assertNull(FenBuilder.validate(FenBuilder.initialPosition(), "KQkq", ""))
    }

    @Test
    fun validationAcceptsDashCastling() {
        assertNull(FenBuilder.validate(FenBuilder.initialPosition(), "-", "-"))
    }

    @Test
    fun userFenLoads() {
        Board().loadFromFen("r2q1r2/3kp3/1p1pP1Qp/pP6/Pb2n3/4B3/5PPP/2R2RK1 b - - 0 24")
    }
}
