package com.chessai.assistant

import android.media.Image
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Experimental checkerboard-region proposal.
 * Searches cell sizes that can fit an 8x8 board across the screen width,
 * then scores the alternating-square luminance pattern.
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

        // A full-width 8x8 board has cells close to width/8. Search a bounded range.
        val base = min(width, height)
        val minCell = max(18, (base * 0.085f).toInt())
        val maxCell = min(width / 8, (base * 0.125f).toInt())
        if (maxCell < minCell) return null

        var best: BoardRect? = null
        var bestScore = 0f
        var cell = minCell
        while (cell <= maxCell) {
            val positionStep = max(12, cell / 2)
            val inset = max(3, cell / 4)
            var top = 0
            while (top + cell * 8 <= height) {
                var left = 0
                while (left + cell * 8 <= width) {
                    var even = 0L
                    var odd = 0L
                    var evenCount = 0
                    var oddCount = 0
                    var adjacentDifference = 0L
                    var adjacentCount = 0
                    for (row in 0 until 8) {
                        for (col in 0 until 8) {
                            val x = left + col * cell + cell / 2
                            val y = top + row * cell + cell / 2
                            val value = (
                                gray(x, y) +
                                gray(x - inset, y - inset) +
                                gray(x + inset, y - inset) +
                                gray(x - inset, y + inset) +
                                gray(x + inset, y + inset)
                            ) / 5
                            if ((row + col) % 2 == 0) { even += value; evenCount++ }
                            else { odd += value; oddCount++ }
                            if (col < 7) {
                                val nx = x + cell
                                adjacentDifference += abs(value - gray(nx, y))
                                adjacentCount++
                            }
                        }
                    }
                    val contrast = abs(even.toFloat() / evenCount - odd.toFloat() / oddCount)
                    val edgeContrast = adjacentDifference.toFloat() / adjacentCount.coerceAtLeast(1)
                    // Both checker parity contrast and neighbouring-square changes are required.
                    val score = ((contrast * 0.75f + edgeContrast * 0.25f) / 60f).coerceIn(0f, 1f)
                    if (score > bestScore) {
                        bestScore = score
                        best = BoardRect(left, top, left + cell * 8, top + cell * 8, score)
                    }
                    left += positionStep
                }
                top += positionStep
            }
            cell += max(3, cell / 10)
        }
        return if (bestScore >= 0.32f) best else null
    }
}
