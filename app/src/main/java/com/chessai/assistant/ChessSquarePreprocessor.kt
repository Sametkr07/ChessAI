package com.chessai.assistant

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.roundToInt
import kotlin.math.PI

/**
 * Implements the exact input contract documented by the ChessTal ONNX model:
 * crop the WHOLE square, grayscale, resize to 64x64 (AREA for downscale,
 * Lanczos4 for upscale), and normalize to [0,1].
 */
object ChessSquarePreprocessor {
    const val SIZE = 64
    private const val LANCZOS_RADIUS = 4

    fun buildBatch(frame: ScreenFrame, grid: ChessboardDetector.BoardGrid): FloatArray {
        require(grid.xLines.size == 9 && grid.yLines.size == 9) { "A chessboard grid must have 9 lines per axis" }
        val batch = FloatArray(64 * SIZE * SIZE)
        var tile = 0
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val left = grid.xLines[col].roundToInt().coerceIn(0, frame.width - 1)
                val right = grid.xLines[col + 1].roundToInt().coerceIn(left + 1, frame.width)
                val top = grid.yLines[row].roundToInt().coerceIn(0, frame.height - 1)
                val bottom = grid.yLines[row + 1].roundToInt().coerceIn(top + 1, frame.height)
                val resized = resizeGraySquare(frame.gray, frame.width, left, top, right - left, bottom - top)
                val offset = tile * SIZE * SIZE
                for (i in resized.indices) batch[offset + i] = (resized[i].toInt() and 0xff) / 255.0f
                tile++
            }
        }
        return batch
    }

    internal fun resizeGraySquare(
        source: ByteArray,
        sourceWidth: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int
    ): ByteArray {
        require(width > 0 && height > 0)
        return if (width >= SIZE && height >= SIZE) {
            resizeArea(source, sourceWidth, x, y, width, height)
        } else {
            resizeLanczos4(source, sourceWidth, x, y, width, height)
        }
    }

    private fun resizeArea(
        source: ByteArray,
        sourceWidth: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int
    ): ByteArray {
        val scaleX = width.toDouble() / SIZE
        val scaleY = height.toDouble() / SIZE
        val result = ByteArray(SIZE * SIZE)
        for (dy in 0 until SIZE) {
            val y0 = dy * scaleY
            val y1 = (dy + 1) * scaleY
            val firstY = floor(y0).toInt()
            val lastY = ceil(y1).toInt()
            for (dx in 0 until SIZE) {
                val x0 = dx * scaleX
                val x1 = (dx + 1) * scaleX
                val firstX = floor(x0).toInt()
                val lastX = ceil(x1).toInt()
                var sum = 0.0
                for (sy in firstY until lastY) {
                    val wy = min(y1, sy + 1.0) - max(y0, sy.toDouble())
                    if (wy <= 0.0) continue
                    for (sx in firstX until lastX) {
                        val wx = min(x1, sx + 1.0) - max(x0, sx.toDouble())
                        if (wx <= 0.0) continue
                        val pixel = source[(y + sy) * sourceWidth + x + sx].toInt() and 0xff
                        sum += pixel * wx * wy
                    }
                }
                result[dy * SIZE + dx] = (sum / (scaleX * scaleY)).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return result
    }

    private data class Tap(val sourceIndex: Int, val weight: Double)

    private fun lanczosTaps(sourceSize: Int): Array<List<Tap>> {
        val scale = sourceSize.toDouble() / SIZE
        return Array(SIZE) { destination ->
            val center = (destination + 0.5) * scale - 0.5
            val floorCenter = floor(center).toInt()
            val fraction = center - floorCenter
            if (fraction < 1.1920929e-7) {
                listOf(Tap(floorCenter.coerceIn(0, sourceSize - 1), 1.0))
            } else {
                val taps = ArrayList<Tap>(8)
                var total = 0.0
                for (i in 0 until 8) {
                    val sourceIndex = (floorCenter - 3 + i).coerceIn(0, sourceSize - 1)
                    val distance = fraction + 3.0 - i
                    val weight = sinc(distance) * sinc(distance / LANCZOS_RADIUS)
                    taps += Tap(sourceIndex, weight)
                    total += weight
                }
                taps.map { Tap(it.sourceIndex, it.weight / total) }
            }
        }
    }

    private fun sinc(value: Double): Double {
        if (kotlin.math.abs(value) < 1e-12) return 1.0
        val p = PI * value
        return (sin(p) / p) * (sin(p / LANCZOS_RADIUS) / (p / LANCZOS_RADIUS))
    }

    private fun resizeLanczos4(
        source: ByteArray,
        sourceWidth: Int,
        x: Int,
        y: Int,
        width: Int,
        height: Int
    ): ByteArray {
        val xTaps = lanczosTaps(width)
        val yTaps = lanczosTaps(height)
        val temporary = FloatArray(height * SIZE)

        // Separable horizontal pass.
        for (sy in 0 until height) {
            for (dx in 0 until SIZE) {
                var sum = 0.0
                for (tap in xTaps[dx]) {
                    sum += (source[(y + sy) * sourceWidth + x + tap.sourceIndex].toInt() and 0xff) * tap.weight
                }
                temporary[sy * SIZE + dx] = sum.toFloat()
            }
        }

        // Vertical pass; round only once, after both dimensions.
        val result = ByteArray(SIZE * SIZE)
        for (dy in 0 until SIZE) {
            for (dx in 0 until SIZE) {
                var sum = 0.0
                for (tap in yTaps[dy]) {
                    sum += temporary[tap.sourceIndex * SIZE + dx] * tap.weight
                }
                result[dy * SIZE + dx] = sum.roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return result
    }
}
