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

    @Test fun rejectsNegativeHalfmoveCounter() {
        assertFalse(FenMetadataValidator.validate("4k3/8/8/8/8/8/8/4K3 w - - -1 1").valid)
    }

    @Test fun rejectsZeroFullmoveCounter() {
        assertFalse(FenMetadataValidator.validate("4k3/8/8/8/8/8/8/4K3 w - - 0 0").valid)
    }
}
