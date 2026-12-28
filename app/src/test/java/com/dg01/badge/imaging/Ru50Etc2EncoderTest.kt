package com.dg01.badge.imaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10

class Ru50Etc2EncoderTest {

    @Test
    fun crc16VendorMatchesXmodemStandardVector() {
        // Standard CRC-16/XMODEM check value for ASCII "123456789" is 0x31C3
        val crc = Ru50Encoder.crc16Vendor("123456789".toByteArray(Charsets.US_ASCII))
        assertEquals(0x31C3, crc)
    }

    @Test
    fun ru50HeaderAndSizeMatch360x360Spec() {
        val w = 360
        val h = 360
        assertEquals(64_800, Etc2Encoder.scratchBytes(w, h))

        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val r = (x * 255) / (w - 1)
            val g = (y * 255) / (h - 1)
            val b = ((x + y) * 127) / (w + h - 2)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        val blob = Ru50Encoder.encodeArgbToRu50(pixels, w, h)
        assertEquals(Ru50Encoder.PAYLOAD_OFFSET + 64_800, blob.size)
        assertEquals(65_904, blob.size)

        val bb = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(Ru50Encoder.MAGIC_RU50, bb.getInt(0x00))
        assertEquals(Ru50Encoder.HDR_FLAGS, bb.getInt(0x3C))
        assertEquals(w, bb.getShort(0x44).toInt() and 0xFFFF)
        assertEquals(h, bb.getShort(0x46).toInt() and 0xFFFF)
        assertEquals(64_800, bb.getInt(0x4C))

        // Verify reserved region 0x50..0x44F is zeroed
        for (i in 0x50 until Ru50Encoder.PAYLOAD_OFFSET) {
            assertEquals("Expected zero at offset 0x${i.toString(16)}", 0, blob[i].toInt())
        }

        // Verify payload CRC matches header w1 low 16 bits
        val payload = blob.copyOfRange(Ru50Encoder.PAYLOAD_OFFSET, blob.size)
        val w1 = bb.getInt(0x40)
        val crcP = w1 and 0xFFFF
        val crcH = (w1 ushr 16) and 0xFFFF
        assertEquals(Ru50Encoder.crc16Vendor(payload), crcP)
        assertEquals(
            Ru50Encoder.crc16Vendor(Ru50Encoder.buildHeaderCrcSlice(w, h, payload.size, crcP)),
            crcH
        )
    }

    @Test
    fun etc2RoundTripHasHighPsnrOnGradientAndEdges() {
        val w = 64
        val h = 64
        val src = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val r = if ((x / 8 + y / 8) % 2 == 0) (x * 4).coerceAtMost(255) else 40
            val g = (y * 4).coerceAtMost(255)
            val b = ((63 - x) * 4).coerceAtMost(255)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        val compressed = Etc2Encoder.compressArgb(src, w, h)
        assertEquals(Etc2Encoder.scratchBytes(w, h), compressed.size)

        val decoded = Etc2Encoder.decodeToArgb(compressed, w, h)
        var mseSum = 0.0
        for (i in src.indices) {
            val dr = ((src[i] ushr 16) and 0xFF) - ((decoded[i] ushr 16) and 0xFF)
            val dg = ((src[i] ushr 8) and 0xFF) - ((decoded[i] ushr 8) and 0xFF)
            val db = (src[i] and 0xFF) - (decoded[i] and 0xFF)
            mseSum += (dr * dr + dg * dg + db * db).toDouble()
        }
        val mse = mseSum / (src.size * 3.0)
        val psnr = 10.0 * log10((255.0 * 255.0) / mse.coerceAtLeast(1e-9))
        assertTrue("Expected PSNR > 32 dB, got $psnr dB", psnr > 32.0)
    }

    @Test
    fun solidRgb565EncodingMatchesDg01Ble() {
        val buf = Ru50Encoder.solidRgb565Buffer(4, 4, rgb565 = 0xF800, littleEndian = true)
        assertEquals(32, buf.size)
        assertEquals(0x00, buf[0].toInt() and 0xFF)
        assertEquals(0xF8, buf[1].toInt() and 0xFF)
    }

    @Test
    fun aviEncoderProducesValidRiffMjpgContainer() {
        val frame1 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01, 0x02, 0xFF.toByte(), 0xD9.toByte())
        val frame2 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x03, 0xFF.toByte(), 0xD9.toByte()) // odd length (5B)
        val avi = AviEncoder.buildMjpegAvi(listOf(frame1, frame2), width = 240, height = 240, fps = 8)

        assertEquals("RIFF", avi.copyOfRange(0, 4).decodeToString())
        assertEquals("AVI ", avi.copyOfRange(8, 12).decodeToString())
        val bb = ByteBuffer.wrap(avi).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(avi.size - 8, bb.getInt(4))
        // Expected size: 232 + (6 + 6) + 2*24 = 292 bytes
        assertEquals(292, avi.size)
    }
}
