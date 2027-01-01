package com.chessai.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardPositionValidatorTest {
    @Test fun acceptsInitialChessPosition() {
        assertTrue(BoardPositionValidator.validate("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR").valid)
    }

    @Test fun acceptsLegalSparsePlacement() {
        assertTrue(BoardPositionValidator.validate("4k3/8/8/8/8/8/8/4K3").valid)
    }

    @Test fun rejectsWrongRankCount() {
        assertFalse(BoardPositionValidator.validate("8/8/8/8/8/8/8").valid)
    }

    @Test fun rejectsMissingKing() {
        assertFalse(BoardPositionValidator.validate("4k3/8/8/8/8/8/8/8").valid)
    }

    @Test fun rejectsOverfullRank() {
        assertFalse(BoardPositionValidator.validate("9/4k3/8/8/8/8/8/4K3").valid)
    }

    @Test fun rejectsAdjacentEmptyRunDigits() {
        assertFalse(BoardPositionValidator.validate("44k3/8/8/8/8/8/8/4K3").valid)
    }

    @Test fun rejectsPawnOnBackRank() {
        assertFalse(BoardPositionValidator.validate("P3k3/8/8/8/8/8/8/4K3").valid)
    }

    @Test fun rejectsUnknownClassifierLabel() {
        assertFalse(BoardPositionValidator.validate("4k3/8/8/8/8/8/8/3?K3").valid)
    }

    @Test fun rejectsTooManyPawns() {
        assertFalse(BoardPositionValidator.validate("4k3/8/8/8/8/P7/PPPPPPPP/4K3").valid)
    }

    @Test fun rejectsAdjacentKings() {
        assertFalse(BoardPositionValidator.validate("8/8/8/8/8/8/4k3/4K3").valid)
    }

    @Test fun allowsExtraPiecesCreatedByPromotion() {
        assertTrue(BoardPositionValidator.validate("QQQQkQQQ/QQ6/8/8/8/8/8/4K3").valid)
    }
}
