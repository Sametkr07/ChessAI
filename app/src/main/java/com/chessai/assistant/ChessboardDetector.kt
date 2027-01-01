package com.chessai.assistant

import android.media.Image
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Finds an axis-aligned 8x8 chessboard in a full-screen RGBA frame.
 *
 * The previous coarse search skipped valid cell sizes (for example an
 * 88.6px cell on a 709px-wide frame), then accepted a misaligned rectangle.
 * This implementation searches every integer cell size in the physically
 * plausible range and refines the position on a much finer grid.
 */
object ChessboardDetector {
    data class BoardRect(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val confidence: Float
    )

    fun detect(image: Image): BoardRect? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val width = image.width
        val height = image.height
        if (pixelStride < 4 || width < 160 || height < 160) return null

        fun gray(x: Int, y: Int): Int {
            if (x !in 0 until width || y !in 0 until height) return 0
            val index = y * rowStride + x * pixelStride
            if (index < 0 || index + 2 >= buffer.limit()) return 0
            val r = buffer.get(index).toInt() and 255
            val g = buffer.get(index + 1).toInt() and 255
            val b = buffer.get(index + 2).toInt() and 255
            return (299 * r + 587 * g + 114 * b) / 1000
        }

        val base = min(width, height)
        // A board can occupy most of the screen width, but never more than it.
        val minCell = max(18, (base * 0.075f).toInt())
        val maxCell = min(width / 8, (base * 0.15f).toInt())
        if (maxCell < minCell) return null

        fun score(left: Int, top: Int, cell: Int): Float {
            if (left < 0 || top < 0 || left + cell * 8 > width || top + cell * 8 > height) return -1f
            var evenSum = 0L
            var oddSum = 0L
            var evenCount = 0
            var oddCount = 0
            var horizontalDiff = 0L
            var verticalDiff = 0L
            var edgeCount = 0

            // Three interior samples per axis reduce interference from pieces
            // while retaining enough samples to measure each square's colour.
            val offsets = intArrayOf( cell / 4, cell / 2, (cell * 3) / 4 )
            for (row in 0 until 8) {
                for (col in 0 until 8) {
                    var sum = 0L
                    for (oy in offsets) for (ox in offsets) {
                        sum += gray(left + col * cell + ox, top + row * cell + oy)
                    }
                    val value = (sum / 9L).toInt()
                    if ((row + col) % 2 == 0) { evenSum += value; evenCount++ }
                    else { oddSum += value; oddCount++ }
                    if (col < 7) {
                        var neighbour = 0L
                        for (oy in offsets) for (ox in offsets) {
                            neighbour += gray(left + (col + 1) * cell + ox, top + row * cell + oy)
                        }
                        horizontalDiff += abs(value - (neighbour / 9L).toInt())
                        edgeCount++
                    }
                    if (row < 7) {
                        var neighbour = 0L
                        for (oy in offsets) for (ox in offsets) {
                            neighbour += gray(left + col * cell + ox, top + (row + 1) * cell + oy)
                        }
                        verticalDiff += abs(value - (neighbour / 9L).toInt())
                        edgeCount++
                    }
                }
            }
            val parityContrast = abs(evenSum.toFloat() / evenCount - oddSum.toFloat() / oddCount)
            val neighbourContrast = (horizontalDiff + verticalDiff).toFloat() / edgeCount.coerceAtLeast(1)
            // Both global checker parity and local adjacent-square contrast matter.
            return ((parityContrast * 0.65f + neighbourContrast * 0.35f) / 55f).coerceIn(0f, 1f)
        }

        var best: BoardRect? = null
        var bestScore = 0f
        // Search every integer cell size: do not quantize away the true size.
        for (cell in minCell..maxCell) {
            val step = max(2, cell / 12)
            val maxLeft = width - cell * 8
            val maxTop = height - cell * 8
            var top = 0
            while (top <= maxTop) {
                var left = 0
                while (left <= maxLeft) {
                    val candidateScore = score(left, top, cell)
                    if (candidateScore > bestScore) {
                        bestScore = candidateScore
                        best = BoardRect(left, top, left + cell * 8, top + cell * 8, candidateScore)
                    }
                    left += step
                }
                top += step
            }
        }

        // A weak checker pattern is not enough evidence to claim a board.
        return best?.takeIf { it.confidence >= 0.38f }
    }
}
