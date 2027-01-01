package com.chessai.assistant

/**
 * Structural validation for the six FEN fields.
 * This does not infer metadata from a screenshot or prove that a position is reachable.
 */
object FenMetadataValidator {
    data class Validation(val valid: Boolean, val reason: String)

    fun validate(fen: String): Validation {
        val fields = fen.trim().split(Regex("\\s+"))
        if (fields.size != 6) return Validation(false, "FEN altı alan içermeli")

        val placement = fields[0]
        val board = BoardPositionValidator.validate(placement)
        if (!board.valid) return Validation(false, board.reason)

        val activeColor = fields[1]
        if (activeColor != "w" && activeColor != "b") {
            return Validation(false, "Hamle sırası w veya b olmalı")
        }

        val castling = fields[2]
        if (castling != "-" && (!castling.matches(Regex("K?Q?k?q?")) || castling.isEmpty())) {
            return Validation(false, "Rok hakları alanı geçersiz")
        }
        if (castling != "-") {
            if ('K' in castling && (pieceAt(placement, 7, 4) != 'K' || pieceAt(placement, 7, 7) != 'R')) {
                return Validation(false, "Beyaz kısa rok taşları başlangıç karelerinde değil")
            }
            if ('Q' in castling && (pieceAt(placement, 7, 4) != 'K' || pieceAt(placement, 7, 0) != 'R')) {
                return Validation(false, "Beyaz uzun rok taşları başlangıç karelerinde değil")
            }
            if ('k' in castling && (pieceAt(placement, 0, 4) != 'k' || pieceAt(placement, 0, 7) != 'r')) {
                return Validation(false, "Siyah kısa rok taşları başlangıç karelerinde değil")
            }
            if ('q' in castling && (pieceAt(placement, 0, 4) != 'k' || pieceAt(placement, 0, 0) != 'r')) {
                return Validation(false, "Siyah uzun rok taşları başlangıç karelerinde değil")
            }
        }

        val enPassant = fields[3]
        if (enPassant != "-" && !enPassant.matches(Regex("[a-h][36]"))) {
            return Validation(false, "Geçerken alma karesi geçersiz")
        }
        if (enPassant != "-") {
            val targetRank = enPassant[1].digitToInt()
            if ((activeColor == "w" && targetRank != 6) || (activeColor == "b" && targetRank != 3)) {
                return Validation(false, "Geçerken alma karesi hamle sırasıyla uyumsuz")
            }
            val file = enPassant[0] - 'a'
            val pawnRank = if (activeColor == "w") 4 else 3
            val originRank = if (activeColor == "w") 6 else 1
            val expectedPawn = if (activeColor == "w") 'p' else 'P'
            if (pieceAt(placement, pawnRank, file) != expectedPawn ||
                pieceAt(placement, originRank, file) != null) {
                return Validation(false, "Geçerken alma karesi piyon yerleşimiyle uyumsuz")
            }
        }

        val halfmove = fields[4].toIntOrNull()
        val fullmove = fields[5].toIntOrNull()
        if (halfmove == null || halfmove < 0) return Validation(false, "Yarı hamle sayacı negatif olmayan sayı olmalı")
        if (fullmove == null || fullmove < 1) return Validation(false, "Tam hamle sayacı en az 1 olmalı")

        return Validation(true, "FEN alanları yapısal olarak geçerli")
    }

    private fun pieceAt(placement: String, rankIndex: Int, fileIndex: Int): Char? {
        var file = 0
        val rank = placement.split('/').getOrNull(rankIndex) ?: return null
        for (symbol in rank) {
            if (symbol in '1'..'8') {
                file += symbol.digitToInt()
            } else {
                if (file == fileIndex) return symbol
                file++
            }
            if (file > fileIndex) return null
        }
        return null
    }
}
