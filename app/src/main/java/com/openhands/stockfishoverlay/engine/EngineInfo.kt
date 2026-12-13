package com.openhands.stockfishoverlay.engine

import java.util.Locale

/**
 * One parsed UCI `info ... pv ...` line.
 *
 * Scores are kept from the engine's point of view (side to move). Use [scoreText]
 * with the board's side to move to render a White-relative score.
 */
data class EngineInfo(
    val depth: Int,
    val seldepth: Int,
    val multipv: Int,
    val scoreCp: Int?,
    val scoreMate: Int?,
    val nodes: Long,
    val nps: Long,
    val timeMs: Long,
    val pv: List<String>,
) {
    fun scoreText(whiteToMove: Boolean): String {
        val sign = if (whiteToMove) 1 else -1
        return when {
            scoreMate != null -> {
                val m = scoreMate * sign
                if (m > 0) "M$m" else "-M${-m}"
            }
            scoreCp != null -> String.format(Locale.US, "%+.2f", scoreCp * sign / 100.0)
            else -> "?"
        }
    }

    fun pvText(maxMoves: Int = 8): String =
        pv.take(maxMoves).joinToString(" ")

    companion object {
        fun parse(line: String): EngineInfo {
            var depth = 0
            var seldepth = 0
            var multipv = 1
            var cp: Int? = null
            var mate: Int? = null
            var nodes = 0L
            var nps = 0L
            var time = 0L
            val pv = ArrayList<String>()

            val tokens = line.split(' ')
            var i = 0
            while (i < tokens.size) {
                when (tokens[i]) {
                    "depth" -> depth = tokens.getOrNull(++i)?.toIntOrNull() ?: depth
                    "seldepth" -> seldepth = tokens.getOrNull(++i)?.toIntOrNull() ?: seldepth
                    "multipv" -> multipv = tokens.getOrNull(++i)?.toIntOrNull() ?: multipv
                    "nodes" -> nodes = tokens.getOrNull(++i)?.toLongOrNull() ?: nodes
                    "nps" -> nps = tokens.getOrNull(++i)?.toLongOrNull() ?: nps
                    "time" -> time = tokens.getOrNull(++i)?.toLongOrNull() ?: time
                    "score" -> {
                        val kind = tokens.getOrNull(++i)
                        val value = tokens.getOrNull(++i)?.toIntOrNull()
                        when (kind) {
                            "cp" -> cp = value
                            "mate" -> mate = value
                        }
                    }
                    "pv" -> {
                        i++
                        while (i < tokens.size) {
                            pv.add(tokens[i])
                            i++
                        }
                        i--
                    }
                }
                i++
            }
            return EngineInfo(depth, seldepth, multipv, cp, mate, nodes, nps, time, pv)
        }
    }
}
