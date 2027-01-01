package com.chessai.assistant

/** Validates the piece-placement field of FEN without Android dependencies. */
object BoardPositionValidator {
    data class Validation(val valid: Boolean, val reason: String)

    fun validate(placement: String): Validation {
        val ranks = placement.split('/')
        if (ranks.size != 8) return Validation(false, "FEN sekiz sıra içermeli")
        var whiteKings = 0
        var blackKings = 0
        var whitePawns = 0
        var blackPawns = 0
        var whiteKingSquare: Pair<Int, Int>? = null
        var blackKingSquare: Pair<Int, Int>? = null

        for ((rankIndex, rank) in ranks.withIndex()) {
            if (rank.isEmpty()) return Validation(false, "Boş sıra bulundu")
            var files = 0
            var previousWasDigit = false
            for (symbol in rank) {
                when {
                    symbol in '1'..'8' -> {
                        if (previousWasDigit) return Validation(false, "Yan yana boş-kare rakamları geçersiz")
                        files += symbol.digitToInt()
                        previousWasDigit = true
                    }
                    symbol == 'K' -> { whiteKings++; whiteKingSquare = rankIndex to files; files++; previousWasDigit = false }
                    symbol == 'k' -> { blackKings++; blackKingSquare = rankIndex to files; files++; previousWasDigit = false }
                    symbol in "QRBNP" -> {
                        if (symbol == 'P') whitePawns++
                        files++; previousWasDigit = false
                    }
                    symbol in "qrbnp" -> {
                        if (symbol == 'p') blackPawns++
                        files++; previousWasDigit = false
                    }
                    else -> return Validation(false, "Geçersiz taş sembolü")
                }
                if (files > 8) return Validation(false, "Bir sırada sekizden fazla kare")
            }
            if (files != 8) return Validation(false, "Her sıra tam sekiz kare olmalı")
            if ((rankIndex == 0 || rankIndex == 7) && ('P' in rank || 'p' in rank)) {
                return Validation(false, "Piyon ilk veya son sırada olamaz")
            }
        }

        if (whiteKings != 1 || blackKings != 1) return Validation(false, "Tam olarak bir beyaz ve bir siyah şah gerekli")
        if (whitePawns > 8 || blackPawns > 8) return Validation(false, "Bir renkte sekizden fazla piyon olamaz")
        val whiteKing = whiteKingSquare!!
        val blackKing = blackKingSquare!!
        if (kotlin.math.abs(whiteKing.first - blackKing.first) <= 1 &&
            kotlin.math.abs(whiteKing.second - blackKing.second) <= 1) {
            return Validation(false, "Şahlar bitişik karelerde bulunamaz")
        }
        return Validation(true, "Taş yerleşimi yapısal olarak geçerli")
    }
}
