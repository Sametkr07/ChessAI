package com.chessai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessSquarePreprocessorTest {
    @Test
    fun downscaleRetainsTheWholeSquareIncludingItsBorders() {
        val width = 80
        val height = 80
        val gray = ByteArray(width * height) { 100 }
        for (y in 0 until 8) for (x in 0 until width) gray[y * width + x] = 250.toByte()
        for (y in height - 8 until height) for (x in 0 until width) gray[y * width + x] = 10

        val resized = ChessSquarePreprocessor.resizeGraySquare(gray, width, 0, 0, width, height)
        assertEquals(64 * 64, resized.size)
        assertTrue((resized[0].toInt() and 0xff) > 200)
        assertTrue((resized[63 * 64].toInt() and 0xff) < 50)
    }

    @Test
    fun upscaleUsesLanczosAndPreservesFlatTiles() {
        val gray = ByteArray(24 * 24) { 128.toByte() }
        val resized = ChessSquarePreprocessor.resizeGraySquare(gray, 24, 0, 0, 24, 24)
        assertEquals(64 * 64, resized.size)
        assertTrue(resized.all { (it.toInt() and 0xff) in 126..130 })
    }

    @Test
    fun classOrderMatchesPublishedChessTalModel() {
        assertEquals(
            listOf('b','k','n','p','q','r',' ','B','K','N','P','Q','R'),
            PieceRecognizer.CLASS_TO_FEN.toList()
        )
    }
}
