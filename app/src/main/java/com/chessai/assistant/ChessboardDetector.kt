package com.chessai.assistant

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import java.util.Random

/**
 * Scene-aware chessboard localization.
 *
 * Replaces the old single-scale scan with the two-stage ChessTal strategy (MIT):
 * border-constrained gradient fitting, then dominant-square-colour matched
 * filtering for full screenshots. A full-resolution corner-colour objective
 * refines the grid. This class detects geometry only; it does not classify pieces.
 */
object ChessboardDetector {
    enum class Method { BORDER_GRADIENT, SCENE_SEARCH }

    data class BoardGrid(
        val xLines: DoubleArray,
        val yLines: DoubleArray,
        val confidence: Float,
        val method: Method
    ) {
        fun isStableWith(other: BoardGrid, tolerancePx: Double = 4.0): Boolean {
            if (xLines.size != 9 || yLines.size != 9 ||
                other.xLines.size != 9 || other.yLines.size != 9) return false
            for (i in 0..8) {
                if (abs(xLines[i] - other.xLines[i]) > tolerancePx) return false
                if (abs(yLines[i] - other.yLines[i]) > tolerancePx) return false
            }
            return true
        }

        val left: Double get() = xLines.first()
        val top: Double get() = yLines.first()
        val right: Double get() = xLines.last()
        val bottom: Double get() = yLines.last()
    }

    private const val WORK_MAX_DIM = 220
    private const val BORDER_FRACTION = 0.08
    private const val BORDER_TRUST_SCORE = 1.0
    private const val MIN_SCENE_SCORE = 0.60
    private const val COLOR_DISTANCE_SQUARED = 900.0

    private data class CoarseCandidate(val density: Double, val cell: Int, val x: Int, val y: Int)
    private data class Quad(val x: Double, val y: Double, val cell: Double, val score: Double)
    private data class SceneCandidate(val x: Double, val y: Double, val cell: Double, val scaleFactor: Int)

    fun detect(frame: ScreenFrame): BoardGrid? {
        if (frame.width < 160 || frame.height < 160) return null

        val phaseOne = borderGrid(frame)
        val phaseOneScore = phaseOne?.let { checkerScore(frame, it.xLines, it.yLines) } ?: 0.0
        if (phaseOne != null &&
            phaseOneScore >= BORDER_TRUST_SCORE &&
            hasSquareGeometry(phaseOne.xLines, phaseOne.yLines)
        ) {
            return phaseOne.copy(confidence = quality(phaseOneScore), method = Method.BORDER_GRADIENT)
        }

        val located = locateInScene(frame) ?: return null
        val refined = refineAtFullResolution(frame, located) ?: return null
        val finalScore = checkerScore(frame, refined.first, refined.second)
        if (finalScore < MIN_SCENE_SCORE || finalScore <= phaseOneScore) return null
        if (!hasSquareGeometry(refined.first, refined.second)) return null

        return BoardGrid(
            xLines = refined.first,
            yLines = refined.second,
            confidence = quality(finalScore),
            method = Method.SCENE_SEARCH
        )
    }

    private fun quality(score: Double): Float =
        (score / (score + 1.0)).coerceIn(0.0, 1.0).toFloat()

    private fun hasSquareGeometry(xLines: DoubleArray, yLines: DoubleArray): Boolean {
        if (xLines.size != 9 || yLines.size != 9) return false
        val xSteps = DoubleArray(8) { xLines[it + 1] - xLines[it] }
        val ySteps = DoubleArray(8) { yLines[it + 1] - yLines[it] }
        if (xSteps.any { it < 12.0 } || ySteps.any { it < 12.0 }) return false
        val xMean = xSteps.average()
        val yMean = ySteps.average()
        if (xMean <= 0.0 || yMean <= 0.0) return false
        if (abs(xMean - yMean) / max(xMean, yMean) > 0.12) return false
        val xSpread = xSteps.maxOrNull()!! - xSteps.minOrNull()!!
        val ySpread = ySteps.maxOrNull()!! - ySteps.minOrNull()!!
        return xSpread / xMean < 0.08 && ySpread / yMean < 0.08
    }

    /** Level 1: fit nine equally spaced lines near the frame borders. */
    private fun borderGrid(frame: ScreenFrame): BoardGrid? {
        val horizontalProfile = gradientProfile(frame.gray, frame.width, frame.height, true)
        val verticalProfile = gradientProfile(frame.gray, frame.width, frame.height, false)
        val yFit = fitBorderLines(horizontalProfile, frame.height) ?: return null
        val xFit = fitBorderLines(verticalProfile, frame.width) ?: return null
        return BoardGrid(xFit, yFit, 0f, Method.BORDER_GRADIENT)
    }

    private fun gradientProfile(gray: ByteArray, width: Int, height: Int, horizontalLines: Boolean): DoubleArray {
        val count = if (horizontalLines) height - 1 else width - 1
        val profile = DoubleArray(count)
        if (horizontalLines) {
            for (y in 0 until height - 1) {
                var sum = 0L
                val row = y * width
                val next = row + width
                for (x in 0 until width) {
                    sum += abs((gray[next + x].toInt() and 0xff) - (gray[row + x].toInt() and 0xff))
                }
                profile[y] = sum.toDouble()
            }
        } else {
            for (x in 0 until width - 1) {
                var sum = 0L
                for (y in 0 until height) {
                    val row = y * width
                    sum += abs((gray[row + x + 1].toInt() and 0xff) - (gray[row + x].toInt() and 0xff))
                }
                profile[x] = sum.toDouble()
            }
        }
        val maxValue = profile.maxOrNull() ?: 0.0
        if (maxValue > 0.0) for (i in profile.indices) profile[i] /= maxValue
        return profile
    }

    private fun fitBorderLines(profile: DoubleArray, dimension: Int): DoubleArray? {
        if (profile.size < 16) return null
        val margin = max(1, (BORDER_FRACTION * dimension).roundToInt())
        var bestScore = Double.NEGATIVE_INFINITY
        var best: DoubleArray? = null
        for (start in 0..margin) {
            for (end in (dimension - margin)..dimension) {
                val step = (end - start) / 8.0
                if (step < 2.0) continue
                var score = 0.0
                for (i in 1..7) {
                    // profile[p - 1] is the transition between source rows/columns
                    // p-1 and p. The outer board edges may coincide with the image
                    // boundary and therefore have no in-frame gradient sample.
                    val boundary = (start + i * step).roundToInt()
                    val gradientIndex = boundary - 1
                    if (gradientIndex in profile.indices) score += profile[gradientIndex]
                }
                if (score > bestScore) {
                    bestScore = score
                    best = DoubleArray(9) { start + it * step }
                }
            }
        }
        return best
    }

    /** Level 2: find a board embedded in a larger screenshot or UI scene. */
    private fun locateInScene(frame: ScreenFrame): SceneCandidate? {
        val scaleFactor = max(1, (max(frame.width, frame.height).toDouble() / WORK_MAX_DIM).roundToInt())
        val smallWidth = max(8, frame.width / scaleFactor)
        val smallHeight = max(8, frame.height / scaleFactor)
        val small = resizeArea(frame, smallWidth, smallHeight)
        val smallGray = IntArray(small.gray.size) { small.gray[it].toInt() and 0xff }
        val smallGrayIntegral = integral(smallGray, smallWidth, smallHeight)
        val dominant = dominantSquareColors(small.rgb) ?: return null

        val colorMap = IntArray(small.rgb.size)
        for (i in colorMap.indices) {
            val pixel = small.rgb[i]
            val red = ((pixel shr 16) and 0xff).toDouble()
            val green = ((pixel shr 8) and 0xff).toDouble()
            val blue = (pixel and 0xff).toDouble()
            val da = colorDistanceSquared(red, green, blue, dominant.first)
            val db = colorDistanceSquared(red, green, blue, dominant.second)
            colorMap[i] = when {
                db < COLOR_DISTANCE_SQUARED -> -1
                da < COLOR_DISTANCE_SQUARED -> 1
                else -> 0
            }
        }

        var coarse: CoarseCandidate? = null
        val maxCell = min(smallWidth, smallHeight) / 8
        for (cell in 3..maxCell) {
            val response = checkerResponse(colorMap, smallWidth, smallHeight, cell)
            val responseIntegral = integralLong(response, smallWidth, smallHeight)
            val window = cell * 8
            if (window > smallWidth || window > smallHeight) continue
            val stepX = max(1, window / 10)
            val stepY = max(1, window / 10)
            var y = 0
            while (y + window <= smallHeight) {
                var x = 0
                while (x + window <= smallWidth) {
                    val total = boxSum(responseIntegral, smallWidth, smallHeight,
                        x, y, x + window, y + window)
                    val density = total.toDouble() / (window.toDouble() * window)
                    if (coarse == null || density > coarse!!.density) {
                        coarse = CoarseCandidate(density, cell, x, y)
                    }
                    x += stepX
                }
                y += stepY
            }
        }
        val seed = coarse ?: return null
        if (seed.density <= 0.0) return null

        val best = findFineGrid(smallGrayIntegral, smallWidth, smallHeight, seed) ?: return null
        return SceneCandidate(
            x = best.x * scaleFactor,
            y = best.y * scaleFactor,
            cell = best.cell * scaleFactor,
            scaleFactor = scaleFactor
        )
    }

    private fun colorDistanceSquared(r: Double, g: Double, b: Double, center: DoubleArray): Double {
        val dr = r - center[0]
        val dg = g - center[1]
        val db = b - center[2]
        return dr * dr + dg * dg + db * db
    }

    /** Deterministic four-cluster k-means; return the two most common centers. */
    private fun dominantSquareColors(pixels: IntArray): Pair<DoubleArray, DoubleArray>? {
        if (pixels.isEmpty()) return null
        var bestCenters: Array<DoubleArray>? = null
        var bestCounts: IntArray? = null
        var bestCompactness = Double.POSITIVE_INFINITY

        for (attempt in 0..2) {
            val random = Random(42L + attempt)
            val centers = Array(4) { DoubleArray(3) }
            val first = random.nextInt(pixels.size)
            centers[0] = rgbComponents(pixels[first])
            val minDistances = DoubleArray(pixels.size) { i ->
                val point = rgbComponents(pixels[i])
                colorDistanceSquared(point[0], point[1], point[2], centers[0])
            }
            for (k in 1 until 4) {
                val total = minDistances.sum()
                val chosen = if (total <= 0.0) random.nextInt(pixels.size) else {
                    var target = random.nextDouble() * total
                    var index = pixels.lastIndex
                    for (i in minDistances.indices) {
                        target -= minDistances[i]
                        if (target <= 0.0) { index = i; break }
                    }
                    index
                }
                centers[k] = rgbComponents(pixels[chosen])
                for (i in pixels.indices) {
                    val point = rgbComponents(pixels[i])
                    minDistances[i] = min(
                        minDistances[i],
                        colorDistanceSquared(point[0], point[1], point[2], centers[k])
                    )
                }
            }

            val labels = IntArray(pixels.size)
            var counts = IntArray(4)
            repeat(10) {
                val sums = Array(4) { DoubleArray(3) }
                counts = IntArray(4)
                for (i in pixels.indices) {
                    val point = rgbComponents(pixels[i])
                    var nearest = 0
                    var nearestDistance = Double.POSITIVE_INFINITY
                    for (k in 0..3) {
                        val distance = colorDistanceSquared(point[0], point[1], point[2], centers[k])
                        if (distance < nearestDistance) { nearestDistance = distance; nearest = k }
                    }
                    labels[i] = nearest
                    counts[nearest]++
                    for (channel in 0..2) sums[nearest][channel] += point[channel]
                }
                var maxShift = 0.0
                for (k in 0..3) {
                    if (counts[k] == 0) continue
                    for (channel in 0..2) {
                        val next = sums[k][channel] / counts[k]
                        maxShift = max(maxShift, abs(next - centers[k][channel]))
                        centers[k][channel] = next
                    }
                }
                // Deliberately complete the fixed, deterministic iteration count.
                if (maxShift < 1.0) return@repeat
            }

            var compactness = 0.0
            counts = IntArray(4)
            for (i in pixels.indices) {
                val point = rgbComponents(pixels[i])
                var nearest = 0
                var nearestDistance = Double.POSITIVE_INFINITY
                for (k in 0..3) {
                    val distance = colorDistanceSquared(point[0], point[1], point[2], centers[k])
                    if (distance < nearestDistance) { nearestDistance = distance; nearest = k }
                }
                counts[nearest]++
                compactness += nearestDistance
            }
            if (compactness < bestCompactness) {
                bestCompactness = compactness
                bestCenters = Array(4) { centers[it].copyOf() }
                bestCounts = counts.copyOf()
            }
        }

        val finalCenters = bestCenters ?: return null
        val finalCounts = bestCounts ?: return null
        val order = (0..3).sortedByDescending { finalCounts[it] }
        if (finalCounts[order[0]] == 0 || finalCounts[order[1]] == 0) return null
        val first = finalCenters[order[0]]
        val second = finalCenters[order[1]]
        if (colorDistanceSquared(first[0], first[1], first[2], second) < 64.0) return null
        return first to second
    }

    private fun rgbComponents(pixel: Int): DoubleArray = doubleArrayOf(
        ((pixel shr 16) and 0xff).toDouble(),
        ((pixel shr 8) and 0xff).toDouble(),
        (pixel and 0xff).toDouble()
    )

    private fun resizeArea(source: ScreenFrame, newWidth: Int, newHeight: Int): ScreenFrame {
        val pixels = IntArray(newWidth * newHeight)
        val scaleX = source.width.toDouble() / newWidth
        val scaleY = source.height.toDouble() / newHeight
        for (dy in 0 until newHeight) {
            val y0 = dy * scaleY
            val y1 = (dy + 1) * scaleY
            for (dx in 0 until newWidth) {
                val x0 = dx * scaleX
                val x1 = (dx + 1) * scaleX
                var sumR = 0.0
                var sumG = 0.0
                var sumB = 0.0
                for (sy in floor(y0).toInt() until ceil(y1).toInt()) {
                    if (sy !in 0 until source.height) continue
                    val wy = min(y1, sy + 1.0) - max(y0, sy.toDouble())
                    if (wy <= 0.0) continue
                    for (sx in floor(x0).toInt() until ceil(x1).toInt()) {
                        if (sx !in 0 until source.width) continue
                        val wx = min(x1, sx + 1.0) - max(x0, sx.toDouble())
                        if (wx <= 0.0) continue
                        val weight = wx * wy
                        val pixel = source.rgb[sy * source.width + sx]
                        sumR += ((pixel shr 16) and 0xff) * weight
                        sumG += ((pixel shr 8) and 0xff) * weight
                        sumB += (pixel and 0xff) * weight
                    }
                }
                val divisor = scaleX * scaleY
                val red = (sumR / divisor).roundToInt().coerceIn(0, 255)
                val green = (sumG / divisor).roundToInt().coerceIn(0, 255)
                val blue = (sumB / divisor).roundToInt().coerceIn(0, 255)
                pixels[dy * newWidth + dx] = (red shl 16) or (green shl 8) or blue
            }
        }
        return ScreenFrame.fromRgb(newWidth, newHeight, pixels)
    }

    private fun findFineGrid(grayIntegral: LongArray, width: Int, height: Int, coarse: CoarseCandidate): Quad? {
        val stop = coarse.cell * 1.2 + 0.5
        var best: Quad? = null
        var cell = coarse.cell * 0.8
        while (cell <= stop + 1e-9) {
            val margin = coarse.cell
            val xStart = max(0, coarse.x - margin)
            val xEnd = coarse.x + margin
            val yStart = max(0, coarse.y - margin)
            val yEnd = coarse.y + margin
            for (y in yStart..yEnd) for (x in xStart..xEnd) {
                val score = fastCellScore(grayIntegral, width, height, x, y, cell)
                if (score > 0.0 && (best == null || score > best!!.score)) {
                    best = Quad(x.toDouble(), y.toDouble(), cell, score)
                }
            }
            cell += 0.5
        }
        return best
    }

    private fun fastCellScore(
        grayIntegral: LongArray,
        width: Int,
        height: Int,
        originX: Int,
        originY: Int,
        cell: Double
    ): Double {
        val x1 = (originX + 8.0 * cell).roundToInt()
        val y1 = (originY + 8.0 * cell).roundToInt()
        if (originX < 0 || originY < 0 || x1 > width || y1 > height || x1 - originX < 8 || y1 - originY < 8) return -1.0
        val even = DoubleArray(32)
        val odd = DoubleArray(32)
        var evenIndex = 0
        var oddIndex = 0
        for (row in 0 until 8) {
            val sy = (originY + row * cell).roundToInt()
            val ey = (originY + (row + 1) * cell).roundToInt()
            for (col in 0 until 8) {
                val sx = (originX + col * cell).roundToInt()
                val ex = (originX + (col + 1) * cell).roundToInt()
                val area = max(1, ex - sx) * max(1, ey - sy)
                val mean = boxSum(grayIntegral, width, height, sx, sy, ex, ey).toDouble() / area
                if ((row + col) % 2 == 0) even[evenIndex++] = mean else odd[oddIndex++] = mean
            }
        }
        return parityScore(even, odd)
    }

    /** Full-resolution fractional-pixel refinement against the 4 background corners of every square. */
    private fun refineAtFullResolution(frame: ScreenFrame, seed: SceneCandidate): Pair<DoubleArray, DoubleArray>? {
        val gray = IntArray(frame.gray.size) { frame.gray[it].toInt() and 0xff }
        val grayIntegral = integral(gray, frame.width, frame.height)
        val radius = max(3, seed.scaleFactor + 1)
        val xFrom = max(0, floor(seed.x - radius).toInt())
        val xTo = min(frame.width - 1, ceil(seed.x + radius).toInt())
        val yFrom = max(0, floor(seed.y - radius).toInt())
        val yTo = min(frame.height - 1, ceil(seed.y + radius).toInt())
        val cellRadius = max(1.0, seed.scaleFactor * 0.6)
        val cellFrom = max(12.0, seed.cell - cellRadius)
        val cellTo = seed.cell + cellRadius
        var bestScore = Double.NEGATIVE_INFINITY
        var bestX = seed.x
        var bestY = seed.y
        var bestCell = seed.cell

        var cell = cellFrom
        while (cell <= cellTo + 1e-9) {
            if (8.0 * cell <= min(frame.width, frame.height).toDouble()) {
                for (y in yFrom..yTo) {
                    if (y + 8.0 * cell > frame.height) continue
                    for (x in xFrom..xTo) {
                        if (x + 8.0 * cell > frame.width) continue
                        val score = cornerCheckerScore(grayIntegral, frame.width, frame.height, x.toDouble(), y.toDouble(), cell)
                        if (score > bestScore) {
                            bestScore = score
                            bestX = x.toDouble()
                            bestY = y.toDouble()
                            bestCell = cell
                        }
                    }
                }
            }
            cell += 0.25
        }
        if (!bestScore.isFinite() || bestScore < MIN_SCENE_SCORE) return null
        return DoubleArray(9) { bestX + it * bestCell } to DoubleArray(9) { bestY + it * bestCell }
    }

    private fun checkerScore(frame: ScreenFrame, xLines: DoubleArray, yLines: DoubleArray): Double {
        val gray = IntArray(frame.gray.size) { frame.gray[it].toInt() and 0xff }
        val grayIntegral = integral(gray, frame.width, frame.height)
        val groups = Array(2) { DoubleArray(32) }
        val indexes = intArrayOf(0, 0)
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val x1 = xLines[col].roundToInt()
                val x2 = xLines[col + 1].roundToInt()
                val y1 = yLines[row].roundToInt()
                val y2 = yLines[row + 1].roundToInt()
                if (x1 < 0 || y1 < 0 || x2 > frame.width || y2 > frame.height || x2 <= x1 || y2 <= y1) return 0.0
                val group = (row + col) % 2
                groups[group][indexes[group]++] = cornerBackground(grayIntegral, frame.width, frame.height, x1, y1, x2, y2)
            }
        }
        return parityScore(groups[0], groups[1])
    }

    private fun cornerCheckerScore(
        grayIntegral: LongArray,
        width: Int,
        height: Int,
        originX: Double,
        originY: Double,
        cell: Double
    ): Double {
        val groups = Array(2) { DoubleArray(32) }
        val indexes = intArrayOf(0, 0)
        for (row in 0 until 8) {
            val y1 = (originY + row * cell).roundToInt()
            val y2 = (originY + (row + 1) * cell).roundToInt()
            for (col in 0 until 8) {
                val x1 = (originX + col * cell).roundToInt()
                val x2 = (originX + (col + 1) * cell).roundToInt()
                val group = (row + col) % 2
                groups[group][indexes[group]++] = cornerBackground(grayIntegral, width, height, x1, y1, x2, y2)
            }
        }
        return parityScore(groups[0], groups[1])
    }

    private fun cornerBackground(
        grayIntegral: LongArray,
        width: Int,
        height: Int,
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int
    ): Double {
        val patchWidth = max(1, (x2 - x1) / 5)
        val patchHeight = max(1, (y2 - y1) / 5)
        val corners = doubleArrayOf(
            boxMean(grayIntegral, width, height, x1, y1, x1 + patchWidth, y1 + patchHeight),
            boxMean(grayIntegral, width, height, x2 - patchWidth, y1, x2, y1 + patchHeight),
            boxMean(grayIntegral, width, height, x1, y2 - patchHeight, x1 + patchWidth, y2),
            boxMean(grayIntegral, width, height, x2 - patchWidth, y2 - patchHeight, x2, y2)
        )
        corners.sort()
        return (corners[1] + corners[2]) / 2.0
    }

    private fun boxMean(
        integral: LongArray, width: Int, height: Int,
        x1: Int, y1: Int, x2: Int, y2: Int
    ): Double {
        val left = x1.coerceIn(0, width)
        val right = x2.coerceIn(0, width)
        val top = y1.coerceIn(0, height)
        val bottom = y2.coerceIn(0, height)
        val area = (right - left) * (bottom - top)
        if (area <= 0) return 0.0
        return boxSum(integral, width, height, left, top, right, bottom).toDouble() / area
    }

    private fun parityScore(first: DoubleArray, second: DoubleArray): Double {
        val firstMean = first.average()
        val secondMean = second.average()
        val firstStd = kotlin.math.sqrt(first.sumOf { (it - firstMean) * (it - firstMean) } / first.size)
        val secondStd = kotlin.math.sqrt(second.sumOf { (it - secondMean) * (it - secondMean) } / second.size)
        return abs(firstMean - secondMean) / (firstStd + secondStd + 1.0)
    }

    private fun checkerResponse(map: IntArray, width: Int, height: Int, cell: Int): LongArray {
        val mapIntegral = integral(map, width, height)
        val result = LongArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val aa = boxSum(mapIntegral, width, height, x, y, x + cell, y + cell)
                val bb = boxSum(mapIntegral, width, height, x - cell, y - cell, x, y)
                val ab = boxSum(mapIntegral, width, height, x - cell, y, x, y + cell)
                val ba = boxSum(mapIntegral, width, height, x, y - cell, x + cell, y)
                result[y * width + x] = abs(aa + bb - ab - ba)
            }
        }
        return result
    }

    private fun integral(values: IntArray, width: Int, height: Int): LongArray {
        val stride = width + 1
        val result = LongArray((width + 1) * (height + 1))
        for (y in 0 until height) {
            var rowSum = 0L
            for (x in 0 until width) {
                rowSum += values[y * width + x].toLong()
                result[(y + 1) * stride + x + 1] = result[y * stride + x + 1] + rowSum
            }
        }
        return result
    }

    private fun integralLong(values: LongArray, width: Int, height: Int): LongArray {
        val stride = width + 1
        val result = LongArray((width + 1) * (height + 1))
        for (y in 0 until height) {
            var rowSum = 0L
            for (x in 0 until width) {
                rowSum += values[y * width + x]
                result[(y + 1) * stride + x + 1] = result[y * stride + x + 1] + rowSum
            }
        }
        return result
    }

    private fun boxSum(
        integral: LongArray, width: Int, height: Int,
        x1: Int, y1: Int, x2: Int, y2: Int
    ): Long {
        val left = x1.coerceIn(0, width)
        val right = x2.coerceIn(0, width)
        val top = y1.coerceIn(0, height)
        val bottom = y2.coerceIn(0, height)
        if (right <= left || bottom <= top) return 0L
        val stride = width + 1
        return integral[bottom * stride + right] -
            integral[top * stride + right] -
            integral[bottom * stride + left] +
            integral[top * stride + left]
    }
}
