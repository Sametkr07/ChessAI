package com.chessai.assistant

/**
 * Converts a screen-oriented 8x8 placement into standard FEN orientation.
 * The caller must explicitly know whether White is displayed at the bottom.
 */
object BoardOrientationNormalizer {
    fun normalize(placement: String, whiteAtBottom: Boolean): String? {
        if (!BoardPositionValidator.validate(placement).valid) return null
        if (whiteAtBottom) return placement

        val rows = placement.split('/')
        val board = Array(8) { CharArray(8) { ' ' } }
        for (rank in 0 until 8) {
            var file = 0
            for (symbol in rows[rank]) {
                if (symbol in '1'..'8') {
                    file += symbol.digitToInt()
                } else {
                    if (file !in 0..7) return null
                    board[rank][file] = symbol
                    file++
                }
            }
            if (file != 8) return null
        }

        return (7 downTo 0).joinToString("/") { rank ->
            val encoded = StringBuilder()
            var empty = 0
            for (file in 7 downTo 0) {
                val piece = board[rank][file]
                if (piece == ' ') {
                    empty++
                } else {
                    if (empty > 0) {
                        encoded.append(empty)
                        empty = 0
                    }
                    encoded.append(piece)
                }
            }
            if (empty > 0) encoded.append(empty)
            encoded.toString()
        }
    }
}
