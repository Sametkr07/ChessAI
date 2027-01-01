package com.chessai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class ChessboardDetectorTest {
    @Test
    fun findsFractionalSquareGridInsidePortraitUiScreenshot() {
        val frame = syntheticPortraitScene()
        val grid = ChessboardDetector.detect(frame)
        assertNotNull("A board placed inside a larger portrait screen must be found", grid)
        requireNotNull(grid)
        assertEquals(0.0, grid.left, 2.0)
        assertEquals(221.0, grid.top, 3.0)
        assertEquals(358.0, grid.right, 2.0)
        assertEquals(579.0, grid.bottom, 3.0)
        assertEquals(44.75, (grid.right - grid.left) / 8.0, 0.35)
        assertEquals(44.75, (grid.bottom - grid.top) / 8.0, 0.35)
        assertEquals(9, grid.xLines.size)
        assertEquals(9, grid.yLines.size)
        assertTrue(grid.confidence > 0.60f)
        for (i in 1..8) {
            assertEquals(44.75, grid.xLines[i] - grid.xLines[i - 1], 0.35)
            assertEquals(44.75, grid.yLines[i] - grid.yLines[i - 1], 0.35)
        }
    }

    @Test
    fun detectsBoardThatFillsTheWholeFrameWithBorderGradientPass() {
        val size = 320
        val cell = 40
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dark = ((x / cell) + (y / cell)) % 2 == 0
                pixels[y * size + x] = if (dark) 0x76934c else 0xe9eed2.toInt()
            }
        }
        val grid = ChessboardDetector.detect(ScreenFrame.fromRgb(size, size, pixels))
        assertNotNull(grid)
        requireNotNull(grid)
        assertEquals(0.0, grid.left, 1.0)
        assertEquals(0.0, grid.top, 1.0)
        assertEquals(size.toDouble(), grid.right, 1.0)
        assertEquals(size.toDouble(), grid.bottom, 1.0)
    }

    @Test
    fun rejectsUniformScreenInsteadOfInventingABoard() {
        val pixels = IntArray(360 * 800) { 0x242832 }
        assertNull(ChessboardDetector.detect(ScreenFrame.fromRgb(360, 800, pixels)))
    }

    private fun syntheticPortraitScene(): ScreenFrame {
        val width = 358
        val height = 800
        val boardTop = 221
        val boardSize = 358
        val cell = boardSize / 8.0
        val pixels = IntArray(width * height)

        // Four broad UI colours ensure the two board-square colours are the
        // dominant clusters, as on the reference Chess.com screen.
        for (y in 0 until height) {
            for (x in 0 until width) {
                pixels[y * width + x] = when {
                    y < 170 -> if ((x / 60) % 2 == 0) 0x20242c else 0x323842
                    y in 170 until boardTop -> if ((x / 90) % 2 == 0) 0x414650 else 0x20242c
                    y >= boardTop + boardSize -> if ((y / 45) % 2 == 0) 0x292d33 else 0x3b4249
                    else -> 0x20242c
                }
            }
        }

        for (y in boardTop until boardTop + boardSize) {
            for (x in 0 until boardSize) {
                val row = ((y - boardTop) / cell).toInt().coerceIn(0, 7)
                val col = (x / cell).toInt().coerceIn(0, 7)
                val dark = (row + col) % 2 == 0
                var color = if (dark) 0x76934c else 0xe9eed2.toInt()
                // Last-move highlights are intentionally included.
                if ((row == 7 && col == 6) || (row == 5 && col == 5)) color = 0xd5df48.toInt()
                pixels[y * width + x] = color
            }
        }

        // Piece-like silhouettes in square centres, leaving corner patches visible.
        val pieces = listOf(
            0 to 0, 1 to 0, 4 to 0, 7 to 0,
            0 to 1, 1 to 1, 4 to 4, 5 to 5, 6 to 6
        )
        for ((col, row) in pieces) {
            val centerX = (col + 0.5) * cell
            val centerY = boardTop + (row + 0.5) * cell
            val color = if (row <= 1) 0x404248 else 0xf4f4f0.toInt()
            for (dy in -10..10) for (dx in -8..8) {
                if (dx * dx + dy * dy <= 100) {
                    val px = (centerX + dx).roundToInt()
                    val py = (centerY + dy).roundToInt()
                    if (px in 0 until width && py in boardTop until boardTop + boardSize) {
                        pixels[py * width + px] = color
                    }
                }
            }
        }
        return ScreenFrame.fromRgb(width, height, pixels)
    }

    private fun assertTrue(value: Boolean) {
        org.junit.Assert.assertTrue(value)
    }
}
