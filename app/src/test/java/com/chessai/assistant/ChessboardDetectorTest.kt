package com.chessai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ChessboardDetectorTest {

    @Test
    fun detectsFullFrameEightByEightCheckerboardGeometry() {
        val frame = checkerboardFrame(512, 512, 0, 0, 64)

        val grid = ChessboardDetector.detect(frame)

        assertTrue("A clear board filling the frame should be detected", grid != null)
        requireNotNull(grid)
        assertEquals(ChessboardDetector.Method.BORDER_GRADIENT, grid.method)
        assertEquals(9, grid.xLines.size)
        assertEquals(9, grid.yLines.size)
        for (line in 0..8) {
            assertTrue("Unexpected x grid line $line: ${grid.xLines[line]}",
                abs(grid.xLines[line] - line * 64.0) <= 2.0)
            assertTrue("Unexpected y grid line $line: ${grid.yLines[line]}",
                abs(grid.yLines[line] - line * 64.0) <= 2.0)
        }
        assertTrue("Detection confidence must be positive", grid.confidence > 0f)
        assertTrue("Detection confidence must not exceed one", grid.confidence <= 1f)
    }

    @Test
    fun rejectsUniformFrameWithoutCheckerboardEvidence() {
        val frame = ScreenFrame.fromRgb(512, 512, IntArray(512 * 512) { 0x00808080 })

        assertNull("A uniform screen must not be reported as a chessboard",
            ChessboardDetector.detect(frame))
    }

    @Test
    fun stableGridComparisonUsesPerLineTolerance() {
        val original = ChessboardDetector.BoardGrid(
            xLines = DoubleArray(9) { it * 64.0 },
            yLines = DoubleArray(9) { it * 64.0 },
            confidence = 0.9f,
            method = ChessboardDetector.Method.BORDER_GRADIENT
        )
        val smallShift = ChessboardDetector.BoardGrid(
            xLines = DoubleArray(9) { it * 64.0 + 2.0 },
            yLines = DoubleArray(9) { it * 64.0 - 2.0 },
            confidence = 0.9f,
            method = ChessboardDetector.Method.BORDER_GRADIENT
        )
        val largeShift = ChessboardDetector.BoardGrid(
            xLines = DoubleArray(9) { it * 64.0 + 5.0 },
            yLines = DoubleArray(9) { it * 64.0 },
            confidence = 0.9f,
            method = ChessboardDetector.Method.BORDER_GRADIENT
        )

        assertTrue(original.isStableWith(smallShift, tolerancePx = 4.0))
        assertFalse(original.isStableWith(largeShift, tolerancePx = 4.0))
    }

    @Test
    fun rejectsFramesTooSmallForBoardDetection() {
        val frame = ScreenFrame.fromRgb(128, 128, IntArray(128 * 128) { 0x00ffffff })

        assertNull(ChessboardDetector.detect(frame))
    }

    private fun checkerboardFrame(
        width: Int,
        height: Int,
        left: Int,
        top: Int,
        square: Int
    ): ScreenFrame {
        val pixels = IntArray(width * height) { 0x00303030 }
        for (row in 0 until 8) {
            for (column in 0 until 8) {
                val color = if ((row + column) % 2 == 0) 0x00eeeeee else 0x00202020
                for (y in top + row * square until top + (row + 1) * square) {
                    for (x in left + column * square until left + (column + 1) * square) {
                        pixels[y * width + x] = color
                    }
                }
            }
        }
        return ScreenFrame.fromRgb(width, height, pixels)
    }
}
