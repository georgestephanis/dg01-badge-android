package com.dg01.badge.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.util.Log
import com.dg01.badge.protocol.CdNotifyAssembler
import com.dg01.badge.protocol.Dg01Protocol
import com.dg01.badge.protocol.DialClockInfo
import com.dg01.badge.protocol.GattUuids
import com.dg01.badge.protocol.toHexString
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Android BLE GATT client for Youjie DG01 (CCC6865) / SuperBand badges.
 *
 * Uses `BluetoothDevice.TRANSPORT_LE`, serialized GATT operations, auto-detection of
 * `7e40…` (DG01 hardware) vs `6e40…` (FitPro APK) NUS UUIDs, and full `dial31`/`file34`
 * chunked upload support.
 */
@SuppressLint("MissingPermission")
class Dg01BleManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scannedDevices = MutableStateFlow<List<ScannedBadge>>(emptyList())
    val scannedDevices: StateFlow<List<ScannedBadge>> = _scannedDevices.asStateFlow()

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _connectedDevice = MutableStateFlow<ScannedBadge?>(null)
    val connectedDevice: StateFlow<ScannedBadge?> = _connectedDevice.asStateFlow()

    private val _deviceInfo = MutableStateFlow(DeviceInfoSnapshot())
    val deviceInfo: StateFlow<DeviceInfoSnapshot> = _deviceInfo.asStateFlow()

    private val _uploadProgress = MutableStateFlow(UploadProgress())
    val uploadProgress: StateFlow<UploadProgress> = _uploadProgress.asStateFlow()

    private val _logs = MutableStateFlow<List<ProtocolLogEntry>>(emptyList())
    val logs: StateFlow<List<ProtocolLogEntry>> = _logs.asStateFlow()

    private val seenMap = ConcurrentHashMap<String, ScannedBadge>()
    private val gattOpMutex = Mutex()

    private var scanner: BluetoothLeScanner? = null
    private var scanJob: Job? = null
    private var connectJob: Job? = null
    private var gatt: BluetoothGatt? = null
    private var uartTxChar: BluetoothGattCharacteristic? = null
    private var uartNotifyChar: BluetoothGattCharacteristic? = null
    private var batteryChar: BluetoothGattCharacteristic? = null
    private var negotiatedMtu: Int = 23

    // Pending single-flight GATT callbacks
    @Volatile private var pendingServices: CompletableDeferred<Int>? = null
    @Volatile private var pendingMtu: CompletableDeferred<Int>? = null
    @Volatile private var pendingRead: CompletableDeferred<Pair<Int, ByteArray>>? = null
    @Volatile private var pendingWrite: CompletableDeferred<Int>? = null
    @Volatile private var pendingDescriptorWrite: CompletableDeferred<Int>? = null

    // Incoming NUS notification channel
    private val nusNotifyChannel = Channel<ByteArray>(capacity = Channel.UNLIMITED)

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private fun log(direction: LogDirection, message: String, hex: String? = null) {
        val hexPart = if (hex != null) " | $hex" else ""
        Log.i("DG01Badge", "[${direction.name}] $message$hexPart")
        _logs.update { current ->
            val next = current + ProtocolLogEntry(
                direction = direction,
                message = message,
                hex = hex
            )
            if (next.size > 400) next.takeLast(400) else next
        }
    }

    // --- Scanning ---

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handleScanResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach(::handleScanResult)
        }

        override fun onScanFailed(errorCode: Int) {
            log(LogDirection.ERROR, "BLE scan failed (code=$errorCode)")
            _isScanning.value = false
        }
    }

    private fun handleScanResult(result: ScanResult) {
        val device = result.device ?: return
        val address = device.address ?: return
        val record = result.scanRecord
        val name = (record?.deviceName ?: device.name ?: "")
            .filter { it.code in 0x20..0x7E }
            .trim()
        val mfgDg01 = record?.getManufacturerSpecificData(GattUuids.MANUFACTURER_ID_DG01)
        val hasNusUuid = record?.serviceUuids?.any {
            it.uuid == GattUuids.DG01_NUS_SERVICE || it.uuid == GattUuids.APK_NUS_SERVICE
        } == true

        val upper = name.uppercase()
        val isLikely = upper.contains("DG01") ||
            upper.contains("BG02") ||
            upper.contains("CCC6865") ||
            upper.contains("BADGE") ||
            upper.contains("SUPERBAND") ||
            mfgDg01 != null ||
            hasNusUuid

        val entry = ScannedBadge(
            address = address,
            name = name.ifEmpty { "Unnamed BLE Device" },
            rssi = result.rssi,
            isLikelyDg01 = isLikely,
            manufacturerDataHex = mfgDg01?.toHexString(),
            lastSeenMs = System.currentTimeMillis()
        )
        seenMap[address] = entry
        _scannedDevices.value = seenMap.values
            .sortedWith(compareByDescending<ScannedBadge> { it.isLikelyDg01 }.thenByDescending { it.rssi })
    }

    fun startScan(durationMs: Long = 15_000L) {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            log(LogDirection.ERROR, "Bluetooth is off or unavailable.")
            return
        }
        stopScan()
        seenMap.clear()
        _scannedDevices.value = emptyList()
        scanner = adapter.bluetoothLeScanner
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            scanner?.startScan(null, settings, scanCallback)
            _isScanning.value = true
            log(LogDirection.INFO, "Scanning for BLE badges (${durationMs / 1000}s)…")
            scanJob = scope.launch {
                delay(durationMs)
                stopScan()
            }
        } catch (t: Throwable) {
            log(LogDirection.ERROR, "Failed to start BLE scan: ${t.message}")
            _isScanning.value = false
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        if (_isScanning.value) {
            try {
                scanner?.stopScan(scanCallback)
            } catch (_: Throwable) {
            }
            _isScanning.value = false
            log(LogDirection.INFO, "BLE scan stopped.")
        }
    }

    // --- Connection & GATT Discovery ---

    fun connect(badge: ScannedBadge) {
        stopScan()
        connectJob?.cancel()
        connectJob = scope.launch {
            connectInternal(badge)
        }
    }

    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        scope.launch {
            disconnectInternal("Disconnected by user.")
        }
    }

    private suspend fun disconnectInternal(reason: String) {
        val existing = gatt
        gatt = null
        uartTxChar = null
        uartNotifyChar = null
        batteryChar = null
        negotiatedMtu = 23
        try {
            existing?.disconnect()
            existing?.close()
        } catch (_: Throwable) {
        }
        _connectionState.value = ConnectionState.DISCONNECTED
        _connectedDevice.value = null
        _deviceInfo.value = DeviceInfoSnapshot()
        log(LogDirection.INFO, reason)
    }

    private suspend fun connectInternal(badge: ScannedBadge) {
        val adapter = bluetoothAdapter ?: run {
            log(LogDirection.ERROR, "Bluetooth adapter unavailable")
            return
        }
        disconnectInternal("Resetting previous session…")
        _connectionState.value = ConnectionState.CONNECTING
        _connectedDevice.value = badge
        log(LogDirection.INFO, "Connecting LE to ${badge.name} (${badge.address})…")

        val remote = try {
            adapter.getRemoteDevice(badge.address)
        } catch (t: Throwable) {
            log(LogDirection.ERROR, "Invalid MAC address ${badge.address}: ${t.message}")
            _connectionState.value = ConnectionState.ERROR
            return
        }

        val servicesDeferred = CompletableDeferred<Int>()
        pendingServices = servicesDeferred

        // TRANSPORT_LE is essential on dual-mode JieLi AC707N badges
        val newGatt = remote.connectGatt(
            context,
            false,
            gattCallback,
            BluetoothDevice.TRANSPORT_LE
        )
        if (newGatt == null) {
            log(LogDirection.ERROR, "connectGatt returned null")
            _connectionState.value = ConnectionState.ERROR
            return
        }
        gatt = newGatt

        val discoverStatus = withTimeoutOrNull(25_000L) { servicesDeferred.await() }
        if (discoverStatus == null || discoverStatus != BluetoothGatt.GATT_SUCCESS) {
            log(
                LogDirection.ERROR,
                "Connection / GATT discovery failed (status=$discoverStatus). Make sure SuperBand is disconnected on any other phone."
            )
            disconnectInternal("Connection failed.")
            _connectionState.value = ConnectionState.ERROR
            return
        }

        // Negotiate larger MTU (best-effort; DG01 still works with 20-byte fragmentation)
        requestMtuSafe(247)

        // Locate UART TX/Notify characteristics: DG01 (7e40) first, then APK (6e40)
        val services = newGatt.services.orEmpty()
        val serviceSummary = services.map { svc ->
            val short16 = GattUuids.shortUuid16(svc.uuid)
            if (short16 != null) "0x${short16.toString(16).uppercase().padStart(4, '0')}"
            else svc.uuid.toString().take(8)
        }

        val dg01Service = newGatt.getService(GattUuids.DG01_NUS_SERVICE)
        val apkService = newGatt.getService(GattUuids.APK_NUS_SERVICE)
        val uartProfile = when {
            dg01Service != null -> {
                uartTxChar = dg01Service.getCharacteristic(GattUuids.DG01_NUS_TX)
                uartNotifyChar = dg01Service.getCharacteristic(GattUuids.DG01_NUS_NOTIFY)
                "DG01 NUS (7e40…)"
            }
            apkService != null -> {
                uartTxChar = apkService.getCharacteristic(GattUuids.APK_NUS_TX)
                uartNotifyChar = apkService.getCharacteristic(GattUuids.APK_NUS_NOTIFY)
                "FitPro APK NUS (6e40…)"
            }
            else -> null
        }

        batteryChar = newGatt.getService(GattUuids.BATTERY_SERVICE)
            ?.getCharacteristic(GattUuids.CHAR_BATTERY_LEVEL)

        _deviceInfo.update {
            it.copy(
                uartProfile = uartProfile ?: "Not found",
                discoveredServices = serviceSummary
            )
        }

        log(
            LogDirection.INFO,
            "GATT ready (${services.size} services: ${serviceSummary.joinToString(", ")}) | UART=${uartProfile ?: "NONE"} | MTU=$negotiatedMtu"
        )

        // Enable NUS notifications
        uartNotifyChar?.let { ch ->
            val ok = enableNotifications(ch)
            log(
                if (ok) LogDirection.INFO else LogDirection.WARN,
                if (ok) "Subscribed to NUS notifications (${ch.uuid.toString().take(8)}…)"
                else "Failed to subscribe to NUS notifications"
            )
        } ?: log(LogDirection.WARN, "No NUS notify characteristic found")

        // Enable Battery Level notifications if supported
        batteryChar?.let { ch ->
            if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                enableNotifications(ch)
            }
        }

        _connectionState.value = ConnectionState.READY

        // Auto-fetch DIS, Battery, Dial Dimensions, and Free Storage right after connecting
        refreshDeviceInfoInternal()
        delay(150)
        readDialDimensionsInternal()
        delay(100)
        readFreeStorageInternal()
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                _connectionState.value = ConnectionState.DISCOVERING
                log(LogDirection.INFO, "ACL connected — discovering GATT services…")
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                log(LogDirection.WARN, "BLE link disconnected (status=$status)")
                pendingServices?.complete(status.takeIf { it != 0 } ?: -1)
                pendingRead?.complete(status to ByteArray(0))
                pendingWrite?.complete(status.takeIf { it != 0 } ?: -1)
                pendingDescriptorWrite?.complete(status.takeIf { it != 0 } ?: -1)
                pendingMtu?.complete(23)
                if (g == gatt) {
                    try {
                        g.close()
                    } catch (_: Throwable) {
                    }
                    gatt = null
                    uartTxChar = null
                    uartNotifyChar = null
                    batteryChar = null
                    _connectionState.value = ConnectionState.DISCONNECTED
                    _connectedDevice.value = null
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            pendingServices?.complete(status)
            pendingServices = null
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                negotiatedMtu = mtu
            }
            pendingMtu?.complete(negotiatedMtu)
            pendingMtu = null
        }

        override fun onCharacteristicRead(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            pendingRead?.complete(status to value)
            pendingRead = null
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicRead(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                val value = characteristic.value ?: ByteArray(0)
                pendingRead?.complete(status to value)
                pendingRead = null
            }
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            pendingWrite?.complete(status)
            pendingWrite = null
        }

        override fun onDescriptorWrite(
            g: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            pendingDescriptorWrite?.complete(status)
            pendingDescriptorWrite = null
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleIncomingNotify(characteristic.uuid, value)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                val value = characteristic.value ?: return
                handleIncomingNotify(characteristic.uuid, value)
            }
        }
    }

    private fun handleIncomingNotify(uuid: UUID, value: ByteArray) {
        if (uuid == GattUuids.CHAR_BATTERY_LEVEL) {
            val pct = Dg01Protocol.decodeBatteryPercent(value)
            _deviceInfo.update { it.copy(batteryPercent = pct, batteryRawHex = value.toHexString()) }
            log(LogDirection.RX, "Battery notify: ${pct?.let { "$it%" } ?: "?"}", value.toHexString())
            return
        }
        // Always log raw NUS notify frames so we never miss unexpected badge ACKs/errors
        val dc = Dg01Protocol.parseDcShort(value)
        val dcTag = if (dc != null) " [DC cmd=${dc.first} sub=${dc.second}]" else ""
        log(LogDirection.RX, "NUS (${value.size}B)$dcTag", value.toHexString(48))
        nusNotifyChannel.trySend(value.copyOf())
    }

    // --- Low-Level Serialized GATT Primitives ---

    private suspend fun requestMtuSafe(mtu: Int): Int = gattOpMutex.withLock {
        val g = gatt ?: return 23
        val d = CompletableDeferred<Int>()
        pendingMtu = d
        if (!g.requestMtu(mtu)) {
            pendingMtu = null
            return 23
        }
        withTimeoutOrNull(4_000L) { d.await() } ?: 23
    }

    private suspend fun readCharacteristic(ch: BluetoothGattCharacteristic): ByteArray? = gattOpMutex.withLock {
        val g = gatt ?: return null
        val d = CompletableDeferred<Pair<Int, ByteArray>>()
        pendingRead = d
        if (!g.readCharacteristic(ch)) {
            pendingRead = null
            return null
        }
        val res = withTimeoutOrNull(5_000L) { d.await() }
        if (res != null && res.first == BluetoothGatt.GATT_SUCCESS) res.second else null
    }

    private suspend fun enableNotifications(ch: BluetoothGattCharacteristic): Boolean = gattOpMutex.withLock {
        val g = gatt ?: return false
        if (!g.setCharacteristicNotification(ch, true)) return false
        val cccd = ch.getDescriptor(GattUuids.CCCD_DESCRIPTOR) ?: return true
        val d = CompletableDeferred<Int>()
        pendingDescriptorWrite = d
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                g.writeDescriptor(cccd)
            }
        }
        if (!started) {
            pendingDescriptorWrite = null
            return false
        }
        val status = withTimeoutOrNull(5_000L) { d.await() }
        status == BluetoothGatt.GATT_SUCCESS
    }

    private suspend fun writeUartRaw(data: ByteArray, writeWithoutResponse: Boolean): Boolean = gattOpMutex.withLock {
        val g = gatt ?: return false
        val ch = uartTxChar ?: return false
        val props = ch.properties
        val useNoResp = writeWithoutResponse &&
            ((props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)
        val writeType = if (useNoResp) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }

        val d = CompletableDeferred<Int>()
        pendingWrite = d
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(ch, data, writeType) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                ch.writeType = writeType
                ch.value = data
                g.writeCharacteristic(ch)
            }
        }
        if (!started) {
            pendingWrite = null
            return false
        }
        val status = withTimeoutOrNull(8_000L) { d.await() }
        status == BluetoothGatt.GATT_SUCCESS
    }

    private suspend fun writeUartFragmented(
        frame: ByteArray,
        fragmentBytes: Int,
        gapMs: Long,
        writeWithoutResponse: Boolean
    ): Boolean {
        val effectiveFrag = if (fragmentBytes <= 0) {
            (negotiatedMtu - 3).coerceAtLeast(20)
        } else {
            fragmentBytes.coerceAtMost((negotiatedMtu - 3).coerceAtLeast(20))
        }
        if (frame.size <= effectiveFrag) {
            return writeUartRaw(frame, writeWithoutResponse)
        }
        var offset = 0
        var idx = 0
        while (offset < frame.size) {
            if (idx > 0 && gapMs > 0) delay(gapMs)
            val end = (offset + effectiveFrag).coerceAtMost(frame.size)
            val slice = frame.copyOfRange(offset, end)
            if (!writeUartRaw(slice, writeWithoutResponse)) return false
            offset = end
            idx++
        }
        return true
    }

    private fun drainPendingNotifies(): List<ByteArray> {
        val drained = mutableListOf<ByteArray>()
        while (true) {
            val item = nusNotifyChannel.tryReceive().getOrNull() ?: break
            drained += item
        }
        return drained
    }

    // --- High-Level Badge Commands ---

    fun refreshDeviceInfo() {
        scope.launch { refreshDeviceInfoInternal() }
    }

    private suspend fun refreshDeviceInfoInternal() {
        val g = gatt ?: return
        var snap = _deviceInfo.value

        g.getService(GattUuids.DEVICE_INFO_SERVICE)?.let { dis ->
            for (ch in dis.characteristics) {
                if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_READ) == 0) continue
                val raw = readCharacteristic(ch) ?: continue
                val short16 = GattUuids.shortUuid16(ch.uuid)
                val decoded = if (short16 == 0x2A50) {
                    Dg01Protocol.decodePnpId(raw)
                } else {
                    Dg01Protocol.decodeAsciiString(raw)
                }
                log(LogDirection.RX, "DIS ${GattUuids.disCharacteristicTitle(ch.uuid)}: $decoded", raw.toHexString())
                snap = when (short16) {
                    0x2A29 -> snap.copy(manufacturer = decoded)
                    0x2A24 -> snap.copy(model = decoded)
                    0x2A25 -> snap.copy(serial = decoded)
                    0x2A26 -> snap.copy(firmware = decoded)
                    0x2A27 -> snap.copy(hardware = decoded)
                    0x2A28 -> snap.copy(software = decoded)
                    0x2A23 -> snap.copy(systemId = raw.toHexString())
                    0x2A50 -> snap.copy(pnpId = decoded)
                    else -> snap
                }
            }
        }

        batteryChar?.let { ch ->
            if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_READ) != 0) {
                readCharacteristic(ch)?.let { raw ->
                    val pct = Dg01Protocol.decodeBatteryPercent(raw)
                    snap = snap.copy(batteryPercent = pct, batteryRawHex = raw.toHexString())
                    log(LogDirection.RX, "Battery (0x2A19): ${pct?.let { "$it%" } ?: "?"}", raw.toHexString())
                }
            }
        }

        _deviceInfo.value = snap
    }

    fun syncTime() {
        scope.launch {
            val frame = Dg01Protocol.buildSyncTime()
            log(LogDirection.TX, "Sync Time (cmd 18/1)", frame.toHexString())
            val ok = writeUartRaw(frame, writeWithoutResponse = true)
            if (!ok) {
                log(LogDirection.ERROR, "Sync Time write failed")
                return@launch
            }
            val reply = withTimeoutOrNull(1500L) { nusNotifyChannel.receive() }
            if (reply != null) {
                log(LogDirection.RX, "Sync Time reply", reply.toHexString())
            } else {
                log(LogDirection.INFO, "Sync Time sent (no reply needed)")
            }
        }
    }

    fun findBadge() {
        scope.launch {
            val frame = Dg01Protocol.buildFindMe(true)
            log(LogDirection.TX, "Find Badge (cmd 18/11)", frame.toHexString())
            val ok = writeUartRaw(frame, writeWithoutResponse = true)
            log(
                if (ok) LogDirection.INFO else LogDirection.ERROR,
                if (ok) "Find alert sent to badge!" else "Find alert write failed"
            )
        }
    }

    fun readDialDimensions() {
        scope.launch {
            readDialDimensionsInternal()
            delay(80)
            readFreeStorageInternal()
        }
    }

    private suspend fun readFreeStorageInternal(): Long? {
        if (uartTxChar == null) return null
        drainPendingNotifies()
        val frame = Dg01Protocol.buildGetFreeStorage()
        log(LogDirection.TX, "Read Free Storage (cmd 32/4)", frame.toHexString())
        if (!writeUartRaw(frame, writeWithoutResponse = true)) return null
        val asm = CdNotifyAssembler()
        val deadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline) {
            val left = (deadline - System.currentTimeMillis()).coerceAtLeast(50L)
            val data = withTimeoutOrNull(left) { nusNotifyChannel.receive() } ?: break
            for (pkt in asm.push(data)) {
                Dg01Protocol.buildNotifyAck(pkt)?.let { ack ->
                    writeUartRaw(ack, writeWithoutResponse = true)
                }
                val freeBytes = Dg01Protocol.parseFreeStorageBytes(pkt)
                if (freeBytes != null) {
                    _deviceInfo.update { it.copy(freeStorageBytes = freeBytes) }
                    log(LogDirection.INFO, "Free Storage: ${freeBytes / 1024} KiB ($freeBytes B)")
                    return freeBytes
                }
            }
        }
        return null
    }

    private suspend fun queryStreamTokenInternal(): Int {
        if (uartTxChar == null) return Dg01Protocol.BG02_DEFAULT_STREAM_TOKEN
        drainPendingNotifies()
        val frame = Dg01Protocol.buildGetStreamToken()
        log(LogDirection.TX, "Query Transfer Token (cmd 32/3)", frame.toHexString())
        if (!writeUartRaw(frame, writeWithoutResponse = true)) {
            return Dg01Protocol.BG02_DEFAULT_STREAM_TOKEN
        }
        val asm = CdNotifyAssembler()
        val deadline = System.currentTimeMillis() + 2_500L
        while (System.currentTimeMillis() < deadline) {
            val left = (deadline - System.currentTimeMillis()).coerceAtLeast(50L)
            val data = withTimeoutOrNull(left) { nusNotifyChannel.receive() } ?: break
            for (pkt in asm.push(data)) {
                Dg01Protocol.buildNotifyAck(pkt)?.let { ack ->
                    writeUartRaw(ack, writeWithoutResponse = true)
                }
                val token = Dg01Protocol.parseStreamToken(pkt)
                if (token != null) {
                    log(LogDirection.INFO, "Transfer token: 0x${token.toString(16).padStart(8, '0')}")
                    return token
                }
            }
        }
        log(LogDirection.WARN, "Transfer token timeout — falling back to default 0x000015a2")
        return Dg01Protocol.BG02_DEFAULT_STREAM_TOKEN
    }

    private suspend fun readDialDimensionsInternal(): DialClockInfo? {
        if (uartTxChar == null) return null
        drainPendingNotifies()
        val frame = Dg01Protocol.buildGetDialClockInfo()
        log(LogDirection.TX, "Read Dial Info (cmd 32/2)", frame.toHexString())
        if (!writeUartRaw(frame, writeWithoutResponse = true)) {
            log(LogDirection.ERROR, "Failed to write cmd 32/2")
            return null
        }
        val asm = CdNotifyAssembler()
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            val left = (deadline - System.currentTimeMillis()).coerceAtLeast(50L)
            val data = withTimeoutOrNull(left) { nusNotifyChannel.receive() } ?: break
            log(LogDirection.RX, "Notify (${data.size}B)", data.toHexString(32))
            for (pkt in asm.push(data)) {
                val info = Dg01Protocol.parseDialClockInfo(pkt)
                if (info != null) {
                    _deviceInfo.update { it.copy(dialInfo = info) }
                    log(
                        LogDirection.INFO,
                        "Dial Info: ${info.width}×${info.height} (screen=${info.screenType}, grade=${info.grade}, " +
                            "model=${info.mainModel ?: "?"}, config=${info.configByte?.let { "0x${it.toString(16)}" } ?: "none"}, " +
                            "chunk=${info.recommendedChunkSize}B)"
                    )
                    return info
                }
            }
        }
        log(LogDirection.WARN, "No complete cmd 32/2 dial info reply received")
        return null
    }

    fun queryInfoKeys(keys: List<Int> = listOf(16, 20, 10, 12)) {
        scope.launch {
            drainPendingNotifies()
            val asm = CdNotifyAssembler()
            for (key in keys) {
                val frame = Dg01Protocol.buildGetInfoByKey(key)
                log(LogDirection.TX, "Query cmd 26 key $key (${Dg01Protocol.cmd26KeyLabel(key)})", frame.toHexString())
                if (!writeUartRaw(frame, writeWithoutResponse = true)) continue
                val reply = withTimeoutOrNull(2000L) { nusNotifyChannel.receive() }
                if (reply != null) {
                    val dc = Dg01Protocol.parseDcShort(reply)
                    val extra = if (dc != null) " [DC cmd=${dc.first} sub=${dc.second}]" else ""
                    log(LogDirection.RX, "Key $key reply (${reply.size}B)$extra", reply.toHexString())
                    asm.push(reply).forEach { pkt ->
                        val ascii = if (pkt.size > 8) Dg01Protocol.decodeAsciiString(pkt.copyOfRange(8, pkt.size)) else ""
                        log(LogDirection.INFO, "Assembled 0xCD (${pkt.size}B) text=$ascii", pkt.toHexString(48))
                    }
                } else {
                    log(LogDirection.WARN, "Key $key timeout")
                }
                delay(120)
            }
        }
    }

    fun pollStatus(file34: Boolean = false) {
        scope.launch {
            drainPendingNotifies()
            val frame = if (file34) Dg01Protocol.buildGetFileSendStatus() else Dg01Protocol.buildGetDialStatus()
            val label = if (file34) "File Send Status (cmd 35/1)" else "Dial Update Status (cmd 32/1)"
            log(LogDirection.TX, label, frame.toHexString())
            if (!writeUartRaw(frame, writeWithoutResponse = true)) return@launch
            val reply = withTimeoutOrNull(3000L) { nusNotifyChannel.receive() }
            if (reply != null) {
                log(LogDirection.RX, "$label reply", reply.toHexString())
            } else {
                log(LogDirection.WARN, "$label timeout")
            }
        }
    }

    fun probeDialStart(payloadSize: Int, options: UploadOptions) {
        scope.launch {
            drainPendingNotifies()
            val asm = CdNotifyAssembler()
            val probes = listOf(
                "dial31 minimal (5B)" to Dg01Protocol.buildDialStartMinimal(),
                "dial31 minimal + replacePicPos=0 (6B)" to Dg01Protocol.buildDialStartMinimal(replacePicPos = 0),
                "dial31 extended OEM mid4 (17B)" to Dg01Protocol.buildDialStartExtended(
                    fileLength = payloadSize,
                    mid4 = Dg01Protocol.DEFAULT_EXTENDED_MID4
                ),
                "dial31 extended dims mid4 (17B)" to Dg01Protocol.buildDialStartExtended(
                    fileLength = payloadSize,
                    mid4 = Dg01Protocol.mid4FromDimensions(options.width, options.height)
                ),
                "file34 start (8B len+sum)" to Dg01Protocol.buildFile34Start(ByteArray(payloadSize.coerceAtLeast(1)))
            )
            for ((label, frame) in probes) {
                drainPendingNotifies()
                asm.clear()
                log(LogDirection.TX, "PROBE [$label]", frame.toHexString())
                writeUartFragmented(frame, options.gattFragmentBytes, options.gattFragmentGapMs, options.writeWithoutResponse)
                val end = System.currentTimeMillis() + 2_500L
                var gotReply = false
                while (System.currentTimeMillis() < end) {
                    val data = withTimeoutOrNull(300L) { nusNotifyChannel.receive() } ?: continue
                    gotReply = true
                    asm.push(data).forEach { pkt ->
                        val st = Dg01Protocol.parseDialWatchAckStatus(pkt, looseAck = true)
                        log(LogDirection.INFO, "  PROBE [$label] 0xCD status=$st", pkt.toHexString(48))
                    }
                }
                if (!gotReply) {
                    log(LogDirection.WARN, "  PROBE [$label] -> no reply (2.5s)")
                }
                delay(200)
            }
            log(LogDirection.INFO, "Handshake probe matrix complete.")
        }
    }

    // --- Watchface / Image Upload State Machine ---

    private var uploadJob: Job? = null

    fun cancelUpload() {
        uploadJob?.cancel()
        uploadJob = null
        _uploadProgress.update {
            it.copy(isActive = false, phase = "Cancelled", error = "Upload cancelled by user")
        }
        log(LogDirection.WARN, "Upload cancelled by user.")
    }

    fun uploadPayload(payload: ByteArray, options: UploadOptions) {
        if (_connectionState.value != ConnectionState.READY || uartTxChar == null) {
            _uploadProgress.value = UploadProgress(error = "Not connected to a DG01 badge")
            return
        }
        uploadJob?.cancel()
        uploadJob = scope.launch {
            try {
                executeUpload(payload, options)
            } catch (t: Throwable) {
                val msg = t.message ?: t.javaClass.simpleName
                log(LogDirection.ERROR, "Upload failed: $msg")
                _uploadProgress.update { it.copy(isActive = false, phase = "Failed", error = msg) }
            }
        }
    }

    private suspend fun executeUpload(payload: ByteArray, options: UploadOptions) {
        val isBg02Jpeg = options.protocol == UploadProtocol.BG02_JPEG
        val isBg02Avi = options.protocol == UploadProtocol.BG02_AVI
        val isBg02Media = isBg02Jpeg || isBg02Avi
        val useFile34 = options.protocol == UploadProtocol.FILE_34
        val dialInfo = _deviceInfo.value.dialInfo
        val chunkSize = if (isBg02Media) {
            dialInfo?.maxStreamChunkSize ?: Dg01Protocol.BG02_JPEG_CHUNK_SIZE
        } else {
            (options.chunkSizeOverride ?: dialInfo?.recommendedChunkSize ?: 200).coerceIn(20, 512)
        }
        val effectiveWriteNoResp = if (isBg02Media) options.fastMtuUpload else options.writeWithoutResponse
        val effectiveFrag = if (isBg02Media) {
            if (options.fastMtuUpload) (negotiatedMtu - 3).coerceIn(20, 487) else 20
        } else {
            options.gattFragmentBytes
        }
        val effectiveGapMs = if (isBg02Media) {
            if (options.fastMtuUpload) 4L else 3L
        } else {
            options.gattFragmentGapMs
        }
        val totalChunks = (payload.size + chunkSize - 1) / chunkSize
        val startTime = System.currentTimeMillis()

        // Optional battery safety gate
        if (options.minBatteryPercent > 0) {
            val bat = _deviceInfo.value.batteryPercent
            if (bat != null && bat < options.minBatteryPercent) {
                error("Badge battery $bat% is below minimum ${options.minBatteryPercent}%")
            }
        }

        _uploadProgress.value = UploadProgress(
            isActive = true,
            phase = "Preparing transfer…",
            totalChunks = totalChunks,
            totalBytes = payload.size
        )

        drainPendingNotifies()
        val asm = CdNotifyAssembler()

        // 1. Preflight / dynamic transfer token
        val streamToken = if (isBg02Media) {
            _uploadProgress.update { it.copy(phase = "Requesting transfer token…") }
            queryStreamTokenInternal()
        } else {
            if (options.preflight != PreflightMode.NONE) {
                _uploadProgress.update { it.copy(phase = "Running preflight (${options.preflight.label})…") }
                runPreflight(options, asm)
                delay(200)
            }
            Dg01Protocol.BG02_DEFAULT_STREAM_TOKEN
        }

        // 2. Start frame
        _uploadProgress.update { it.copy(phase = "Sending start handshake…") }
        val startFrame = when {
            isBg02Avi -> Dg01Protocol.buildBg02MediaStart(
                payloadLength = payload.size,
                mediaType = Dg01Protocol.MEDIA_TYPE_AVI,
                streamToken = streamToken
            )
            isBg02Jpeg -> Dg01Protocol.buildBg02MediaStart(
                payloadLength = payload.size,
                mediaType = Dg01Protocol.MEDIA_TYPE_JPEG,
                streamToken = streamToken
            )
            useFile34 -> Dg01Protocol.buildFile34Start(payload)
            options.extendedDialStart -> {
                val mid4 = if (options.mid4FromDims) {
                    Dg01Protocol.mid4FromDimensions(options.width, options.height)
                } else {
                    Dg01Protocol.DEFAULT_EXTENDED_MID4
                }
                Dg01Protocol.buildDialStartExtended(fileLength = payload.size, mid4 = mid4)
            }
            else -> Dg01Protocol.buildDialStartMinimal()
        }

        log(
            LogDirection.TX,
            "Upload START (${options.protocol.label}, ${payload.size}B, chunk=${chunkSize}B, frag=${effectiveFrag}B, noResp=$effectiveWriteNoResp)",
            startFrame.toHexString()
        )
        if (!writeUartFragmented(startFrame, effectiveFrag, effectiveGapMs, effectiveWriteNoResp)) {
            error("Failed to write start frame")
        }

        if (options.skipStartAck && !useFile34 && !isBg02Media) {
            log(LogDirection.WARN, "Skipping start ACK (--skip-start-ack)")
            delay(150)
            drainPendingNotifies()
        } else {
            waitForAckStatus(
                asm = asm,
                wantStatus = 1000,
                timeoutMs = maxOf(options.stepTimeoutMs, 15_000L),
                useFile34 = useFile34,
                looseAck = options.looseAck,
                allowStartBanner = !isBg02Media,
                sendNotifyAck = isBg02Media,
                writeWithoutResponse = effectiveWriteNoResp
            )
            log(LogDirection.INFO, "Start ACK received (1000)")
        }

        // 3. Chunk loop
        var offset = 0
        var seq = 1
        val maxAttempts = 1 + options.chunkWriteRetries.coerceAtLeast(0)

        while (offset < payload.size) {
            val end = (offset + chunkSize).coerceAtMost(payload.size)
            val piece = payload.copyOfRange(offset, end)
            val frame = when {
                isBg02Media -> Dg01Protocol.buildBg02JpegChunk(seq, piece)
                useFile34 -> Dg01Protocol.buildFile34Chunk(seq, piece)
                else -> Dg01Protocol.buildDialFileChunk(seq, piece)
            }

            var sentOk = false
            var lastErr: Throwable? = null
            for (attempt in 1..maxAttempts) {
                if (!writeUartFragmented(frame, effectiveFrag, effectiveGapMs, effectiveWriteNoResp)) {
                    lastErr = IllegalStateException("GATT write failed on chunk $seq")
                    continue
                }
                if (options.blindChunks && !isBg02Media) {
                    delay(options.blindChunkGapMs.coerceAtLeast(5L))
                    sentOk = true
                    break
                }
                try {
                    waitForAckStatus(
                        asm = asm,
                        wantStatus = 1000 + seq,
                        timeoutMs = maxOf(options.stepTimeoutMs, 15_000L),
                        useFile34 = useFile34,
                        looseAck = options.looseAck,
                        allowStartBanner = false,
                        sendNotifyAck = isBg02Media,
                        writeWithoutResponse = effectiveWriteNoResp
                    )
                    sentOk = true
                    break
                } catch (t: Throwable) {
                    lastErr = t
                    if (attempt < maxAttempts) {
                        log(LogDirection.WARN, "Chunk $seq ACK retry ($attempt/$maxAttempts): ${t.message}")
                    }
                }
            }
            if (!sentOk) {
                throw lastErr ?: IllegalStateException("Chunk $seq failed")
            }

            offset = end
            val elapsedSec = ((System.currentTimeMillis() - startTime) / 1000f).coerceAtLeast(0.1f)
            _uploadProgress.update {
                it.copy(
                    phase = "Uploading chunk $seq / $totalChunks…",
                    currentChunk = seq,
                    bytesSent = offset,
                    bytesPerSecond = offset / elapsedSec
                )
            }
            if (isBg02Media || seq == 1 || seq % 50 == 0 || offset >= payload.size) {
                log(LogDirection.TX, "Chunk $seq/$totalChunks ($offset/${payload.size} B)")
            }
            seq++
        }

        // 4. Finish frame
        _uploadProgress.update { it.copy(phase = "Finalizing & verifying checksum…") }
        val finishFrame = if (useFile34) {
            Dg01Protocol.buildFile34Finish()
        } else {
            Dg01Protocol.buildDialFinish(payload, sumOnly = if (isBg02Media) true else options.finishSumOnly)
        }
        log(LogDirection.TX, "Upload FINISH", finishFrame.toHexString())
        if (!writeUartFragmented(finishFrame, effectiveFrag, effectiveGapMs, effectiveWriteNoResp)) {
            error("Failed to write finish frame")
        }

        if (options.skipFinishAck && !isBg02Media) {
            delay(250)
            drainPendingNotifies()
            log(LogDirection.INFO, "Finish sent (ACK skipped). Check badge display!")
        } else {
            waitForAckStatus(
                asm = asm,
                wantStatus = 2,
                timeoutMs = maxOf(options.stepTimeoutMs, 15_000L),
                useFile34 = useFile34,
                looseAck = options.looseAck,
                allowStartBanner = false,
                sendNotifyAck = isBg02Media,
                writeWithoutResponse = effectiveWriteNoResp
            )
            log(LogDirection.INFO, "Badge confirmed upload success (status 2)!")
        }

        val elapsedSec = ((System.currentTimeMillis() - startTime) / 1000f).coerceAtLeast(0.1f)
        _uploadProgress.value = UploadProgress(
            isActive = false,
            phase = "Upload complete (${String.format("%.1f", elapsedSec)}s)",
            currentChunk = totalChunks,
            totalChunks = totalChunks,
            bytesSent = payload.size,
            totalBytes = payload.size,
            bytesPerSecond = payload.size / elapsedSec,
            completed = true
        )

        if (isBg02Media) {
            delay(250)
            readFreeStorageInternal()
        }
    }

    private suspend fun runPreflight(options: UploadOptions, asm: CdNotifyAssembler) {
        val steps = when (options.preflight) {
            PreflightMode.UPLOAD2_CAPTURE -> Dg01Protocol.buildPreflightUpload2Sequence()
            PreflightMode.BASIC -> Dg01Protocol.buildPreflightBasicSequence()
            PreflightMode.NONE -> return
        }
        for (step in steps) {
            log(LogDirection.TX, "Preflight: ${step.label}", step.frame.toHexString())
            writeUartRaw(step.frame, writeWithoutResponse = options.writeWithoutResponse)
            delay(step.delayAfterMs)
            for (n in drainPendingNotifies()) {
                asm.push(n)
            }
        }
    }

    private suspend fun waitForAckStatus(
        asm: CdNotifyAssembler,
        wantStatus: Int,
        timeoutMs: Long,
        useFile34: Boolean,
        looseAck: Boolean,
        allowStartBanner: Boolean,
        sendNotifyAck: Boolean = false,
        writeWithoutResponse: Boolean = true
    ) {
        withTimeout(timeoutMs) {
            while (true) {
                val data = nusNotifyChannel.receive()
                // Short 0xDC ACK handling (transport-level ack vs protocol status)
                // Note: BG02/DG01 sends `DC 1F 02` immediately followed (~1ms) by `CD 20 01 status=1000`.
                // Wait for the authoritative `0xCD` status for dial31 start/finish unless cmd==0 short ACK.
                val dc = Dg01Protocol.parseDcShort(data)
                if (dc != null && !sendNotifyAck) {
                    val (cmd, sub) = dc
                    if (useFile34) {
                        if (cmd == Dg01Protocol.CMD_FILE_UART && sub == 2 && wantStatus == 1000) return@withTimeout
                        if (cmd == Dg01Protocol.CMD_FILE_UART && sub == 3 && wantStatus == 2) return@withTimeout
                    } else {
                        if (cmd == 0 && (wantStatus == 1000 || sub == (wantStatus - 1000) || (sub == (wantStatus - 1000) and 0xFF))) {
                            return@withTimeout
                        }
                    }
                }

                for (pkt in asm.push(data)) {
                    if (sendNotifyAck) {
                        Dg01Protocol.buildNotifyAck(pkt)?.let { ack ->
                            writeUartRaw(ack, writeWithoutResponse = writeWithoutResponse)
                        }
                    }
                    if (wantStatus == 1000 && allowStartBanner && Dg01Protocol.isDialStartBannerCd(pkt)) {
                        log(LogDirection.RX, "Dial start banner ACK (0xCD)", pkt.toHexString())
                        return@withTimeout
                    }
                    val code = Dg01Protocol.parseDialWatchAckStatus(pkt, looseAck = looseAck)
                    if (code != null) {
                        if (code == wantStatus) return@withTimeout
                        if (code < 1000 && Dg01Protocol.isFatalWatchThemeStatus(code)) {
                            val msg = Dg01Protocol.watchThemeErrorMessage(code)
                                ?: "Fatal badge error status=$code"
                            error(msg)
                        }
                        log(LogDirection.RX, "Unexpected status $code (waiting for $wantStatus)", pkt.toHexString())
                    }
                }
            }
        }
    }
}
