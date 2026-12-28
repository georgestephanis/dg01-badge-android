package com.dg01.badge.imaging

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * JieLi RU50 resource container builder + RGB565 encoder for Youjie DG01 watchface/image uploads.
 *
 * Mirrors `third_party/bmpconvert_extract/tools/ru50_convert.py` (BmpConvert 1.6.0 header layout
 * and vendor CRC16 nibble table, which is mathematically CRC-16/XMODEM).
 *
 * Note on header reserved area: The RU50 header occupies `0x00..0x4F` followed by a `0x400`-byte
 * zeroed reserved region (`0x50..0x44F`), placing the compressed ETC2 payload at `0x450`.
 */
object Ru50Encoder {

    const val PAYLOAD_OFFSET: Int = 0x450
    const val MAGIC_RU50: Int = 0x30355552 // "RU50" little-endian
    const val HDR_QW_04: Long = 0x0000000100050100L
    const val HDR_QW_10: Long = 0x0000001800000000L
    const val HDR_QW_18: Long = 0x0054000100000030L
    const val HDR_QW_20: Long = 0x0000003C00000000L
    const val HDR_QW_28: Long = 0x0000000000500001L
    const val HDR_QW_30: Long = 0x0000005000000100L
    const val HDR_DW_38: Int = 0x00000400
    const val HDR_FLAGS: Int = 0x00920001

    /**
     * Exact 16-entry vendor CRC16 nibble table from `libjl_bmp_convert.so` (BmpConvert 1.6.0 `.rodata`).
     * Equivalent to CRC-16/XMODEM (poly 0x1021, init 0x0000).
     */
    private val CRC16_NIBBLE_TABLE: IntArray = intArrayOf(
        0x0000, 0x1021, 0x2042, 0x3063,
        0x4084, 0x50A5, 0x60C6, 0x70E7,
        0x8108, 0x9129, 0xA14A, 0xB16B,
        0xC18C, 0xD1AD, 0xE1CE, 0xF1EF
    )

    fun crc16Vendor(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            val v = b.toInt() and 0xFF
            val hi = (v ushr 4) and 0x0F
            val lo = v and 0x0F
            crc = (((crc shl 4) and 0xFFFF) xor CRC16_NIBBLE_TABLE[((crc ushr 12) xor hi) and 0x0F])
            crc = (((crc shl 4) and 0xFFFF) xor CRC16_NIBBLE_TABLE[((crc ushr 12) xor lo) and 0x0F])
        }
        return crc and 0xFFFF
    }

    /** 18-byte header slice fed into `crc16Vendor` to compute `crcHdr`. */
    fun buildHeaderCrcSlice(width: Int, height: Int, payloadLen: Int, crcPayload: Int): ByteArray {
        val bb = ByteBuffer.allocate(0x12).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0x00, HDR_FLAGS)
        bb.putShort(0x04, (width and 0xFFFF).toShort())
        bb.putShort(0x06, (height and 0xFFFF).toShort())
        bb.putInt(0x08, payloadLen)
        bb.putShort(0x0C, (crcPayload and 0xFFFF).toShort())
        bb.putShort(0x0E, 0)
        return bb.array()
    }

    /**
     * Encode ARGB_8888 pixels (`width * height`) into a complete RU50 binary blob
     * (1,104-byte header + ETC2 RGB8 payload).
     */
    fun encodeArgbToRu50(argb: IntArray, width: Int, height: Int): ByteArray {
        val etc2Payload = Etc2Encoder.compressArgb(argb, width, height)
        return buildRu50Blob(width, height, etc2Payload)
    }

    /** Wrap a pre-compressed ETC2 RGB8 payload into an RU50 container with valid CRC16 fields. */
    fun buildRu50Blob(width: Int, height: Int, payload: ByteArray): ByteArray {
        val crcPayload = crc16Vendor(payload)
        val crcHdr = crc16Vendor(buildHeaderCrcSlice(width, height, payload.size, crcPayload))

        val total = PAYLOAD_OFFSET + payload.size
        val out = ByteArray(total)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)

        bb.putInt(0x00, MAGIC_RU50)
        bb.putLong(0x04, HDR_QW_04)
        bb.putInt(0x0C, 0)
        bb.putLong(0x10, HDR_QW_10)
        bb.putLong(0x18, HDR_QW_18)
        bb.putLong(0x20, HDR_QW_20)
        bb.putLong(0x28, HDR_QW_28)
        bb.putLong(0x30, HDR_QW_30)
        bb.putInt(0x38, HDR_DW_38)

        val w0 = HDR_FLAGS
        val w1 = ((crcHdr and 0xFFFF) shl 16) or (crcPayload and 0xFFFF)
        bb.putInt(0x3C, w0)
        bb.putInt(0x40, w1)
        bb.putShort(0x44, (width and 0xFFFF).toShort())
        bb.putShort(0x46, (height and 0xFFFF).toShort())
        bb.putInt(0x48, 0)
        bb.putInt(0x4C, payload.size)
        // 0x50..0x44F (0x400 bytes) remain zero-filled

        payload.copyInto(out, destinationOffset = PAYLOAD_OFFSET)
        return out
    }

    /**
     * Encode ARGB_8888 pixels into raw row-major RGB565 bytes (`width * height * 2`).
     * Default `littleEndian = true` matches `dg01-ble`'s `solid_rgb565_buffer`.
     */
    fun encodeArgbToRgb565(argb: IntArray, width: Int, height: Int, littleEndian: Boolean = true): ByteArray {
        val n = width * height
        val out = ByteArray(n * 2)
        for (i in 0 until n) {
            val px = argb[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val rgb565 = ((r and 0xF8) shl 8) or ((g and 0xFC) shl 3) or (b ushr 3)
            if (littleEndian) {
                out[i * 2] = (rgb565 and 0xFF).toByte()
                out[i * 2 + 1] = ((rgb565 ushr 8) and 0xFF).toByte()
            } else {
                out[i * 2] = ((rgb565 ushr 8) and 0xFF).toByte()
                out[i * 2 + 1] = (rgb565 and 0xFF).toByte()
            }
        }
        return out
    }

    /** Solid RGB565 test buffer (`0xF800` = pure red by default). */
    fun solidRgb565Buffer(width: Int, height: Int, rgb565: Int = 0xF800, littleEndian: Boolean = true): ByteArray {
        val n = width * height
        val out = ByteArray(n * 2)
        val b0 = if (littleEndian) (rgb565 and 0xFF).toByte() else ((rgb565 ushr 8) and 0xFF).toByte()
        val b1 = if (littleEndian) ((rgb565 ushr 8) and 0xFF).toByte() else (rgb565 and 0xFF).toByte()
        for (i in 0 until n) {
            out[i * 2] = b0
            out[i * 2 + 1] = b1
        }
        return out
    }
}
