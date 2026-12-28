package com.dg01.badge.protocol

import java.time.LocalDateTime

/**
 * Pure protocol framing and parsers for the Youjie DG01 (CCC6865) / SuperBand (FitPro) BLE stack.
 *
 * Wire format mirrors `DynamicDevices/lcd-badge-ble` (`PROTOCOL.md`, `dg01-ble/src/dial_upload.rs`,
 * `dg01-ble/src/main.rs`) including iOS sysdiagnose capture findings (4-byte BE sum-only finish
 * and `0xDC` short ACKs).
 */
object Dg01Protocol {
    const val MAGIC_CD: Int = 0xCD
    const val MAGIC_DC: Int = 0xDC

    // --- Command IDs ---
    const val CMD_SETTINGS: Int = 18       // 0x12
    const val CMD_SPORT: Int = 21          // 0x15
    const val CMD_GET_INFO_BY_KEY: Int = 26 // 0x1A
    const val CMD_DIAL_TRANSFER: Int = 31  // 0x1F (WatchThemeTools)
    const val CMD_DIAL_READ: Int = 32      // 0x20 (Dial notify / read)
    const val CMD_FILE_UART: Int = 34      // 0x22 (BleFileSendTools)
    const val CMD_FILE_STATUS: Int = 35    // 0x23 (getFileSendStatus)

    // --- Settings Sub-keys (CMD 18) ---
    const val KEY_SYNC_TIME: Int = 1
    const val KEY_CLASSIC_BT_ADDR: Int = 10
    const val KEY_FIND_ME: Int = 11
    const val KEY_LANGUAGE: Int = 21
    const val KEY_ENTER_OTA_MODE: Int = 25

    // --- Sport Sub-keys (CMD 21) ---
    const val KEY_REALTIME_STEP: Int = 6

    // --- Dial / File Sub-keys (CMD 31 / 32 / 34 / 35) ---
    const val SUB_DIAL_FILE: Int = 1
    const val SUB_DIAL_START: Int = 2
    const val SUB_DIAL_FINISH: Int = 3
    const val SUB_DIAL_NOTIFY_FILE: Int = 1
    const val SUB_DIAL_NOTIFY_CLOCK_INFO: Int = 2
    const val SUB_DIAL_NOTIFY_CONTROL: Int = 3
    const val SUB_DIAL_FREE_STORAGE: Int = 4

    // --- Media Type Bytes in BG02 / SuperBand Stream Start Header ---
    const val MEDIA_TYPE_AVI: Int = 0x01
    const val MEDIA_TYPE_JPEG: Int = 0x02

    // --- Default extended start OEM bytes ---
    val DEFAULT_EXTENDED_MID4: ByteArray = byteArrayOf(0x15, 0xA2.toByte(), 0x00, 0x08)
    // --- BG02 (LJ733_MB_V1.5 / V35922) JPEG upload OEM bytes (PR #4) ---
    val BG02_JPEG_MID4: ByteArray = byteArrayOf(0x15, 0xA2.toByte(), 0x02, 0x08)
    const val BG02_DEFAULT_STREAM_TOKEN: Int = 0x000015A2
    const val BG02_JPEG_CHUNK_SIZE: Int = 5000
    const val BG02_JPEG_MAX_BYTES: Int = 38_000 // JPEGs > 40 KiB render black on V35922

    // --- Preflight upload-2 exact frames from iPhone capture ---
    val PREFLIGHT_UPLOAD2_DC1: ByteArray = byteArrayOf(
        0xDC.toByte(), 0x00, 0x05, 0x15, 0x0C, 0x00, 0x1E, 0x01
    )
    val PREFLIGHT_UPLOAD2_DC2: ByteArray = byteArrayOf(
        0xDC.toByte(), 0x00, 0x05, 0x20, 0x02, 0x00, 0x28, 0x01
    )
    val PREFLIGHT_UPLOAD2_DC_BEFORE_WEATHER: ByteArray = byteArrayOf(
        0xDC.toByte(), 0x00, 0x05, 0x20, 0x03, 0x00, 0x12, 0x01
    )
    val PREFLIGHT_UPLOAD2_WEATHER_FRAG1: ByteArray = byteArrayOf(
        0xCD.toByte(), 0x00, 0x4D, 0x12, 0x01, 0x20, 0x00, 0x48,
        0x0A, 0x4C, 0x69, 0x74, 0x68, 0x65, 0x72, 0x6C, 0x61, 0x6E, 0x64, 0x03
    )
    val PREFLIGHT_UPLOAD2_WEATHER_FRAG2: ByteArray = byteArrayOf(
        0x01, 0x35, 0x26, 0x40, 0x05, 0x0A, 0x0F, 0x03,
        0x03, 0x00, 0x04, 0x57, 0x16, 0x13, 0x11, 0x00, 0x75, 0x01, 0xBC.toByte(), 0x04
    )
    val PREFLIGHT_UPLOAD2_WEATHER_FRAG3: ByteArray = byteArrayOf(
        0x01, 0x35, 0x26, 0x42, 0x07, 0x06, 0x0C, 0x03,
        0x03, 0x00, 0x04, 0x4E, 0x18, 0x1C, 0x0D, 0x00, 0x71, 0x01, 0xC0.toByte(), 0x04
    )

    /**
     * `SendData.getProtocol(cmd, subKey, payload)`
     * Layout: `[0xCD, len_hi, len_lo, cmd, 0x01, subKey, plen_hi, plen_lo, ...payload]`
     * where `len = total - 3 = 5 + payload.size`.
     */
    fun getProtocol(cmd: Int, subKey: Int, payload: ByteArray): ByteArray {
        val total = 8 + payload.size
        val lenField = total - 3
        val out = ByteArray(total)
        out[0] = MAGIC_CD.toByte()
        out[1] = ((lenField ushr 8) and 0xFF).toByte()
        out[2] = (lenField and 0xFF).toByte()
        out[3] = (cmd and 0xFF).toByte()
        out[4] = 0x01
        out[5] = (subKey and 0xFF).toByte()
        out[6] = ((payload.size ushr 8) and 0xFF).toByte()
        out[7] = (payload.size and 0xFF).toByte()
        payload.copyInto(out, destinationOffset = 8)
        return out
    }

    /** `SendData.getNoValueProtocol(cmd, subKey)` — fixed 8-byte frame with empty payload. */
    fun getNoValueProtocol(cmd: Int, subKey: Int): ByteArray =
        byteArrayOf(
            MAGIC_CD.toByte(), 0x00, 0x05,
            (cmd and 0xFF).toByte(), 0x01, (subKey and 0xFF).toByte(),
            0x00, 0x00
        )

    /** `SendData.SwitchProtocol(cmd, subKey, value)` — fixed 9-byte toggle frame. */
    fun switchProtocol(cmd: Int, subKey: Int, value: Int): ByteArray =
        byteArrayOf(
            MAGIC_CD.toByte(), 0x00, 0x06,
            (cmd and 0xFF).toByte(), 0x01, (subKey and 0xFF).toByte(),
            0x00, 0x01, (value and 0xFF).toByte()
        )

    /** Find Device / alert flash (`cd 00 06 12 01 0b 00 01 01`). */
    fun buildFindMe(enable: Boolean = true): ByteArray =
        switchProtocol(CMD_SETTINGS, KEY_FIND_ME, if (enable) 1 else 0)

    /**
     * `SendData.getSetTimesValue()` — packs local date/time into a 32-bit big-endian bitfield:
     * bits 31..26: year - 2000 (0..63)
     * bits 25..22: month (1..12)
     * bits 21..17: day (1..31)
     * bits 16..12: hour (0..23)
     * bits 11..6:  minute (0..59)
     * bits 5..0:   second (0..59)
     */
    fun buildSyncTime(now: LocalDateTime = LocalDateTime.now()): ByteArray =
        buildSyncTime(
            year = now.year,
            month = now.monthValue,
            day = now.dayOfMonth,
            hour = now.hour,
            minute = now.minute,
            second = now.second
        )

    fun buildSyncTime(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int
    ): ByteArray {
        val y = (year - 2000).coerceIn(0, 63)
        val packed = (second and 0x3F) or
            ((y and 0x3F) shl 26) or
            ((month and 0x0F) shl 22) or
            ((day and 0x1F) shl 17) or
            ((hour and 0x1F) shl 12) or
            ((minute and 0x3F) shl 6)
        return getProtocol(CMD_SETTINGS, KEY_SYNC_TIME, intToBe4(packed))
    }

    /** `SendData.getSetInfoByKey(key)` — cmd 26. */
    fun buildGetInfoByKey(key: Int): ByteArray = getNoValueProtocol(CMD_GET_INFO_BY_KEY, key)

    /** `SendData.getDialClockInfo()` — cmd 32 sub 2. */
    fun buildGetDialClockInfo(): ByteArray = getNoValueProtocol(CMD_DIAL_READ, SUB_DIAL_NOTIFY_CLOCK_INFO)

    /** `SendData.getDialUpdateStatus()` — cmd 32 sub 1. */
    fun buildGetDialStatus(): ByteArray = getNoValueProtocol(CMD_DIAL_READ, SUB_DIAL_NOTIFY_FILE)

    /** Query dynamic transfer token before BG02/SuperBand media stream — cmd 32 sub 3. */
    fun buildGetStreamToken(): ByteArray = getNoValueProtocol(CMD_DIAL_READ, SUB_DIAL_NOTIFY_CONTROL)

    /** Query free badge flash storage in bytes — cmd 32 sub 4. */
    fun buildGetFreeStorage(): ByteArray = getNoValueProtocol(CMD_DIAL_READ, SUB_DIAL_FREE_STORAGE)

    /** `SendData.getFileSendStatus()` — cmd 35 sub 1. */
    fun buildGetFileSendStatus(): ByteArray = getNoValueProtocol(CMD_FILE_STATUS, 1)

    /** `SendData.getDialDeviceContrlReponse(ctrl)` — cmd 32 sub 3 + 1 byte. */
    fun buildDialDeviceControlResponse(control: Int): ByteArray =
        getProtocol(CMD_DIAL_READ, SUB_DIAL_NOTIFY_CONTROL, byteArrayOf(control.toByte()))

    /**
     * Minimal `SendData.getDialUpdateStartValue` (cmd 31 sub 2):
     * 5 bytes `[fontPos, custom, r, g, b]` or 6 bytes with optional `replacePicPos`.
     */
    fun buildDialStartMinimal(
        fontPos: Int = 0,
        custom: Boolean = false,
        r: Int = 255,
        g: Int = 255,
        b: Int = 255,
        replacePicPos: Int? = null
    ): ByteArray {
        val payload = if (replacePicPos != null) {
            byteArrayOf(
                fontPos.toByte(),
                if (custom) 1 else 0,
                r.toByte(),
                g.toByte(),
                b.toByte(),
                replacePicPos.toByte()
            )
        } else {
            byteArrayOf(
                fontPos.toByte(),
                if (custom) 1 else 0,
                r.toByte(),
                g.toByte(),
                b.toByte()
            )
        }
        return getProtocol(CMD_DIAL_TRANSFER, SUB_DIAL_START, payload)
    }

    /**
     * Extended 17-byte `cmd 31 sub 2` start frame observed in iOS `upload-2.log.pcapng`:
     * `[fontPos, custom, mid4[0..3], r, g, b, fileLen(BE4), 0, 0, 0, 0]`.
     */
    fun buildDialStartExtended(
        fileLength: Int,
        fontPos: Int = 0,
        custom: Boolean = false,
        mid4: ByteArray = DEFAULT_EXTENDED_MID4,
        r: Int = 255,
        g: Int = 255,
        b: Int = 255
    ): ByteArray {
        require(mid4.size == 4) { "mid4 must be exactly 4 bytes" }
        val payload = ByteArray(17)
        payload[0] = fontPos.toByte()
        payload[1] = if (custom) 1 else 0
        mid4.copyInto(payload, destinationOffset = 2)
        payload[6] = r.toByte()
        payload[7] = g.toByte()
        payload[8] = b.toByte()
        intToBe4(fileLength).copyInto(payload, destinationOffset = 9)
        // bytes 13..16 remain 0
        return getProtocol(CMD_DIAL_TRANSFER, SUB_DIAL_START, payload)
    }

    fun mid4FromDimensions(width: Int, height: Int): ByteArray = byteArrayOf(
        ((width ushr 8) and 0xFF).toByte(),
        (width and 0xFF).toByte(),
        ((height ushr 8) and 0xFF).toByte(),
        (height and 0xFF).toByte()
    )

    /**
     * Shared chunk frame for `dial31` (cmd 31 sub 1) and `file34` (cmd 34 sub 1):
     * payload = `[seq BE 2] + chunk + [u16_sum(seq_bytes + chunk) BE 2]`.
     */
    fun buildUartFileChunk(cmd: Int, seq: Int, chunk: ByteArray): ByteArray {
        val body = ByteArray(2 + chunk.size + 2)
        body[0] = ((seq ushr 8) and 0xFF).toByte()
        body[1] = (seq and 0xFF).toByte()
        chunk.copyInto(body, destinationOffset = 2)
        var sum = 0
        for (i in 0 until (2 + chunk.size)) {
            sum = (sum + (body[i].toInt() and 0xFF)) and 0xFFFF
        }
        body[2 + chunk.size] = ((sum ushr 8) and 0xFF).toByte()
        body[3 + chunk.size] = (sum and 0xFF).toByte()
        return getProtocol(cmd, SUB_DIAL_FILE, body)
    }

    fun buildDialFileChunk(seq: Int, chunk: ByteArray): ByteArray =
        buildUartFileChunk(CMD_DIAL_TRANSFER, seq, chunk)

    fun buildFile34Chunk(seq: Int, chunk: ByteArray): ByteArray =
        buildUartFileChunk(CMD_FILE_UART, seq, chunk)

    /**
     * BG02 (`LJ733_MB_V1.5` / `V35922`) JPEG payload envelope: `[jpegLen BE 4] + jpegBytes`.
     */
    fun buildBg02JpegPayload(jpegBytes: ByteArray): ByteArray {
        val out = ByteArray(4 + jpegBytes.size)
        intToBe4(jpegBytes.size).copyInto(out, 0)
        jpegBytes.copyInto(out, 4)
        return out
    }

    /**
     * BG02 (`V35922`) / SuperBand media start frame (`cmd 31 sub 2`, 17-byte payload):
     * `[streamToken BE 4][mediaType (0x01=AVI, 0x02=JPEG)][0x08][0, 0, 0][payloadLen BE 4][0, 0, 0, 0]`.
     */
    fun buildBg02MediaStart(
        payloadLength: Int,
        mediaType: Int = MEDIA_TYPE_JPEG,
        streamToken: Int = BG02_DEFAULT_STREAM_TOKEN
    ): ByteArray {
        val payload = ByteArray(17)
        intToBe4(streamToken).copyInto(payload, destinationOffset = 0)
        payload[4] = (mediaType and 0xFF).toByte()
        payload[5] = 0x08
        // bytes 6..8 = 0
        intToBe4(payloadLength).copyInto(payload, destinationOffset = 9)
        // bytes 13..16 = 0
        return getProtocol(CMD_DIAL_TRANSFER, SUB_DIAL_START, payload)
    }

    /** Backwards-compatible helper for BG02 JPEG start (`mediaType = 0x02`). */
    fun buildBg02JpegStart(payloadLength: Int, streamToken: Int = BG02_DEFAULT_STREAM_TOKEN): ByteArray =
        buildBg02MediaStart(payloadLength, MEDIA_TYPE_JPEG, streamToken)

    /** Parse 4-byte BE stream token from `cmd 32 sub 3` reply payload (bytes 2..5 after 8-byte header). */
    fun parseStreamToken(packet: ByteArray): Int? {
        if (packet.size < 14 || (packet[0].toInt() and 0xFF) != MAGIC_CD) return null
        if ((packet[3].toInt() and 0xFF) != CMD_DIAL_READ || (packet[5].toInt() and 0xFF) != SUB_DIAL_NOTIFY_CONTROL) return null
        val plen = ((packet[6].toInt() and 0xFF) shl 8) or (packet[7].toInt() and 0xFF)
        if (plen < 6 || packet.size < 8 + plen) return null
        return ((packet[10].toInt() and 0xFF) shl 24) or
            ((packet[11].toInt() and 0xFF) shl 16) or
            ((packet[12].toInt() and 0xFF) shl 8) or
            (packet[13].toInt() and 0xFF)
    }

    /** Parse free flash storage in bytes from `cmd 32 sub 4` reply payload (bytes 4..7 after 8-byte header). */
    fun parseFreeStorageBytes(packet: ByteArray): Long? {
        if (packet.size < 16 || (packet[0].toInt() and 0xFF) != MAGIC_CD) return null
        if ((packet[3].toInt() and 0xFF) != CMD_DIAL_READ || (packet[5].toInt() and 0xFF) != SUB_DIAL_FREE_STORAGE) return null
        val plen = ((packet[6].toInt() and 0xFF) shl 8) or (packet[7].toInt() and 0xFF)
        if (plen < 8 || packet.size < 8 + plen) return null
        return (((packet[12].toInt() and 0xFF).toLong() shl 24) or
            ((packet[13].toInt() and 0xFF).toLong() shl 16) or
            ((packet[14].toInt() and 0xFF).toLong() shl 8) or
            (packet[15].toInt() and 0xFF).toLong())
    }

    /**
     * BG02 (`V35922`) JPEG chunk frame (`cmd 31 sub 1`):
     * Uses 5000-byte chunks and a **32-bit** BE byte sum (`[seq BE 2] + chunk + [sum32 BE 4]`).
     */
    fun buildBg02JpegChunk(seq: Int, chunk: ByteArray): ByteArray {
        val body = ByteArray(2 + chunk.size + 4)
        body[0] = ((seq ushr 8) and 0xFF).toByte()
        body[1] = (seq and 0xFF).toByte()
        chunk.copyInto(body, destinationOffset = 2)
        var sum = 0L
        for (i in 0 until (2 + chunk.size)) {
            sum += (body[i].toInt() and 0xFF)
        }
        intToBe4((sum and 0xFFFFFFFFL).toInt()).copyInto(body, destinationOffset = 2 + chunk.size)
        return getProtocol(CMD_DIAL_TRANSFER, SUB_DIAL_FILE, body)
    }

    /**
     * Short `0xDC` acknowledgment sent back to the badge for received `0xCD` status packets:
     * `[0xDC, 0x00, 0x05, rxCmd, rxSub, rxLenHi, rxLenLo, 0x01]`.
     */
    fun buildNotifyAck(packet: ByteArray): ByteArray? {
        if (packet.size < 6 || (packet[0].toInt() and 0xFF) != MAGIC_CD) return null
        val cmd = packet[3]
        val sub = packet[5]
        val len = packet.size
        return byteArrayOf(
            MAGIC_DC.toByte(), 0x00, 0x05,
            cmd, sub,
            ((len ushr 8) and 0xFF).toByte(),
            (len and 0xFF).toByte(),
            0x01
        )
    }

    /**
     * `cmd 31 sub 3` finish frame.
     * - `sumOnly = true` (default): 4-byte BE byte-sum verified via iOS sysdiagnose capture on DG01.
     * - `sumOnly = false`: 8-byte `[len BE 4][sum BE 4]` from older FitPro APK `calculateFinishCheckcode`.
     */
    fun buildDialFinish(fileData: ByteArray, sumOnly: Boolean = true): ByteArray {
        val sum = byteSum32(fileData)
        val payload = if (sumOnly) {
            intToBe4(sum)
        } else {
            ByteArray(8).apply {
                intToBe4(fileData.size).copyInto(this, 0)
                intToBe4(sum).copyInto(this, 4)
            }
        }
        return getProtocol(CMD_DIAL_TRANSFER, SUB_DIAL_FINISH, payload)
    }

    /** `BleFileSendTools` start frame (`cmd 34 sub 2`): `[len BE 4][sum BE 4]`. */
    fun buildFile34Start(fileData: ByteArray): ByteArray {
        val payload = ByteArray(8)
        intToBe4(fileData.size).copyInto(payload, 0)
        intToBe4(byteSum32(fileData)).copyInto(payload, 4)
        return getProtocol(CMD_FILE_UART, 2, payload)
    }

    /** `BleFileSendTools` finish frame (`cmd 34 sub 3`): no payload. */
    fun buildFile34Finish(): ByteArray = getNoValueProtocol(CMD_FILE_UART, 3)

    /** Builds the ordered list of `(label, frame, delayAfterMs)` for `preflight-upload2`. */
    fun buildPreflightUpload2Sequence(now: LocalDateTime = LocalDateTime.now()): List<PreflightStep> {
        val steps = mutableListOf<PreflightStep>()
        steps += PreflightStep("Time sync", buildSyncTime(now), 90L)
        steps += PreflightStep("Language (1)", switchProtocol(CMD_SETTINGS, KEY_LANGUAGE, 1), 90L)
        steps += PreflightStep("Realtime step ON", switchProtocol(CMD_SPORT, KEY_REALTIME_STEP, 1), 90L)
        steps += PreflightStep("Dial clock info (32/2)", buildGetDialClockInfo(), 90L)
        steps += PreflightStep("DC short #1", PREFLIGHT_UPLOAD2_DC1, 90L)
        steps += PreflightStep("DC short #2", PREFLIGHT_UPLOAD2_DC2, 90L)
        steps += PreflightStep("Classic BT key (18/10)", switchProtocol(CMD_SETTINGS, KEY_CLASSIC_BT_ADDR, 1), 90L)
        for (i in 1..15) {
            steps += PreflightStep("Dial read 32/3 ($i/15)", getNoValueProtocol(CMD_DIAL_READ, 3), 45L)
        }
        steps += PreflightStep("DC short #3 (pre-weather)", PREFLIGHT_UPLOAD2_DC_BEFORE_WEATHER, 90L)
        // Note: Weather frame header declares len=0x004D (80 bytes total).
        // Complete all 80 bytes (4x20B) so the badge's 0xCD RX parser isn't left mid-frame!
        steps += PreflightStep("Weather frag 1/4", PREFLIGHT_UPLOAD2_WEATHER_FRAG1, 90L)
        steps += PreflightStep("Weather frag 2/4", PREFLIGHT_UPLOAD2_WEATHER_FRAG2, 90L)
        steps += PreflightStep("Weather frag 3/4", PREFLIGHT_UPLOAD2_WEATHER_FRAG3, 90L)
        steps += PreflightStep("Weather frag 4/4 (pad)", ByteArray(20), 90L)
        return steps
    }

    /** Short standard preflight (`sync-time` + `cmd 32/2` + `cmd 32/1`). */
    fun buildPreflightBasicSequence(now: LocalDateTime = LocalDateTime.now()): List<PreflightStep> = listOf(
        PreflightStep("Time sync", buildSyncTime(now), 90L),
        PreflightStep("Dial read 32/2", buildGetDialClockInfo(), 90L),
        PreflightStep("Dial read 32/1", buildGetDialStatus(), 90L)
    )

    // --- Response Parsers ---

    /** Parse 8-byte short `0xDC` notify `(cmd, sub)`. */
    fun parseDcShort(packet: ByteArray): Pair<Int, Int>? {
        if (packet.size < 6 || (packet[0].toInt() and 0xFF) != MAGIC_DC) return null
        return (packet[3].toInt() and 0xFF) to (packet[4].toInt() and 0xFF)
    }

    /** First 4 payload bytes of a complete `0xCD` packet as big-endian signed 32-bit int. */
    fun parseCdNotifyStatus(packet: ByteArray): Int? {
        if (packet.size < 12 || (packet[0].toInt() and 0xFF) != MAGIC_CD) return null
        val totalMinus3 = ((packet[1].toInt() and 0xFF) shl 8) or (packet[2].toInt() and 0xFF)
        if (packet.size < totalMinus3 + 3) return null
        return ((packet[8].toInt() and 0xFF) shl 24) or
            ((packet[9].toInt() and 0xFF) shl 16) or
            ((packet[10].toInt() and 0xFF) shl 8) or
            (packet[11].toInt() and 0xFF)
    }

    /** Parse dial/watchface ACK status (`WatchThemeTools.response` / `parseDialUpCode`). */
    fun parseDialWatchAckStatus(packet: ByteArray, looseAck: Boolean = false): Int? {
        if (looseAck) return parseCdNotifyStatus(packet)
        if (packet.size < 12 || (packet[0].toInt() and 0xFF) != MAGIC_CD) return null
        val cmd = packet[3].toInt() and 0xFF
        val sub = packet[5].toInt() and 0xFF
        if (cmd != CMD_DIAL_READ && cmd != CMD_DIAL_TRANSFER && cmd != CMD_FILE_UART && cmd != CMD_FILE_STATUS) {
            return null
        }
        val isAckSub = sub == SUB_DIAL_NOTIFY_FILE ||
            (cmd == CMD_DIAL_TRANSFER && sub == SUB_DIAL_START) ||
            (cmd == CMD_FILE_UART && sub == 2)
        if (!isAckSub) return null
        return parseCdNotifyStatus(packet)
    }

    /** Some firmware builds ACK dial start with `0xCD` cmd `0x15` sub `0x0C` or `0x20`/`0x01`. */
    fun isDialStartBannerCd(packet: ByteArray): Boolean {
        if (packet.size < 8 || (packet[0].toInt() and 0xFF) != MAGIC_CD) return false
        val cmd = packet[3].toInt() and 0xFF
        val sub = packet[5].toInt() and 0xFF
        return (cmd == 0x15 && sub == 0x0C) || (cmd == 0x20 && sub == 0x01)
    }

    fun isFatalWatchThemeStatus(code: Int): Boolean =
        code in setOf(1, 3, 4, 5, 7) || (code in 100_000_000 until 200_000_000)

    fun watchThemeErrorMessage(code: Int): String? = when {
        code == 1 -> "Verification / checksum failed (ERROR_CHECK)"
        code == 3 -> "Battery too low on badge (ERROR_BATTERY_LOW)"
        code == 4 -> "Badge is charging — unplug to upload (ERROR_CHARGE_BATTERY)"
        code == 5 -> "Out of memory on badge (ERROR_OUT_OF_MEMORY)"
        code == 7 -> "Badge not ready / unknown error (ERROR_UNKNOWN)"
        code in 100_000_000 until 200_000_000 -> {
            val needKiB = (code - 100_000_000) / 1024.0
            "Insufficient storage on badge — need ${String.format("%.1f", needKiB)} KiB more space (delete an image in badge Settings)"
        }
        else -> null
    }

    /**
     * Parse `cmd 32 sub 2` (`BaseReceiveData.parseDialInfo`) into dimensions, model strings,
     * and the `config` byte used to pick 120 vs 200 byte chunk sizes.
     */
    fun parseDialClockInfo(packet: ByteArray): DialClockInfo? {
        if (packet.size < 14 || (packet[0].toInt() and 0xFF) != MAGIC_CD) return null
        val cmd = packet[3].toInt() and 0xFF
        val sub = packet[5].toInt() and 0xFF
        if (cmd != CMD_DIAL_READ || sub != SUB_DIAL_NOTIFY_CLOCK_INFO) return null
        val plen = ((packet[6].toInt() and 0xFF) shl 8) or (packet[7].toInt() and 0xFF)
        if (plen < 6 || packet.size < 8 + plen) return null

        val p = packet.copyOfRange(8, 8 + plen)
        val screenType = p[0].toInt() and 0xFF
        val grade = p[1].toInt() and 0xFF
        val width = ((p[2].toInt() and 0xFF) shl 8) or (p[3].toInt() and 0xFF)
        val height = ((p[4].toInt() and 0xFF) shl 8) or (p[5].toInt() and 0xFF)

        var mchName: String? = null
        var mainModel: String? = null
        var config: Int? = null
        if (p.size > 6) {
            val lm = p[6].toInt() and 0xFF
            if (p.size > 7 + lm) {
                mchName = p.copyOfRange(7, 7 + lm).decodeToString().trim('\u0000', ' ')
                val mainLen = p[7 + lm].toInt() and 0xFF
                if (p.size >= 8 + lm + mainLen) {
                    mainModel = p.copyOfRange(8 + lm, 8 + lm + mainLen)
                        .decodeToString().trim('\u0000', ' ')
                    val i5 = 8 + lm + mainLen
                    if (p.size > i5) {
                        config = p[i5].toInt() and 0xFF
                    }
                }
            }
        }
        val maxStreamChunk = if (p.size >= 32) {
            ((p[30].toInt() and 0xFF) shl 8) or (p[31].toInt() and 0xFF)
        } else null

        return DialClockInfo(
            screenType = screenType,
            grade = grade,
            width = width,
            height = height,
            mchModel = mchName,
            mainModel = mainModel,
            configByte = config,
            maxStreamChunkSize = maxStreamChunk?.takeIf { it > 4 }
        )
    }

    fun recommendedChunkSizeFromConfig(configByte: Int?): Int =
        if (configByte != null && ((configByte ushr 1) and 1) == 1) 120 else 200

    fun cmd26KeyLabel(key: Int): String = when (key) {
        1 -> "Personal / Profile"
        10 -> "Classic BT Address"
        12 -> "Device Info (Key 12)"
        15 -> "Info Key 15"
        16 -> "Hardware Revision"
        17 -> "Info Key 17"
        20 -> "Product / Model / MAC"
        21 -> "Language"
        else -> "Info Key $key"
    }

    // --- Standard SIG GATT Decoders ---

    /** SIG Battery Level (`0x2A19`): first octet 0..100 (DG01 may append extra padding bytes). */
    fun decodeBatteryPercent(raw: ByteArray): Int? {
        if (raw.isEmpty()) return null
        val first = raw[0].toInt() and 0xFF
        return if (first in 0..100) first else null
    }

    /** SIG PnP ID (`0x2A50`, 7 bytes). */
    fun decodePnpId(raw: ByteArray): String {
        if (raw.size < 7) return raw.toHexString()
        val src = when (raw[0].toInt() and 0xFF) {
            0x01 -> "Bluetooth SIG"
            0x02 -> "USB-IF"
            else -> "Source 0x${(raw[0].toInt() and 0xFF).toString(16)}"
        }
        val vendor = (raw[1].toInt() and 0xFF) or ((raw[2].toInt() and 0xFF) shl 8)
        val product = (raw[3].toInt() and 0xFF) or ((raw[4].toInt() and 0xFF) shl 8)
        val version = (raw[5].toInt() and 0xFF) or ((raw[6].toInt() and 0xFF) shl 8)
        return "$src | VID=0x${vendor.toString(16).padStart(4, '0')} PID=0x${product.toString(16).padStart(4, '0')} v$version"
    }

    fun decodeAsciiString(raw: ByteArray): String {
        val text = raw.decodeToString().trimEnd('\u0000').trim()
        return text.ifEmpty { raw.toHexString() }
    }

    fun byteSum32(data: ByteArray): Int {
        var sum = 0L
        for (b in data) {
            sum += (b.toInt() and 0xFF)
        }
        return (sum and 0xFFFFFFFFL).toInt()
    }

    fun intToBe4(value: Int): ByteArray = byteArrayOf(
        ((value ushr 24) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte()
    )
}

data class PreflightStep(
    val label: String,
    val frame: ByteArray,
    val delayAfterMs: Long
)

data class DialClockInfo(
    val screenType: Int,
    val grade: Int,
    val width: Int,
    val height: Int,
    val mchModel: String? = null,
    val mainModel: String? = null,
    val configByte: Int? = null,
    val maxStreamChunkSize: Int? = null
) {
    val recommendedChunkSize: Int
        get() = Dg01Protocol.recommendedChunkSizeFromConfig(configByte)

    val rgb565ByteSize: Int
        get() = width * height * 2
}

/**
 * Reassembles `0xCD` frames split across multiple BLE notifications (`BaseReceiveData.testParse2`).
 */
class CdNotifyAssembler {
    private val buf = ArrayList<Byte>(256)

    fun clear() {
        buf.clear()
    }

    fun push(chunk: ByteArray): List<ByteArray> {
        for (b in chunk) buf.add(b)
        val out = mutableListOf<ByteArray>()
        while (buf.isNotEmpty()) {
            if ((buf[0].toInt() and 0xFF) != Dg01Protocol.MAGIC_CD) {
                val idx = buf.indexOfFirst { (it.toInt() and 0xFF) == Dg01Protocol.MAGIC_CD }
                if (idx >= 0) {
                    repeat(idx) { buf.removeAt(0) }
                } else {
                    buf.clear()
                }
                continue
            }
            if (buf.size < 3) break
            val need = (((buf[1].toInt() and 0xFF) shl 8) or (buf[2].toInt() and 0xFF)) + 3
            if (need < 8 || need > 65538) {
                // Corrupt header; skip this 0xCD byte and resync
                buf.removeAt(0)
                continue
            }
            if (buf.size < need) break
            val pkt = ByteArray(need) { buf[it] }
            repeat(need) { buf.removeAt(0) }
            out += pkt
        }
        return out
    }
}

fun ByteArray.toHexString(maxBytes: Int = size): String {
    val count = minOf(size, maxBytes)
    val sb = StringBuilder(count * 3)
    for (i in 0 until count) {
        if (i > 0) sb.append(' ')
        val v = this[i].toInt() and 0xFF
        sb.append(HEX_CHARS[v ushr 4])
        sb.append(HEX_CHARS[v and 0x0F])
    }
    if (size > maxBytes) sb.append(" … (+${size - maxBytes}B)")
    return sb.toString()
}

private const val HEX_CHARS = "0123456789abcdef"
