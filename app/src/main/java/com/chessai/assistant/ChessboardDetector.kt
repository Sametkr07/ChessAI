package com.chessai.assistant

import android.media.Image
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight first-pass checkerboard locator.
 * It only proposes a board rectangle; it does not identify pieces or produce FEN.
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

        fun luminance(x: Int, y: Int): Int {
            val xx = x.coerceIn(0, width - 1)
            val yy = y.coerceIn(0, height - 1)
            val index = yy * rowStride + xx * pixelStride
            if (index + 2 >= buffer.limit()) return 0
            val r = buffer.get(index).toInt() and 0xff
            val g = buffer.get(index + 1).toInt() and 0xff
            val b = buffer.get(index + 2).toInt() and 0xff
            return (299 * r + 587 * g + 114 * b) / 1000
        }

        val minCell = max(14, min(width, height) / 75)
        val maxCell = min(width, height) / 9
        var best: BoardRect? = null
        var bestScore = 0f

        var cell = minCell
        while (cell <= maxCell) {
            val stride = max(8, cell / 2)
            var top = 0
            while (top + cell * 8 <= height) {
                var left = 0
                while (left + cell * 8 <= width) {
                    var evenSum = 0L
                    var oddSum = 0L
                    var evenCount = 0
                    var oddCount = 0
                    for (row in 0 until 8) {
                        for (col in 0 until 8) {
                            // Four inset samples reduce interference from piece silhouettes.
                            val inset = max(2, cell / 5)
                            val x = left + col * cell + cell / 2
                            val y = top + row * cell + cell / 2
                            val value = (
                                luminance(x, y) +
                                luminance(x - inset, y - inset) +
                                luminance(x + inset, y + inset)
                            ) / 3
                            if ((row + col) % 2 == 0) {
                                evenSum += value
                                evenCount++
                            } else {
                                oddSum += value
                                oddCount++
                            }
                        }
                    }
                    val contrast = abs(evenSum.toFloat() / evenCount - oddSum.toFloat() / oddCount)
                    val score = (contrast / 70f).coerceIn(0f, 1f)
                    if (score > bestScore) {
                        bestScore = score
                        best = BoardRect(left, top, left + cell * 8, top + cell * 8, score)
                    }
                    left += stride
                }
                top += stride
            }
            cell += max(2, cell / 12)
        }
        return if (bestScore >= 0.22f) best else null
    }
}
