package com.chessai.assistant

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The Android 17 CI job packages a test-only x86_64 Stockfish binary in debug jniLibs.
 * Android extracts it into nativeLibraryDir, the executable location used by production.
 */
@RunWith(AndroidJUnit4::class)
class StockfishEngineInstrumentedTest {

    @Test
    fun stockfishStartsAndReturnsLegalInitialPositionMoveOn16KbAndroid() {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val executable = File(targetContext.applicationInfo.nativeLibraryDir, "libstockfish.so")
        if (Build.VERSION.SDK_INT >= 37) {
            assertTrue(
                "Android 17 CI must package the x86_64 Stockfish test engine in nativeLibraryDir",
                executable.exists() && executable.canExecute()
            )
        } else {
            assumeTrue(
                "The x86_64 test engine is packaged only for the Android 17 16 KB CI job",
                executable.exists() && executable.canExecute()
            )
        }

        assertTrue("The extracted Stockfish executable must be non-empty", executable.length() > 50_000_000L)

        val engine = StockfishEngine(targetContext)
        try {
            assertEquals("Stockfish 19 hazır", engine.startAndCheck())
            val bestMove = engine.analyze(START_POSITION_FEN, depth = 8)
            assertNotNull("Stockfish must return a best move for the initial position", bestMove)
            val move = requireNotNull(bestMove)
            assertTrue(
                "Stockfish must return one of the 20 legal opening moves, got: $move",
                move in LEGAL_INITIAL_MOVES
            )
        } finally {
            engine.close()
        }
    }

    private companion object {
        const val START_POSITION_FEN =
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

        val LEGAL_INITIAL_MOVES = setOf(
            "a2a3", "a2a4", "b2b3", "b2b4", "c2c3", "c2c4",
            "d2d3", "d2d4", "e2e3", "e2e4", "f2f3", "f2f4",
            "g2g3", "g2g4", "h2h3", "h2h4",
            "b1a3", "b1c3", "g1f3", "g1h3"
        )
    }
}
