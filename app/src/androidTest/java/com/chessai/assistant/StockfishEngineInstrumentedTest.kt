package com.chessai.assistant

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
 * The CI Android 17 job supplies a test-only x86_64 Stockfish build. Running it
 * verifies process execution and UCI analysis on a 16 KB page-size Android kernel.
 */
@RunWith(AndroidJUnit4::class)
class StockfishEngineInstrumentedTest {

    @Test
    fun stockfishStartsAndReturnsLegalInitialPositionMoveOn16KbAndroid() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val testContext = instrumentation.context
        val targetContext = instrumentation.targetContext
        val assetName = "stockfish-x86_64"
        assumeTrue(
            "The dedicated 16 KB Stockfish executable is built only for the Android 17 CI job",
            testContext.assets.list("")?.contains(assetName) == true
        )

        val executable = File(targetContext.cacheDir, assetName)
        testContext.assets.open(assetName).use { input ->
            executable.outputStream().use { output -> input.copyTo(output) }
        }
        assertTrue("The extracted Stockfish test executable must be non-empty", executable.length() > 50_000_000L)
        assertTrue("The extracted Stockfish test executable must be executable", executable.setExecutable(true, false))

        val engine = StockfishEngine(
            context = targetContext,
            executableOverride = executable,
            workingDirectoryOverride = targetContext.cacheDir
        )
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
            executable.delete()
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
