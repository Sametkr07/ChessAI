package com.chessai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class BoardOrientationNormalizerTest {
    @Test fun keepsWhiteAtBottomPlacementUnchanged() {
        val placement = "4k3/8/8/8/8/8/8/R3K2R"
        assertEquals(placement, BoardOrientationNormalizer.normalize(placement, true))
    }

    @Test fun rotatesBlackAtBottomPlacementBy180Degrees() {
        val screenPlacement = "R3K2R/8/8/8/8/8/8/4k3"
        val expectedFenPlacement = "3k4/8/8/8/8/8/8/R2K3R"
        assertEquals(expectedFenPlacement, BoardOrientationNormalizer.normalize(screenPlacement, false))
    }

    @Test fun rejectsInvalidPlacement() {
        assertNull(BoardOrientationNormalizer.normalize("8/8/8/8/8/8/8/8", false))
    }

    @Test fun normalizesAllEightRanksAndFiles() {
        val placement = "r3k2r/8/8/8/8/8/8/R3K2R"
        val expected = "R2K3R/8/8/8/8/8/8/r2k3r"
        assertEquals(expected, BoardOrientationNormalizer.normalize(placement, false))
        assertNotNull(BoardOrientationNormalizer.normalize(placement, true))
    }
}
