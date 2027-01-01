package com.chessai.assistant

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.util.Locale

/** Offline ChessTal 13-class square classifier. It does not infer game history. */
class PieceRecognizer(context: Context) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inputName: String

    init {
        val model = context.assets.open("modelo_cnn.onnx").use { it.readBytes() }
        session = env.createSession(model)
        inputName = session.inputNames.firstOrNull() ?: error("ONNX model has no input")
        require(session.outputNames.isNotEmpty()) { "ONNX model has no output" }
    }

    data class Result(
        val placement: String,
        val recognized: Int,
        val meanConfidence: Float,
        val minimumConfidence: Float,
        val uncertainSquares: List<String>
    )

    /**
     * Crops using the detector's 9x9 fractional grid, not a separately rounded
     * rectangle. Every complete square is passed through the model's published
     * AREA/Lanczos preprocessing contract in one [64,64,64,1] inference batch.
     */
    fun recognize(frame: ScreenFrame, board: ChessboardDetector.BoardGrid): Result? {
        val input = ChessSquarePreprocessor.buildBatch(frame, board)
        val tensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(input),
            longArrayOf(64, 64, 64, 1)
        )
        try {
            val output = session.run(mapOf(inputName to tensor))
            try {
                @Suppress("UNCHECKED_CAST")
                val predictions = output[0].value as? Array<FloatArray> ?: return null
                if (predictions.size != 64 || predictions.any { it.size != CLASS_TO_FEN.size }) return null

                val rows = Array(8) { CharArray(8) { ' ' } }
                val uncertainSquares = mutableListOf<String>()
                var recognized = 0
                var confidenceSum = 0f
                var minimumConfidence = 1f

                for (i in 0 until 64) {
                    val scores = predictions[i]
                    var bestIndex = 0
                    for (j in 1 until scores.size) {
                        if (scores[j] > scores[bestIndex]) bestIndex = j
                    }
                    val confidence = scores[bestIndex]
                    minimumConfidence = minOf(minimumConfidence, confidence)
                    val piece = if (confidence >= CONFIDENCE_THRESHOLD) CLASS_TO_FEN[bestIndex] else '?'
                    if (piece == '?') {
                        val file = ('a'.code + (i % 8)).toChar()
                        val rank = 8 - (i / 8)
                        uncertainSquares += "$file$rank (${"%.2f".format(Locale.US, confidence)})"
                    } else {
                        recognized++
                        confidenceSum += confidence
                    }
                    rows[i / 8][i % 8] = piece
                }

                val placement = rows.joinToString("/") { row ->
                    val encoded = StringBuilder()
                    var empty = 0
                    for (piece in row) {
                        if (piece == ' ') {
                            empty++
                        } else {
                            if (empty > 0) {
                                encoded.append(empty)
                                empty = 0
                            }
                            encoded.append(piece)
                        }
                    }
                    if (empty > 0) encoded.append(empty)
                    encoded.toString()
                }

                return Result(
                    placement = placement,
                    recognized = recognized,
                    meanConfidence = if (recognized > 0) confidenceSum / recognized else 0f,
                    minimumConfidence = minimumConfidence,
                    uncertainSquares = uncertainSquares
                )
            } finally {
                output.close()
            }
        } finally {
            tensor.close()
        }
    }

    override fun close() {
        session.close()
    }

    companion object {
        private const val CONFIDENCE_THRESHOLD = 0.72f

        /** Output class order from ChessTal classes_cnn.json, mapped to FEN symbols. */
        internal val CLASS_TO_FEN = charArrayOf(
            'b', 'k', 'n', 'p', 'q', 'r', ' ',
            'B', 'K', 'N', 'P', 'Q', 'R'
        )
    }
}
