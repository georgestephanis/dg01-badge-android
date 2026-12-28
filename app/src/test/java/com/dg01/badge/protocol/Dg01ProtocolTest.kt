package com.dg01.badge.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Dg01ProtocolTest {

    @Test
    fun findMeMatchesApkCapture() {
        val frame = Dg01Protocol.buildFindMe(true)
        assertArrayEquals(
            byteArrayOf(0xCD.toByte(), 0x00, 0x06, 0x12, 0x01, 0x0B, 0x00, 0x01, 0x01),
            frame
        )
    }

    @Test
    fun syncTimeBitPackingMatchesApk() {
        // 2000-01-01 00:00:00 -> packed = 0x00420000
        val frame = Dg01Protocol.buildSyncTime(2000, 1, 1, 0, 0, 0)
        assertEquals(12, frame.size)
        assertArrayEquals(
            byteArrayOf(0xCD.toByte(), 0x00, 0x09, 0x12, 0x01, 0x01, 0x00, 0x04, 0x00, 0x42, 0x00, 0x00),
            frame
        )
    }

    @Test
    fun noValueFramesMatchApk() {
        assertArrayEquals(
            byteArrayOf(0xCD.toByte(), 0x00, 0x05, 0x1A, 0x01, 0x10, 0x00, 0x00),
            Dg01Protocol.buildGetInfoByKey(16)
        )
        assertArrayEquals(
            byteArrayOf(0xCD.toByte(), 0x00, 0x05, 0x23, 0x01, 0x01, 0x00, 0x00),
            Dg01Protocol.buildGetFileSendStatus()
        )
    }

    @Test
    fun extendedDialStartMatchesUpload2Capture() {
        val frame = Dg01Protocol.buildDialStartExtended(
            fileLength = 0x0001_FE94,
            fontPos = 0,
            custom = false,
            mid4 = Dg01Protocol.DEFAULT_EXTENDED_MID4,
            r = 255,
            g = 255,
            b = 255
        )
        assertArrayEquals(
            byteArrayOf(
                0xCD.toByte(), 0x00, 0x16, 0x1F, 0x01, 0x02, 0x00, 0x11,
                0x00, 0x00, 0x15, 0xA2.toByte(), 0x00, 0x08,
                0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                0x00, 0x01, 0xFE.toByte(), 0x94.toByte(),
                0x00, 0x00, 0x00, 0x00
            ),
            frame
        )
    }

    @Test
    fun dialFinishSupportsSumOnlyAndLegacyLengthPlusSum() {
        val file = byteArrayOf(1, 2, 3, 10)
        val sumOnly = Dg01Protocol.buildDialFinish(file, sumOnly = true)
        assertEquals(12, sumOnly.size)
        assertArrayEquals(byteArrayOf(0x00, 0x00, 0x00, 16), sumOnly.copyOfRange(8, 12))

        val lenAndSum = Dg01Protocol.buildDialFinish(file, sumOnly = false)
        assertEquals(16, lenAndSum.size)
        assertArrayEquals(byteArrayOf(0x00, 0x00, 0x00, 4), lenAndSum.copyOfRange(8, 12))
        assertArrayEquals(byteArrayOf(0x00, 0x00, 0x00, 16), lenAndSum.copyOfRange(12, 16))
    }

    @Test
    fun dialChunkChecksumMatchesSpec() {
        val chunk = byteArrayOf(0x10, 0x20, 0x30)
        val frame = Dg01Protocol.buildDialFileChunk(seq = 1, chunk = chunk)
        // seq = 0x00 0x01, chunk = 0x10 0x20 0x30 -> sum = 0x0061
        assertEquals(0x1F, frame[3].toInt() and 0xFF)
        assertEquals(0x01, frame[5].toInt() and 0xFF)
        assertArrayEquals(
            byteArrayOf(0x00, 0x01, 0x10, 0x20, 0x30, 0x00, 0x61),
            frame.copyOfRange(8, frame.size)
        )
    }

    @Test
    fun parseDialClockInfoMatchesRealDg01Sample() {
        val payload = byteArrayOf(
            1, 0, 0x01, 0x68, 0x01, 0x68,
            0x03, 0x4B, 0x36, 0x36, // "K66"
            0x05, 0x4C, 0x4A, 0x37, 0x33, 0x33, // "LJ733"
            0x07, 0x03, 0xFF.toByte(), 0xFE.toByte(), 0x01,
            0x05, 0x4A, 0x51, 0x30, 0x30, 0x31, 0x00, 0x00, 0x09, 0x61, 0xA8.toByte()
        )
        val pkt = Dg01Protocol.getProtocol(32, 2, payload)
        val parsed = Dg01Protocol.parseDialClockInfo(pkt)
        assertNotNull(parsed)
        assertEquals(360, parsed!!.width)
        assertEquals(360, parsed.height)
        assertEquals("K66", parsed.mchModel)
        assertEquals("LJ733", parsed.mainModel)
        assertEquals(0x07, parsed.configByte)
        assertEquals(120, parsed.recommendedChunkSize)
    }

    @Test
    fun assemblerReassemblesSplitNotifications() {
        val full = Dg01Protocol.buildDialStartExtended(fileLength = 65904)
        val partA = full.copyOfRange(0, 11)
        val partB = full.copyOfRange(11, full.size)
        val asm = CdNotifyAssembler()
        assertTrue(asm.push(partA).isEmpty())
        val out = asm.push(partB)
        assertEquals(1, out.size)
        assertArrayEquals(full, out[0])
    }

    @Test
    fun batteryAndPnpDecodingMatchesSig() {
        assertEquals(26, Dg01Protocol.decodeBatteryPercent(byteArrayOf(0x1A, 0x00)))
        assertEquals(100, Dg01Protocol.decodeBatteryPercent(byteArrayOf(100)))
        val pnp = Dg01Protocol.decodePnpId(byteArrayOf(0x02, 0x8A.toByte(), 0x24, 0x76, 0x82.toByte(), 0x01, 0x00))
        assertTrue(pnp.contains("USB-IF"))
        assertTrue(pnp.contains("0x248a"))
        assertTrue(Dg01Protocol.isFatalWatchThemeStatus(3))
        assertFalse(Dg01Protocol.isFatalWatchThemeStatus(2))
    }

    @Test
    fun bg02JpegStartChunkAndNotifyAckMatchPr4Capture() {
        val start = Dg01Protocol.buildBg02JpegStart(11_189)
        assertArrayEquals(
            byteArrayOf(
                0xCD.toByte(), 0x00, 0x16, 0x1F, 0x01, 0x02, 0x00, 0x11,
                0x00, 0x00, 0x15, 0xA2.toByte(), 0x02, 0x08,
                0x00, 0x00, 0x00,
                0x00, 0x00, 0x2B, 0xB5.toByte(),
                0x00, 0x00, 0x00, 0x00
            ),
            start
        )

        val success = byteArrayOf(0xCD.toByte(), 0x00, 0x09, 0x20, 0x01, 0x01, 0x00, 0x04, 0x00, 0x00, 0x00, 0x02)
        assertArrayEquals(
            byteArrayOf(0xDC.toByte(), 0x00, 0x05, 0x20, 0x01, 0x00, 0x0C, 0x01),
            Dg01Protocol.buildNotifyAck(success)
        )

        val chunk = Dg01Protocol.buildBg02JpegChunk(0x0102, ByteArray(5000) { 0xFF.toByte() })
        assertArrayEquals(
            byteArrayOf(0xCD.toByte(), 0x13, 0x93.toByte(), 0x1F, 0x01, 0x01, 0x13, 0x8E.toByte(), 0x01, 0x02),
            chunk.copyOfRange(0, 10)
        )
        assertArrayEquals(
            byteArrayOf(0x00, 0x13, 0x74, 0x7B),
            chunk.copyOfRange(chunk.size - 4, chunk.size)
        )

        // AVI start sets mediaType byte (offset 8 + 4 = 12) to 0x01
        val aviStart = Dg01Protocol.buildBg02MediaStart(payloadLength = 50_000, mediaType = Dg01Protocol.MEDIA_TYPE_AVI)
        assertEquals(0x01, aviStart[12].toInt() and 0xFF)

        // Storage free space (cmd 32/4) & transfer token (cmd 32/3)
        val storagePkt = Dg01Protocol.getProtocol(32, 4, byteArrayOf(0, 0, 0, 0, 0x00, 0x08, 0x00, 0x00))
        assertEquals(524_288L, Dg01Protocol.parseFreeStorageBytes(storagePkt))

        val tokenPkt = Dg01Protocol.getProtocol(32, 3, byteArrayOf(0, 0, 0x00, 0x00, 0x15, 0xA2.toByte()))
        assertEquals(0x000015A2, Dg01Protocol.parseStreamToken(tokenPkt))

        // Insufficient storage status code
        assertTrue(Dg01Protocol.isFatalWatchThemeStatus(100_010_240))
        assertTrue(Dg01Protocol.watchThemeErrorMessage(100_010_240)!!.contains("10.0 KiB"))
    }
}
