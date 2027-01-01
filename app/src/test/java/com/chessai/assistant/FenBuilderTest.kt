package com.chessai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FenBuilderTest {
    @Test fun buildsFenFromPlacementAndExplicitMetadata() {
        assertEquals(
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
            FenBuilder.build("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR", "w KQkq - 0 1")
        )
    }

    @Test fun rejectsMissingMetadata() {
        assertNull(FenBuilder.build("4k3/8/8/8/8/8/8/4K3", ""))
    }

    @Test fun rejectsMetadataInconsistentWithPlacement() {
        assertNull(FenBuilder.build("4k3/8/8/8/8/8/8/4K3", "w K - 0 1"))
    }
}
