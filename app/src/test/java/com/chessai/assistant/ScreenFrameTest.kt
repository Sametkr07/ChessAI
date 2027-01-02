package com.chessai.assistant

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ScreenFrameTest {
    @Test
    fun decodesRgbaRowsWithPaddingWithoutMixingPixels() {
        val width = 2
        val height = 2
        val rowStride = 12
        val pixelStride = 4
        val buffer = ByteBuffer.allocate(rowStride * height)

        putRgba(buffer, 0, 0x11, 0x22, 0x33, 0xff)
        putRgba(buffer, 4, 0x44, 0x55, 0x66, 0xff)
        // Bytes 8..11 are row padding and must never become output pixels.
        putRgba(buffer, 12, 0x77, 0x88, 0x99, 0xff)
        putRgba(buffer, 16, 0xaa, 0xbb, 0xcc, 0xff)

        val frame = ScreenFrame.fromPlaneBuffer(width, height, buffer, rowStride, pixelStride)

        assertEquals(listOf(0x112233, 0x445566, 0x778899, 0xaabbcc), frame.rgb.toList())
    }

    @Test
    fun respectsNonZeroBufferPositionAndIgnoresAlpha() {
        val buffer = ByteBuffer.allocate(32)
        buffer.position(3)
        putRgba(buffer, 3, 0x10, 0x20, 0x30, 0x00)
        putRgba(buffer, 7, 0x40, 0x50, 0x60, 0x00)
        putRgba(buffer, 13, 0x70, 0x80, 0x90, 0x00)
        putRgba(buffer, 17, 0xa0, 0xb0, 0xc0, 0x00)
        buffer.position(3)

        val frame = ScreenFrame.fromPlaneBuffer(2, 2, buffer, rowStride = 10, pixelStride = 4)

        assertEquals(listOf(0x102030, 0x405060, 0x708090, 0xa0b0c0), frame.rgb.toList())
    }

    @Test
    fun rejectsRowStrideThatCannotContainTheLastPixel() {
        val buffer = ByteBuffer.allocate(64)
        assertThrows(IllegalArgumentException::class.java) {
            ScreenFrame.fromPlaneBuffer(3, 2, buffer, rowStride = 8, pixelStride = 4)
        }
    }

    @Test
    fun rejectsTruncatedLastImageRowInsteadOfFillingItWithBlack() {
        // The second row's last RGB pixel needs bytes 13..15, so 16 bytes is truncated.
        val buffer = ByteBuffer.allocate(16)
        assertThrows(IllegalArgumentException::class.java) {
            ScreenFrame.fromPlaneBuffer(2, 2, buffer, rowStride = 10, pixelStride = 4)
        }
    }

    @Test
    fun rejectsUnsupportedPixelStride() {
        val buffer = ByteBuffer.allocate(32)
        assertThrows(IllegalArgumentException::class.java) {
            ScreenFrame.fromPlaneBuffer(2, 2, buffer, rowStride = 8, pixelStride = 2)
        }
    }

    private fun putRgba(buffer: ByteBuffer, offset: Int, red: Int, green: Int, blue: Int, alpha: Int) {
        buffer.put(offset, red.toByte())
        buffer.put(offset + 1, green.toByte())
        buffer.put(offset + 2, blue.toByte())
        buffer.put(offset + 3, alpha.toByte())
    }
}
