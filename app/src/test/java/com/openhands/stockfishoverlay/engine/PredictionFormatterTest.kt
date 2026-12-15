package com.openhands.stockfishoverlay.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictionFormatterTest {

    private val startFen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

    @Test
    fun formatsThreePliesInSan() {
        val result = PredictionFormatter.format(
            startFen,
            listOf("e2e4", "e7e5", "g1f3"),
            3,
        )
        assertTrue(result, result.contains("1. e4 e5 2. Nf3"))
    }

    @Test
    fun fallsBackToUciWhenPvIsIllegal() {
        val result = PredictionFormatter.format(startFen, listOf("e2e5"), 3)
        assertEquals("e2e5", result)
    }

    @Test
    fun emptyPvReturnsEmptyText() {
        assertEquals("", PredictionFormatter.format(startFen, emptyList(), 3))
    }
}
