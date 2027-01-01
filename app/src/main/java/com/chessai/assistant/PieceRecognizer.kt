package com.chessai.assistant

import android.content.Context
import android.media.Image
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.max

/** Offline 13-class square classifier. It does not guess whose turn it is. */
class PieceRecognizer(context: Context) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        val model = context.assets.open("modelo_cnn.onnx").use { it.readBytes() }
        session = env.createSession(model)
    }

    data class Result(val placement: String, val recognized: Int, val meanConfidence: Float)

    fun recognize(image: Image, board: ChessboardDetector.BoardRect): Result? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val stride = plane.rowStride
        val pixel = plane.pixelStride
        if (pixel < 4) return null
        val cellW = (board.right - board.left) / 8
        val cellH = (board.bottom - board.top) / 8
        if (cellW < 8 || cellH < 8) return null

        val input = FloatArray(64 * 64 * 64)
        var tileIndex = 0
        for (rankRow in 0 until 8) {
            for (file in 0 until 8) {
                val x0 = board.left + file * cellW
                val y0 = board.top + rankRow * cellH
                val marginX = max(1, cellW / 24)
                val marginY = max(1, cellH / 24)
                for (oy in 0 until 64) {
                    val sy = (y0 + marginY + (oy * (cellH - 2 * marginY) / 64)).coerceIn(0, image.height - 1)
                    for (ox in 0 until 64) {
                        val sx = (x0 + marginX + (ox * (cellW - 2 * marginX) / 64)).coerceIn(0, image.width - 1)
                        val p = sy * stride + sx * pixel
                        val r = buffer.get(p).toInt() and 255
                        val g = buffer.get(p + 1).toInt() and 255
                        val b = buffer.get(p + 2).toInt() and 255
                        input[tileIndex++] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                    }
                }
            }
        }

        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(64, 64, 64, 1))
        try {
            val output = session.run(mapOf("input" to tensor))
            try {
                @Suppress("UNCHECKED_CAST")
                val predictions = output[0].value as Array<FloatArray>
                if (predictions.size != 64) return null
                val labels = charArrayOf('b','k','n','p','q','r',' ','B','K','N','P','Q','R')
                val rows = Array(8) { CharArray(8) { ' ' } }
                var recognized = 0
                var confidenceSum = 0f
                for (i in 0 until 64) {
                    val scores = predictions[i]
                    if (scores.size != 13) return null
                    var best = 0
                    for (j in 1 until 13) if (scores[j] > scores[best]) best = j
                    val confidence = scores[best]
                    val piece = if (confidence >= 0.72f) labels[best] else '?'
                    rows[i / 8][i % 8] = piece
                    if (piece != '?') {
                        recognized++
                        confidenceSum += confidence
                    }
                }
                val fen = rows.joinToString("/") { row ->
                    val out = StringBuilder()
                    var empty = 0
                    for (piece in row) {
                        if (piece == ' ') empty++
                        else {
                            if (empty > 0) { out.append(empty); empty = 0 }
                            out.append(piece)
                        }
                    }
                    if (empty > 0) out.append(empty)
                    out.toString()
                }
                return Result(fen, recognized, if (recognized > 0) confidenceSum / recognized else 0f)
            } finally { output.close() }
        } finally { tensor.close() }
    }

    override fun close() { session.close() }
}


/** Validates the classifier's 8x8 placement before it can be passed to a chess engine. */
object BoardPositionValidator {
    data class Validation(val valid: Boolean, val reason: String)

    fun validate(placement: String): Validation {
        val ranks = placement.split('/')
        if (ranks.size != 8) return Validation(false, "8 sıra bulunamadı")
        var whiteKings = 0
        var blackKings = 0
        for ((rankIndex, rank) in ranks.withIndex()) {
            var files = 0
            for (symbol in rank) {
                when {
                    symbol in '1'..'8' -> files += symbol.digitToInt()
                    symbol == 'K' -> { whiteKings++; files++ }
                    symbol == 'k' -> { blackKings++; files++ }
                    symbol in "QRBNPqrbnp" -> files++
                    else -> return Validation(false, "Bilinmeyen taş işareti var (sıra ${8-rankIndex})")
                }
                if (files > 8) return Validation(false, "Bir sırada 8 kareden fazla")
            }
            if (files != 8) return Validation(false, "Bir sıra 8 kare etmiyor")
            if ((rankIndex == 0 || rankIndex == 7) && ('P' in rank || 'p' in rank)) {
                return Validation(false, "Piyon ilk veya son sırada olamaz")
            }
        }
        if (whiteKings != 1 || blackKings != 1) return Validation(false, "İki şah kesin olarak tanınmadı")
        return Validation(true, "Tahta yerleşimi doğrulandı")
    }
}
