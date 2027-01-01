package com.chessai.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FenMetadataValidatorTest {
    @Test fun acceptsInitialPositionFen() {
        assertTrue(FenMetadataValidator.validate("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1").valid)
    }

    @Test fun acceptsPositionWithoutCastlingOrEnPassant() {
        assertTrue(FenMetadataValidator.validate("4k3/8/8/8/8/8/8/4K3 b - - 12 34").valid)
    }

    @Test fun rejectsMissingFields() {
        assertFalse(FenMetadataValidator.validate("4k3/8/8/8/8/8/8/4K3 w - -").valid)
    }

    @Test fun rejectsInvalidActiveColor() {
        assertFalse(FenMetadataValidator.validate("4k3/8/8/8/8/8/8/4K3 x - - 0 1").valid)
    }

    @Test fun rejectsDuplicateOrMisorderedCastlingRights() {
        assertFalse(FenMetadataValidator.validate("r3k2r/8/8/8/8/8/8/R3K2R w KK - 0 1").valid)
        assertFalse(FenMetadataValidator.validate("r3k2r/8/8/8/8/8/8/R3K2R w QK - 0 1").valid)
    }

    @Test fun rejectsCastlingRightWithoutRequiredRook() {
        assertFalse(FenMetadataValidator.validate("4k3/8/8/8/8/8/8/4K3 w K - 0 1").valid)
    }

    @Test fun rejectsInvalidEnPassantRankForSideToMove() {
        assertFalse(FenMetadataValidator.validate("4k3/8/8/8/8/8/8/4K3 w - e3 0 1").valid)
    }

    @Test fun acceptsWhiteEnPassantAfterBlackDoubleStep() {
        assertTrue(FenMetadataValidator.validate("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 2").valid)
    }

    @Test fun acceptsBlackEnPassantAfterWhiteDoubleStep() {
        assertTrue(FenMetadataValidator.validate("4k3/8/8/8/3P4/8/8/4K3 b - d3 0 2").valid)
    }

    @Test fun rejectsEnPassantWithoutExpectedPawn() {
        assertFalse(FenMetadataValidator.validate("4k3/8/8/8/8/8/8/4K3 w - d6 0 2").valid)
    }

    @Test fun rejectsNegativeHalfmoveCounter() {
        assertFalse(FenMetadataValidator.validate("4k3/8/8/8/8/8/8/4K3 w - - -1 1").valid)
    }

    @Test fun rejectsZeroFullmoveCounter() {
        assertFalse(FenMetadataValidator.validate("4k3/8/8/8/8/8/8/4K3 w - - 0 0").valid)
    }
}
