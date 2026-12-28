package com.dg01.badge.protocol

import java.util.UUID

/**
 * Standard Bluetooth SIG and Youjie DG01 / SuperBand (FitPro) GATT UUIDs.
 */
object GattUuids {
    // --- DG01 Hardware Nordic UART Service (first octet 0x7E) ---
    val DG01_NUS_SERVICE: UUID = UUID.fromString("7e400001-b5a3-f393-e0a9-e50e24dcca9d")
    val DG01_NUS_TX: UUID = UUID.fromString("7e400002-b5a3-f393-e0a9-e50e24dcca9d")
    val DG01_NUS_NOTIFY: UUID = UUID.fromString("7e400003-b5a3-f393-e0a9-e50e24dcca9d")
    val DG01_NUS_NOTIFY_ALT: UUID = UUID.fromString("7e400004-b5a3-f393-e0a9-e50e24dcca9d")

    // --- SuperBand / FitPro APK Nordic UART Service (standard 0x6E) ---
    val APK_NUS_SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9d")
    val APK_NUS_TX: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9d")
    val APK_NUS_NOTIFY: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9d")

    // --- Vendor / JieLi Services present on DG01 ---
    val VENDOR_3802_SERVICE: UUID = sigUuid(0x3802)
    val VENDOR_4A02_CHAR: UUID = sigUuid(0x4A02)
    val VENDOR_AA00_SERVICE: UUID = sigUuid(0xAA00)
    val VENDOR_AE00_RCSP_SERVICE: UUID = sigUuid(0xAE00)

    // --- Standard SIG Services ---
    val DEVICE_INFO_SERVICE: UUID = sigUuid(0x180A)
    val BATTERY_SERVICE: UUID = sigUuid(0x180F)

    // --- Standard DIS Characteristics ---
    val CHAR_MANUFACTURER_NAME: UUID = sigUuid(0x2A29)
    val CHAR_MODEL_NUMBER: UUID = sigUuid(0x2A24)
    val CHAR_SERIAL_NUMBER: UUID = sigUuid(0x2A25)
    val CHAR_FIRMWARE_REVISION: UUID = sigUuid(0x2A26)
    val CHAR_HARDWARE_REVISION: UUID = sigUuid(0x2A27)
    val CHAR_SOFTWARE_REVISION: UUID = sigUuid(0x2A28)
    val CHAR_SYSTEM_ID: UUID = sigUuid(0x2A23)
    val CHAR_PNP_ID: UUID = sigUuid(0x2A50)

    // --- Standard Battery Characteristics ---
    val CHAR_BATTERY_LEVEL: UUID = sigUuid(0x2A19)

    // --- CCCD Descriptor for Notify / Indicate ---
    val CCCD_DESCRIPTOR: UUID = sigUuid(0x2902)

    // --- Advertising Manufacturer Company ID observed on DG01 ---
    const val MANUFACTURER_ID_DG01: Int = 0xAA01

    fun sigUuid(short16: Int): UUID =
        UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", short16 and 0xFFFF))

    fun shortUuid16(uuid: UUID): Int? {
        val s = uuid.toString().lowercase()
        if (!s.endsWith("-0000-1000-8000-00805f9b34fb")) return null
        val prefix = s.substring(0, 8)
        return prefix.toLongOrNull(16)?.toInt()?.and(0xFFFF)
    }

    fun disCharacteristicTitle(uuid: UUID): String = when (shortUuid16(uuid)) {
        0x2A23 -> "System ID"
        0x2A24 -> "Model Number"
        0x2A25 -> "Serial Number"
        0x2A26 -> "Firmware Revision"
        0x2A27 -> "Hardware Revision"
        0x2A28 -> "Software Revision"
        0x2A29 -> "Manufacturer"
        0x2A2A -> "Regulatory Data"
        0x2A50 -> "PnP ID"
        else -> uuid.toString().take(8)
    }
}
