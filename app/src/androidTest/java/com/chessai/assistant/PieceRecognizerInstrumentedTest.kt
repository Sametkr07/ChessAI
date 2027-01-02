package com.chessai.assistant

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Loads the actual bundled ChessTal ONNX model and executes a complete 64-square
 * inference batch on-device. This forces the ONNX Runtime JNI libraries to load,
 * including on Android 17's 16 KB page-size emulator.
 */
@RunWith(AndroidJUnit4::class)
class PieceRecognizerInstrumentedTest {

    @Test
    fun onnxRuntimeLoadsModelAndRecognizesAllBlankSquares() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val side = 512
        val blankGray = 235
        val pixel = (blankGray shl 16) or (blankGray shl 8) or blankGray
        val frame = ScreenFrame.fromRgb(side, side, IntArray(side * side) { pixel })
        val lines = DoubleArray(9) { it * 64.0 }
        val grid = ChessboardDetector.BoardGrid(
            xLines = lines,
            yLines = lines.copyOf(),
            confidence = 1.0f,
            method = ChessboardDetector.Method.BORDER_GRADIENT
        )

        val result = PieceRecognizer(context).use { recognizer ->
            recognizer.recognize(frame, grid)
        }

        assertNotNull("The ONNX model must return a 64-square result", result)
        requireNotNull(result)
        assertEquals("Every blank square should be confidently classified", 64, result.recognized)
        assertEquals("No square should be uncertain in a uniform blank fixture", 0, result.uncertainSquares.size)
        assertEquals("8/8/8/8/8/8/8/8", result.placement)
        assertTrue("Mean confidence must be finite", result.meanConfidence.isFinite())
        assertTrue("Minimum confidence must be finite", result.minimumConfidence.isFinite())
        assertTrue("Mean confidence must be a probability", result.meanConfidence in 0f..1f)
    }
}
