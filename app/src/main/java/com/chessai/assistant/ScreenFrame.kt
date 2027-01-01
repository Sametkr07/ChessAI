package com.chessai.assistant

import android.media.Image
import java.nio.ByteBuffer

/**
 * Immutable, tightly packed RGB/grayscale snapshot of one MediaProjection frame.
 *
 * MediaProjection images often have row padding. All downstream vision code uses
 * this normalized frame so no detector/classifier can accidentally mix rowStride,
 * pixelStride, Bitmap density or view coordinates.
 */
class ScreenFrame private constructor(
    val width: Int,
    val height: Int,
    /** 0x00RRGGBB, row-major. */
    val rgb: IntArray,
    /** Unsigned grayscale byte values, row-major. */
    val gray: ByteArray
) {
    init {
        require(width > 0 && height > 0)
        require(rgb.size == width * height)
        require(gray.size == width * height)
    }

    fun grayAt(x: Int, y: Int): Int = gray[y * width + x].toInt() and 0xff

    companion object {
        /** Copies an Image using its actual rowStride and pixelStride. */
        fun fromImage(image: Image): ScreenFrame {
            val plane = image.planes.firstOrNull()
                ?: throw IllegalArgumentException("MediaProjection image has no planes")
            return fromPlaneBuffer(
                width = image.width,
                height = image.height,
                buffer = plane.buffer,
                rowStride = plane.rowStride,
                pixelStride = plane.pixelStride
            )
        }

        /**
         * Platform-independent decoder used by fromImage and unit tests.
         *
         * The input buffer's current position is respected. Incomplete or
         * inconsistent row layouts are rejected rather than silently converted
         * into black pixels, which could create false board detections.
         */
        internal fun fromPlaneBuffer(
            width: Int,
            height: Int,
            buffer: ByteBuffer,
            rowStride: Int,
            pixelStride: Int
        ): ScreenFrame {
            require(width > 0 && height > 0) { "Image dimensions must be positive" }
            require(pixelStride >= 3) { "Unsupported screen pixel stride: $pixelStride" }

            val source = buffer.duplicate()
            val base = source.position().toLong()
            val limit = source.limit().toLong()
            val rowBytesRequired = (width - 1L) * pixelStride + 3L
            require(rowStride.toLong() >= rowBytesRequired) {
                "Row stride $rowStride is smaller than required $rowBytesRequired"
            }

            val finalByteExclusive = base +
                (height - 1L) * rowStride +
                (width - 1L) * pixelStride + 3L
            require(finalByteExclusive <= limit) {
                "Image plane is truncated: needs byte $finalByteExclusive, limit is $limit"
            }
            require(width.toLong() * height <= Int.MAX_VALUE) {
                "Image dimensions exceed supported pixel count"
            }

            val pixelCount = width * height
            val rgb = IntArray(pixelCount)
            val gray = ByteArray(pixelCount)

            for (y in 0 until height) {
                val rowStart = base + y.toLong() * rowStride
                for (x in 0 until width) {
                    val offset = (rowStart + x.toLong() * pixelStride).toInt()
                    val outIndex = y * width + x
                    val red = source.get(offset).toInt() and 0xff
                    val green = source.get(offset + 1).toInt() and 0xff
                    val blue = source.get(offset + 2).toInt() and 0xff

                    rgb[outIndex] = (red shl 16) or (green shl 8) or blue
                    gray[outIndex] =
                        ((299 * red + 587 * green + 114 * blue + 500) / 1000).toByte()
                }
            }
            return ScreenFrame(width, height, rgb, gray)
        }

        /** Test/support constructor from tightly packed 0x00RRGGBB pixels. */
        fun fromRgb(width: Int, height: Int, pixels: IntArray): ScreenFrame {
            require(width > 0 && height > 0)
            require(pixels.size == width * height)
            val rgb = pixels.copyOf()
            val gray = ByteArray(rgb.size)
            for (i in rgb.indices) {
                val value = rgb[i]
                val red = (value shr 16) and 0xff
                val green = (value shr 8) and 0xff
                val blue = value and 0xff
                gray[i] = ((299 * red + 587 * green + 114 * blue + 500) / 1000).toByte()
            }
            return ScreenFrame(width, height, rgb, gray)
        }
    }
}
