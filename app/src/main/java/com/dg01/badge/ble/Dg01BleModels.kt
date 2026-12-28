package com.dg01.badge.ble

import com.dg01.badge.protocol.DialClockInfo

enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    DISCOVERING,
    READY,
    ERROR
}

enum class UploadProtocol(val label: String) {
    BG02_JPEG("BG02 JPEG (Still)"),
    BG02_AVI("BG02 AVI (Animation)"),
    DIAL_31("Dial 31 (WatchTheme)"),
    FILE_34("File 34 (BleFileSend)")
}

enum class PreflightMode(val label: String) {
    UPLOAD2_CAPTURE("Upload-2 (iPhone capture)"),
    BASIC("Basic (Time + 32/2 + 32/1)"),
    NONE("None")
}

data class ScannedBadge(
    val address: String,
    val name: String,
    val rssi: Int,
    val isLikelyDg01: Boolean,
    val manufacturerDataHex: String? = null,
    val lastSeenMs: Long = System.currentTimeMillis()
)

data class DeviceInfoSnapshot(
    val manufacturer: String? = null,
    val model: String? = null,
    val serial: String? = null,
    val firmware: String? = null,
    val hardware: String? = null,
    val software: String? = null,
    val systemId: String? = null,
    val pnpId: String? = null,
    val batteryPercent: Int? = null,
    val batteryRawHex: String? = null,
    val uartProfile: String? = null,
    val discoveredServices: List<String> = emptyList(),
    val dialInfo: DialClockInfo? = null,
    val freeStorageBytes: Long? = null
)

data class UploadOptions(
    val protocol: UploadProtocol = UploadProtocol.DIAL_31,
    val preflight: PreflightMode = PreflightMode.BASIC,
    val extendedDialStart: Boolean = true,
    val mid4FromDims: Boolean = false,
    val finishSumOnly: Boolean = true,
    val chunkSizeOverride: Int? = null, // null = auto from dial config (120 or 200)
    val gattFragmentBytes: Int = 20,    // 20 matches FitPro CommandPool; 0 = single write per frame
    val gattFragmentGapMs: Long = 3L,   // 3 ms matches FitPro upload speed
    val stepTimeoutMs: Long = 10_000L,
    val chunkWriteRetries: Int = 1,
    val skipStartAck: Boolean = false,
    val skipFinishAck: Boolean = false,
    val blindChunks: Boolean = false,
    val blindChunkGapMs: Long = 15L,
    val looseAck: Boolean = false,
    val writeWithoutResponse: Boolean = true,
    val minBatteryPercent: Int = 0,
    val width: Int = 360,
    val height: Int = 360,
    val fastMtuUpload: Boolean = true
)

data class UploadProgress(
    val isActive: Boolean = false,
    val phase: String = "",
    val currentChunk: Int = 0,
    val totalChunks: Int = 0,
    val bytesSent: Int = 0,
    val totalBytes: Int = 0,
    val bytesPerSecond: Float = 0f,
    val error: String? = null,
    val completed: Boolean = false
) {
    val fraction: Float
        get() = if (totalBytes > 0) (bytesSent.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

enum class LogDirection {
    INFO, TX, RX, WARN, ERROR
}

data class ProtocolLogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val direction: LogDirection,
    val message: String,
    val hex: String? = null
)
