package com.chessai.assistant

import android.media.Image
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * First-pass board-region proposal using the alternating light/dark square pattern.
 * It is deliberately conservative and does not identify chess pieces or generate FEN.
 */
object ChessboardDetector {
    data class BoardRect(val left: Int, val top: Int, val right: Int, val bottom: Int, val confidence: Float)

    fun detect(image: Image): BoardRect? {
        if (image.planes.isEmpty()) return null
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val width = image.width
        val height = image.height
        if (pixelStride < 4 || width < 160 || height < 160) return null

        fun gray(x: Int, y: Int): Int {
            val xx = x.coerceIn(0, width - 1)
            val yy = y.coerceIn(0, height - 1)
            val index = yy * rowStride + xx * pixelStride
            if (index + 2 >= buffer.limit()) return 0
            val r = buffer.get(index).toInt() and 255
            val g = buffer.get(index + 1).toInt() and 255
            val b = buffer.get(index + 2).toInt() and 255
            return (299 * r + 587 * g + 114 * b) / 1000
        }

        // Coarse-to-fine search limits CPU use on phone-sized screens.
        val minCell = max(12, min(width, height) / 90)
        val maxCell = min(width, height) / 9
        var best: BoardRect? = null
        var bestScore = 0f
        var cell = minCell
        while (cell <= maxCell) {
            val step = max(12, cell)
            val inset = max(2, cell / 4)
            var top = 0
            while (top + cell * 8 <= height) {
                var left = 0
                while (left + cell * 8 <= width) {
                    var light = 0L
                    var dark = 0L
                    var lc = 0
                    var dc = 0
                    for (row in 0 until 8) {
                        for (col in 0 until 8) {
                            val x = left + col * cell + cell / 2
                            val y = top + row * cell + cell / 2
                            val v = (gray(x, y) + gray(x - inset, y) + gray(x, y - inset)) / 3
                            if ((row + col) % 2 == 0) { light += v; lc++ }
                            else { dark += v; dc++ }
                        }
                    }
                    val contrast = abs(light.toFloat() / lc - dark.toFloat() / dc)
                    val score = (contrast / 85f).coerceIn(0f, 1f)
                    if (score > bestScore) {
                        bestScore = score
                        best = BoardRect(left, top, left + cell * 8, top + cell * 8, score)
                    }
                    left += step
                }
                top += step
            }
            cell += max(4, cell / 5)
        }
        return if (bestScore >= 0.28f) best else null
    }
}
