package com.openhands.stockfishoverlay.scan

/**
 * Builds and validates FEN strings from a 64-square board.
 *
 * Squares are indexed 0..63 starting at a8 and ending at h1, matching FEN order.
 * Uppercase letters are white pieces, lowercase are black, null is empty.
 */
object FenBuilder {

    private const val PIECES = "PNBRQKpnbrqk"
    private val enPassantRegex = Regex("[a-h][36]")

    fun initialPosition(): Array<Char?> {
        val squares = arrayOfNulls<Char>(64)
        "rnbqkbnr".forEachIndexed { i, c -> squares[i] = c }
        "pppppppp".forEachIndexed { i, c -> squares[8 + i] = c }
        "PPPPPPPP".forEachIndexed { i, c -> squares[48 + i] = c }
        "RNBQKBNR".forEachIndexed { i, c -> squares[56 + i] = c }
        return squares
    }

    fun emptyPosition(): Array<Char?> = arrayOfNulls(64)

    fun toFen(
        squares: Array<Char?>,
        whiteToMove: Boolean,
        castling: String,
        enPassant: String,
    ): String {
        require(squares.size == 64) { "Expected 64 squares" }

        val placement = StringBuilder()
        for (rank in 0 until 8) {
            var empty = 0
            for (file in 0 until 8) {
                val piece = squares[rank * 8 + file]
                if (piece == null) {
                    empty++
                } else {
                    if (empty > 0) {
                        placement.append(empty)
                        empty = 0
                    }
                    placement.append(piece)
                }
            }
            if (empty > 0) placement.append(empty)
            if (rank < 7) placement.append('/')
        }

        val rights = sanitizeCastling(squares, castling)
        val ep = normalizeEnPassant(enPassant)
        return buildString {
            append(placement)
            append(' ')
            append(if (whiteToMove) 'w' else 'b')
            append(' ')
            append(rights.ifEmpty { "-" })
            append(' ')
            append(ep.ifEmpty { "-" })
            append(" 0 1")
        }
    }

    /** Drops castling rights that are impossible for the current king/rook placement. */
    fun sanitizeCastling(squares: Array<Char?>, castling: String): String {
        val rights = StringBuilder()
        // a8=0 .. h8=7, a1=56 .. h1=63.
        if ('K' in castling && squares[60] == 'K' && squares[63] == 'R') rights.append('K')
        if ('Q' in castling && squares[60] == 'K' && squares[56] == 'R') rights.append('Q')
        if ('k' in castling && squares[4] == 'k' && squares[7] == 'r') rights.append('k')
        if ('q' in castling && squares[4] == 'k' && squares[0] == 'r') rights.append('q')
        return rights.toString()
    }

    fun normalizeEnPassant(enPassant: String): String {
        val value = enPassant.trim().lowercase()
        return if (value.matches(enPassantRegex)) value else ""
    }

    fun isValidCastling(castling: String): Boolean {
        if (castling.any { it !in "KQkq" }) return false
        return castling.toSet().size == castling.length
    }

    fun isValidEnPassant(enPassant: String): Boolean {
        val value = enPassant.trim()
        return value == "-" || value.lowercase().matches(enPassantRegex)
    }

    /** Returns null when the position is sane enough for the engine, otherwise an error. */
    fun validate(squares: Array<Char?>, castling: String, enPassant: String): String? {
        if (squares.size != 64) return "Papan tidak lengkap"
        if (!isValidCastling(castling)) return "Hak castling tidak valid"
        if (!isValidEnPassant(enPassant)) return "En passant tidak valid"

        var whiteKings = 0
        var blackKings = 0
        for (index in squares.indices) {
            val piece = squares[index] ?: continue
            if (piece !in PIECES) return "Bidak tidak dikenal: $piece"
            when (piece) {
                'K' -> whiteKings++
                'k' -> blackKings++
                'P', 'p' -> {
                    val rank = index / 8
                    if (rank == 0 || rank == 7) return "Pion tidak boleh di baris 1 atau 8"
                }
            }
        }
        if (whiteKings != 1) return "Raja putih harus tepat satu"
        if (blackKings != 1) return "Raja hitam harus tepat satu"
        return null
    }
}
