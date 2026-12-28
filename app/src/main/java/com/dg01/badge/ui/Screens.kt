package com.dg01.badge.ui

import android.graphics.Color as AndroidColor
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dg01.badge.ble.ConnectionState
import com.dg01.badge.ble.LogDirection
import com.dg01.badge.ble.PreflightMode
import com.dg01.badge.ble.ProtocolLogEntry
import com.dg01.badge.ble.ScannedBadge
import com.dg01.badge.ble.UploadProtocol
import com.dg01.badge.imaging.BadgeEncodingFormat
import com.dg01.badge.imaging.CyberAnimStyle
import com.dg01.badge.imaging.ImageScaleMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun Dg01AppShell(
    viewModel: BadgeViewModel,
    hasBlePermissions: Boolean,
    onRequestPermissions: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val connectionState by viewModel.ble.connectionState.collectAsState()
    val connectedDevice by viewModel.ble.connectedDevice.collectAsState()
    val deviceInfo by viewModel.ble.deviceInfo.collectAsState()

    val tabs = listOf(
        Triple("Connect", Icons.Default.Bluetooth, 0),
        Triple("Badge", Icons.Default.Info, 1),
        Triple("Studio", Icons.Default.Brush, 2),
        Triple("Console", Icons.Default.Terminal, 3)
    )

    Scaffold(
        containerColor = BgDark,
        topBar = {
            TopStatusBar(
                connectionState = connectionState,
                device = connectedDevice,
                batteryPercent = deviceInfo.batteryPercent,
                onDisconnect = { viewModel.disconnect() }
            )
        },
        bottomBar = {
            NavigationBar(containerColor = SurfaceDark) {
                tabs.forEach { (label, icon, idx) ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> ConnectTab(
                    viewModel = viewModel,
                    hasBlePermissions = hasBlePermissions,
                    onRequestPermissions = onRequestPermissions,
                    onConnectedNavigate = { selectedTab = 1 }
                )
                1 -> DashboardTab(viewModel = viewModel)
                2 -> StudioTab(viewModel = viewModel)
                3 -> ConsoleTab(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun TopStatusBar(
    connectionState: ConnectionState,
    device: ScannedBadge?,
    batteryPercent: Int?,
    onDisconnect: () -> Unit
) {
    val dotColor = when (connectionState) {
        ConnectionState.READY -> AccentEmerald
        ConnectionState.CONNECTING, ConnectionState.DISCOVERING -> AccentAmber
        ConnectionState.ERROR -> AccentRose
        ConnectionState.DISCONNECTED -> TextSecondary
    }
    val statusText = when (connectionState) {
        ConnectionState.READY -> "${device?.name ?: "DG01"} • Connected"
        ConnectionState.CONNECTING -> "Connecting…"
        ConnectionState.DISCOVERING -> "Discovering GATT…"
        ConnectionState.ERROR -> "Connection Error"
        ConnectionState.DISCONNECTED -> "Not Connected"
    }

    Surface(color = SurfaceDark, tonalElevation = 2.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "DG01 Badge Studio",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (batteryPercent != null && connectionState == ConnectionState.READY) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = SurfaceVariantDark
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.BatteryChargingFull,
                                contentDescription = null,
                                tint = if (batteryPercent < 25) AccentRose else AccentEmerald,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "$batteryPercent%",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                        }
                    }
                }
                if (connectionState == ConnectionState.READY || connectionState == ConnectionState.CONNECTING) {
                    TextButton(onClick = onDisconnect) {
                        Text("Disconnect", color = AccentRose)
                    }
                }
            }
        }
    }
}

// =========================================================================
// TAB 1: CONNECT / SCANNER
// =========================================================================

@Composable
private fun ConnectTab(
    viewModel: BadgeViewModel,
    hasBlePermissions: Boolean,
    onRequestPermissions: () -> Unit,
    onConnectedNavigate: () -> Unit
) {
    val isScanning by viewModel.ble.isScanning.collectAsState()
    val devices by viewModel.ble.scannedDevices.collectAsState()
    val connectionState by viewModel.ble.connectionState.collectAsState()
    val connectedDevice by viewModel.ble.connectedDevice.collectAsState()
    var showAllDevices by remember { mutableStateOf(false) }

    val filtered = remember(devices, showAllDevices) {
        if (showAllDevices) devices else devices.filter { it.isLikelyDg01 }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!hasBlePermissions) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
                    border = BorderStroke(1.dp, AccentAmber.copy(alpha = 0.5f))
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Bluetooth Permissions Needed",
                            style = MaterialTheme.typography.titleSmall,
                            color = AccentAmber,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Grant Nearby Devices / Bluetooth access to scan for your DG01 (CCC6865) badge over BLE.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Button(onClick = onRequestPermissions) {
                            Text("Grant Bluetooth Permissions")
                        }
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "BLE Badge Scanner",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Looks for DG01, CCC6865, 7e40 NUS & company ID 0xAA01.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Button(
                            onClick = {
                                if (!hasBlePermissions) {
                                    onRequestPermissions()
                                } else if (isScanning) {
                                    viewModel.stopScan()
                                } else {
                                    viewModel.startScan()
                                }
                            }
                        ) {
                            if (isScanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Stop")
                            } else {
                                Icon(Icons.Default.BluetoothSearching, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Scan")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Show all nearby BLE peripherals (${devices.size})",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Switch(checked = showAllDevices, onCheckedChange = { showAllDevices = it })
                    }

                    Text(
                        "Tip: The DG01 holds only one active BLE link. Disconnect SuperBand if your badge doesn't appear.",
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentCyan.copy(alpha = 0.85f)
                    )
                }
            }
        }

        if (connectionState == ConnectionState.READY && connectedDevice != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
                    border = BorderStroke(1.dp, AccentEmerald.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.BluetoothConnected, null, tint = AccentEmerald)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(connectedDevice!!.name, fontWeight = FontWeight.Bold)
                                Text(
                                    connectedDevice!!.address,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextSecondary
                                )
                            }
                        }
                        OutlinedButton(onClick = onConnectedNavigate) {
                            Text("Open Badge")
                        }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isScanning) {
                            "Listening for DG01 / CCC6865 advertisements…"
                        } else if (devices.isNotEmpty()) {
                            "No DG01-named devices matched. Toggle \"Show all nearby BLE peripherals\" above."
                        } else {
                            "Tap Scan to discover your badge."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        } else {
            items(filtered, key = { it.address }) { badge ->
                ScannedDeviceCard(
                    badge = badge,
                    isConnected = connectedDevice?.address == badge.address && connectionState == ConnectionState.READY,
                    onConnect = { viewModel.connect(badge) }
                )
            }
        }
    }
}

@Composable
private fun ScannedDeviceCard(
    badge: ScannedBadge,
    isConnected: Boolean,
    onConnect: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = if (badge.isLikelyDg01) BorderStroke(1.dp, AccentCyan.copy(alpha = 0.4f)) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = badge.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (badge.isLikelyDg01) {
                        Surface(
                            color = AccentCyan.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                "DG01",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = AccentCyan,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Text(
                    text = "${badge.address}  •  ${badge.rssi} dBm",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = TextSecondary
                )
                if (badge.manufacturerDataHex != null) {
                    Text(
                        text = "0xAA01: ${badge.manufacturerDataHex}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = AccentViolet,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onConnect,
                enabled = !isConnected,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(if (isConnected) "Active" else "Connect")
            }
        }
    }
}

// =========================================================================
// TAB 2: BADGE DASHBOARD (DIS / BATTERY / TIME / FIND / DIAL DIMS)
// =========================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DashboardTab(viewModel: BadgeViewModel) {
    val connectionState by viewModel.ble.connectionState.collectAsState()
    val info by viewModel.ble.deviceInfo.collectAsState()
    val isReady = connectionState == ConnectionState.READY

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Quick Actions Card
        Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Quick Controls", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ActionPill("Sync Time", Icons.Default.Schedule, enabled = isReady) { viewModel.syncTime() }
                    ActionPill("Find Badge", Icons.Default.FlashOn, enabled = isReady) { viewModel.findBadge() }
                    ActionPill("Dial Dims (32/2)", Icons.Default.Tune, enabled = isReady) { viewModel.readDialDimensions() }
                    ActionPill("Refresh GATT", Icons.Default.Refresh, enabled = isReady) { viewModel.refreshDeviceInfo() }
                }
                if (!isReady) {
                    Text(
                        "Connect to a DG01 badge on the Connect tab to enable live controls.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // Battery & UART Card
        Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Battery & Link", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = info.batteryPercent?.let { "$it%" } ?: "—",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            info.batteryPercent == null -> TextSecondary
                            info.batteryPercent!! < 25 -> AccentRose
                            else -> AccentEmerald
                        }
                    )
                }
                if (info.batteryPercent != null) {
                    LinearProgressIndicator(
                        progress = { (info.batteryPercent!! / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = if (info.batteryPercent!! < 25) AccentRose else AccentEmerald,
                        trackColor = SurfaceVariantDark
                    )
                }
                InfoRow("UART Service", info.uartProfile ?: "—")
                InfoRow("Battery Raw (0x2A19)", info.batteryRawHex ?: "—")
                if (info.discoveredServices.isNotEmpty()) {
                    InfoRow("GATT Services", info.discoveredServices.joinToString(", "))
                }
            }
        }

        // Dial Geometry Card
        Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Display / Dial Geometry (cmd 32/2)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                val dial = info.dialInfo
                if (dial != null) {
                    InfoRow("Resolution", "${dial.width} × ${dial.height} px")
                    InfoRow("Screen Type / Grade", "${dial.screenType} / ${dial.grade}")
                    InfoRow("Model / MCU", listOfNotNull(dial.mainModel, dial.mchModel).joinToString(" • ").ifEmpty { "—" })
                    InfoRow(
                        "Config / Max Chunk",
                        "${dial.configByte?.let { "0x${it.toString(16).padStart(2, '0')}" } ?: "none"} → ${dial.maxStreamChunkSize ?: dial.recommendedChunkSize} B"
                    )
                    InfoRow(
                        "Free Flash Storage",
                        info.freeStorageBytes?.let { "${it / 1024} KiB ($it B)" } ?: "—"
                    )
                } else {
                    Text(
                        "Not queried yet. Tap \"Dial Dims (32/2)\" above after connecting.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // Device Information Service (0x180A)
        Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Device Information (0x180A)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                InfoRow("Manufacturer", info.manufacturer ?: "—")
                InfoRow("Model Number", info.model ?: "—")
                InfoRow("Hardware Rev", info.hardware ?: "—")
                InfoRow("Firmware Rev", info.firmware ?: "—")
                InfoRow("Software Rev", info.software ?: "—")
                InfoRow("Serial Number", info.serial ?: "—")
                InfoRow("PnP ID", info.pnpId ?: "—")
            }
        }
    }
}

@Composable
private fun ActionPill(label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = SurfaceVariantDark,
            contentColor = AccentCyan
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Icon(icon, null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.weight(0.42f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = TextPrimary,
            modifier = Modifier.weight(0.58f)
        )
    }
}

// =========================================================================
// TAB 3: IMAGE / WATCHFACE STUDIO
// =========================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StudioTab(viewModel: BadgeViewModel) {
    val studio by viewModel.studio.collectAsState()
    val connectionState by viewModel.ble.connectionState.collectAsState()
    val progress by viewModel.ble.uploadProgress.collectAsState()
    var showAdvanced by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) viewModel.onPhotoSelected(uri)
    }
    val animPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) viewModel.onAnimationMediaSelected(uri)
    }
    val binPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) viewModel.onRawBinSelected(uri)
    }

    var animFrameIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(studio.sourceMode, studio.animFrames, studio.animFps) {
        if (studio.sourceMode == StudioSourceMode.ANIMATION && studio.animFrames.size > 1) {
            val frameDelay = (1000L / studio.animFps.coerceIn(1, 30)).coerceAtLeast(33L)
            while (true) {
                delay(frameDelay)
                animFrameIndex = (animFrameIndex + 1) % studio.animFrames.size
            }
        } else {
            animFrameIndex = 0
        }
    }

    val isReady = connectionState == ConnectionState.READY

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Round Badge Live Preview Bezel
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(228.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(listOf(Color(0xFF283754), Color(0xFF101726)))
                    )
                    .border(3.dp, AccentCyan.copy(alpha = 0.5f), CircleShape)
                    .padding(10.dp),
                contentAlignment = Alignment.Center
            ) {
                val bmp = if (studio.sourceMode == StudioSourceMode.ANIMATION && studio.animFrames.isNotEmpty()) {
                    studio.animFrames[animFrameIndex % studio.animFrames.size]
                } else {
                    studio.previewBitmap
                }
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "DG01 round preview",
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                    )
                }
            }
        }

        // Source Mode Selector
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            StudioSourceMode.entries.forEach { mode ->
                FilterChip(
                    selected = studio.sourceMode == mode,
                    onClick = { viewModel.setSourceMode(mode) },
                    label = { Text(mode.label) }
                )
            }
        }

        // Source-specific Controls
        Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (studio.sourceMode) {
                    StudioSourceMode.NAME_BADGE -> {
                        Text("Custom Cyber Badge", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = studio.badgeTitle,
                            onValueChange = { viewModel.updateNameBadge(title = it) },
                            label = { Text("Main Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = studio.badgeSubtitle,
                            onValueChange = { viewModel.updateNameBadge(subtitle = it) },
                            label = { Text("Subtitle / Handle") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        ColorSwatchRow(
                            selected = studio.accentColorInt,
                            colors = listOf(
                                AndroidColor.rgb(56, 189, 248),
                                AndroidColor.rgb(167, 139, 250),
                                AndroidColor.rgb(52, 211, 153),
                                AndroidColor.rgb(251, 191, 36),
                                AndroidColor.rgb(251, 113, 133)
                            ),
                            onSelect = { viewModel.updateNameBadge(accentColor = it) }
                        )
                    }

                    StudioSourceMode.ANIMATION -> {
                        Text("MJPEG AVI Animation", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AnimationInputKind.entries.forEach { kind ->
                                FilterChip(
                                    selected = studio.animInputKind == kind,
                                    onClick = { viewModel.setAnimationInputKind(kind) },
                                    label = { Text(kind.label) }
                                )
                            }
                        }

                        if (studio.animInputKind == AnimationInputKind.CYBER_LOOP) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CyberAnimStyle.entries.forEach { style ->
                                    FilterChip(
                                        selected = studio.cyberAnimStyle == style,
                                        onClick = { viewModel.setCyberAnimStyle(style) },
                                        label = { Text(style.label) }
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = studio.badgeTitle,
                                onValueChange = { viewModel.updateNameBadge(title = it) },
                                label = { Text("Main Title") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = studio.badgeSubtitle,
                                onValueChange = { viewModel.updateNameBadge(subtitle = it) },
                                label = { Text("Subtitle / Handle") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            ColorSwatchRow(
                                selected = studio.accentColorInt,
                                colors = listOf(
                                    AndroidColor.rgb(56, 189, 248),
                                    AndroidColor.rgb(167, 139, 250),
                                    AndroidColor.rgb(52, 211, 153),
                                    AndroidColor.rgb(251, 191, 36),
                                    AndroidColor.rgb(251, 113, 133)
                                ),
                                onSelect = { viewModel.updateNameBadge(accentColor = it) }
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        studio.animSourceLabel ?: "Pick an animated GIF or short video",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (studio.animFrames.isNotEmpty()) {
                                        Text(
                                            "${studio.animFrames.size} frames extracted @ ${studio.animFps} FPS",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = AccentEmerald
                                        )
                                    }
                                }
                                Button(onClick = { animPicker.launch(arrayOf("image/gif", "video/*")) }) {
                                    Text("Pick GIF / Video")
                                }
                            }
                            Text(
                                "Max Clip Length: ${String.format("%.1fs", studio.animMaxDurationSec)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                            Slider(
                                value = studio.animMaxDurationSec,
                                onValueChange = { viewModel.setAnimDuration(it) },
                                valueRange = 1f..6f,
                                steps = 9
                            )
                        }

                        Text("Playback Speed: ${studio.animFps} FPS (${studio.animFrames.size} frames)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Slider(
                            value = studio.animFps.toFloat(),
                            onValueChange = { viewModel.setAnimFps(it.toInt()) },
                            valueRange = 2f..15f,
                            steps = 12
                        )
                        if (studio.lastEncodeSummary != null && studio.lastEncodedSize != null) {
                            Text(
                                "Last AVI: ${studio.lastEncodedSize!! / 1024} KiB — ${studio.lastEncodeSummary}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = AccentCyan
                            )
                        }
                    }

                    StudioSourceMode.PHOTO -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Photo / Image Import", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Button(onClick = { photoPicker.launch("image/*") }) {
                                Icon(Icons.Default.Image, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Choose Image")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = studio.scaleMode == ImageScaleMode.CENTER_CROP,
                                onClick = { viewModel.updatePhotoTransform(scaleMode = ImageScaleMode.CENTER_CROP) },
                                label = { Text("Fill Circle") }
                            )
                            FilterChip(
                                selected = studio.scaleMode == ImageScaleMode.FIT_INSIDE,
                                onClick = { viewModel.updatePhotoTransform(scaleMode = ImageScaleMode.FIT_INSIDE) },
                                label = { Text("Fit Inside") }
                            )
                        }
                        Text("Zoom: ${String.format("%.2fx", studio.zoom)}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Slider(
                            value = studio.zoom,
                            onValueChange = { viewModel.updatePhotoTransform(zoom = it) },
                            valueRange = 0.7f..3.0f
                        )
                        Text("Pan X / Y", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Slider(
                            value = studio.offsetX,
                            onValueChange = { viewModel.updatePhotoTransform(offsetX = it) },
                            valueRange = -0.5f..0.5f
                        )
                        Slider(
                            value = studio.offsetY,
                            onValueChange = { viewModel.updatePhotoTransform(offsetY = it) },
                            valueRange = -0.5f..0.5f
                        )
                    }

                    StudioSourceMode.SOLID -> {
                        Text("Solid Color Test Pattern", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        ColorSwatchRow(
                            selected = studio.solidColorInt,
                            colors = listOf(
                                AndroidColor.rgb(255, 0, 0),
                                AndroidColor.rgb(0, 210, 120),
                                AndroidColor.rgb(0, 160, 255),
                                AndroidColor.rgb(255, 200, 0),
                                AndroidColor.rgb(255, 255, 255),
                                AndroidColor.rgb(180, 60, 255)
                            ),
                            onSelect = { viewModel.updateSolidColor(it) }
                        )
                    }

                    StudioSourceMode.RAW_BIN -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Pre-Encoded Binary (.bin)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    studio.rawBinName?.let { "$it (${studio.rawBinBytes?.size ?: 0} bytes)" }
                                        ?: "Pick an RU50 or RGB565 .bin file",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Button(onClick = { binPicker.launch("*/*") }) {
                                Text("Pick .bin")
                            }
                        }
                    }
                }
            }
        }

        // Encoding Format Card
        if (studio.sourceMode != StudioSourceMode.RAW_BIN && studio.sourceMode != StudioSourceMode.ANIMATION) {
            Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Encoding Format (${studio.uploadOptions.width}×${studio.uploadOptions.height})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            BadgeEncodingFormat.BG02_JPEG,
                            BadgeEncodingFormat.RU50_ETC2,
                            BadgeEncodingFormat.RGB565_LE,
                            BadgeEncodingFormat.RGB565_BE
                        ).forEach { fmt ->
                            FilterChip(
                                selected = studio.encodingFormat == fmt,
                                onClick = { viewModel.setEncodingFormat(fmt) },
                                label = { Text(fmt.label) }
                            )
                        }
                    }
                    Text(
                        studio.encodingFormat.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    if (studio.lastEncodedSize != null) {
                        Text(
                            "Last encoded: ${studio.lastEncodedSize} bytes (${studio.lastEncodeMs ?: 0} ms)",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = AccentCyan
                        )
                    }
                }
            }
        }

        // Collapsible Protocol Tuning Card (full dg01-ble parity!)
        Card(colors = CardDefaults.cardColors(containerColor = SurfaceDark)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAdvanced = !showAdvanced },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Protocol & Transfer Tuning", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Icon(if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                }

                if (showAdvanced) {
                    val opts = studio.uploadOptions
                    HorizontalDivider(color = SurfaceVariantDark)

                    Text("Upload Protocol", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        UploadProtocol.entries.forEach { p ->
                            FilterChip(
                                selected = opts.protocol == p,
                                onClick = { viewModel.updateUploadOptions { it.copy(protocol = p) } },
                                label = { Text(p.label) }
                            )
                        }
                    }

                    Text("Preflight Handshake", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PreflightMode.entries.forEach { m ->
                            FilterChip(
                                selected = opts.preflight == m,
                                onClick = { viewModel.updateUploadOptions { it.copy(preflight = m) } },
                                label = { Text(m.label) }
                            )
                        }
                    }

                    Text("Chunk Size", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(null to "Auto (120/200)", 120 to "120 B", 200 to "200 B").forEach { (sz, lbl) ->
                            FilterChip(
                                selected = opts.chunkSizeOverride == sz,
                                onClick = { viewModel.updateUploadOptions { it.copy(chunkSizeOverride = sz) } },
                                label = { Text(lbl) }
                            )
                        }
                    }

                    ToggleOption(
                        label = "Fast MTU upload (up to 487B/write, BG02 JPEG & AVI)",
                        checked = opts.fastMtuUpload
                    ) { v -> viewModel.updateUploadOptions { it.copy(fastMtuUpload = v) } }

                    ToggleOption(
                        label = "Extended 17-byte dial start (upload-2 capture)",
                        checked = opts.extendedDialStart
                    ) { v -> viewModel.updateUploadOptions { it.copy(extendedDialStart = v) } }

                    ToggleOption(
                        label = "Finish frame: 4-byte sum-only (iOS capture)",
                        checked = opts.finishSumOnly
                    ) { v -> viewModel.updateUploadOptions { it.copy(finishSumOnly = v) } }

                    ToggleOption(
                        label = "20-byte GATT fragmentation (3 ms gap)",
                        checked = opts.gattFragmentBytes == 20
                    ) { v -> viewModel.updateUploadOptions { it.copy(gattFragmentBytes = if (v) 20 else 0) } }

                    ToggleOption(
                        label = "Blind chunks (don't wait for per-chunk ACK)",
                        checked = opts.blindChunks
                    ) { v -> viewModel.updateUploadOptions { it.copy(blindChunks = v) } }

                    ToggleOption(
                        label = "Skip start ACK wait",
                        checked = opts.skipStartAck
                    ) { v -> viewModel.updateUploadOptions { it.copy(skipStartAck = v) } }

                    ToggleOption(
                        label = "Skip finish ACK wait",
                        checked = opts.skipFinishAck
                    ) { v -> viewModel.updateUploadOptions { it.copy(skipFinishAck = v) } }

                    ToggleOption(
                        label = "Loose ACK parsing (accept any 0xCD int)",
                        checked = opts.looseAck
                    ) { v -> viewModel.updateUploadOptions { it.copy(looseAck = v) } }
                }
            }
        }

        // Upload Progress / Action Card
        if (progress.isActive || progress.completed || progress.error != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = SurfaceVariantDark),
                border = BorderStroke(
                    1.dp,
                    when {
                        progress.error != null -> AccentRose
                        progress.completed -> AccentEmerald
                        else -> AccentCyan
                    }
                )
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            progress.phase.ifEmpty { if (progress.error != null) "Error" else "" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = when {
                                progress.error != null -> AccentRose
                                progress.completed -> AccentEmerald
                                else -> TextPrimary
                            }
                        )
                        if (progress.isActive) {
                            IconButton(onClick = { viewModel.cancelUpload() }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Cancel, "Cancel", tint = AccentRose)
                            }
                        } else if (progress.completed) {
                            Icon(Icons.Default.CheckCircle, null, tint = AccentEmerald)
                        }
                    }

                    if (progress.totalBytes > 0) {
                        LinearProgressIndicator(
                            progress = { progress.fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = if (progress.completed) AccentEmerald else AccentCyan,
                            trackColor = BgDark
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "${progress.bytesSent} / ${progress.totalBytes} B (${(progress.fraction * 100).toInt()}%)",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = TextSecondary
                            )
                            Text(
                                "${String.format("%.1f", progress.bytesPerSecond / 1024f)} KB/s",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = AccentCyan
                            )
                        }
                    }

                    if (progress.error != null) {
                        Text(
                            progress.error!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = AccentRose
                        )
                    }
                }
            }
        }

        // Primary Push Button
        Button(
            onClick = { viewModel.encodeAndUpload() },
            enabled = isReady && !progress.isActive && !studio.isEncoding,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            if (studio.isEncoding) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(10.dp))
                Text("Encoding ${studio.encodingFormat.label}…")
            } else {
                Icon(Icons.Default.FileUpload, null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (isReady) {
                        if (studio.sourceMode == StudioSourceMode.ANIMATION) {
                            "Push Animation to Badge (AVI)"
                        } else {
                            "Push to Badge (${studio.encodingFormat.label})"
                        }
                    } else {
                        "Connect to Badge First"
                    },
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun ColorSwatchRow(selected: Int, colors: List<Int>, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        colors.forEach { c ->
            val isSelected = c == selected
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color(c))
                    .border(
                        width = if (isSelected) 3.dp else 1.dp,
                        color = if (isSelected) Color.White else Color.White.copy(alpha = 0.25f),
                        shape = CircleShape
                    )
                    .clickable { onSelect(c) }
            )
        }
    }
}

@Composable
private fun ToggleOption(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TextPrimary,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

// =========================================================================
// TAB 4: PROTOCOL CONSOLE & DIAGNOSTICS
// =========================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConsoleTab(viewModel: BadgeViewModel) {
    val logs by viewModel.ble.logs.collectAsState()
    val connectionState by viewModel.ble.connectionState.collectAsState()
    val isReady = connectionState == ConnectionState.READY
    val clipboard = LocalClipboardManager.current
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("BLE Protocol Console", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row {
                IconButton(onClick = {
                    val dump = logs.joinToString("\n") { e ->
                        val ts = timeFmt.format(Date(e.timestampMs))
                        val hexPart = e.hex?.let { " | $it" } ?: ""
                        "[$ts] [${e.direction}] ${e.message}$hexPart"
                    }
                    clipboard.setText(AnnotatedString(dump))
                }) {
                    Icon(Icons.Default.ContentCopy, "Copy logs", tint = AccentCyan)
                }
                IconButton(onClick = { viewModel.clearLogs() }) {
                    Icon(Icons.Default.DeleteOutline, "Clear logs", tint = TextSecondary)
                }
            }
        }

        // Quick Diagnostic Probes
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(onClick = { viewModel.queryInfoKeys() }, enabled = isReady) {
                Text("Query cmd26", fontSize = 12.sp)
            }
            OutlinedButton(onClick = { viewModel.pollStatus(file34 = false) }, enabled = isReady) {
                Text("Dial Status 32/1", fontSize = 12.sp)
            }
            OutlinedButton(onClick = { viewModel.pollStatus(file34 = true) }, enabled = isReady) {
                Text("File Status 35/1", fontSize = 12.sp)
            }
            OutlinedButton(onClick = { viewModel.probeDialStart() }, enabled = isReady) {
                Text("Start Probe 31/2", fontSize = 12.sp)
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF070B12),
            border = BorderStroke(1.dp, SurfaceVariantDark)
        ) {
            if (logs.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "BLE packets & protocol events will appear here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    reverseLayout = true
                ) {
                    items(logs.asReversed()) { entry ->
                        LogRow(entry = entry, timeFmt = timeFmt)
                    }
                }
            }
        }
    }
}

@Composable
private fun LogRow(entry: ProtocolLogEntry, timeFmt: SimpleDateFormat) {
    val badgeColor = when (entry.direction) {
        LogDirection.TX -> AccentCyan
        LogDirection.RX -> AccentEmerald
        LogDirection.INFO -> AccentViolet
        LogDirection.WARN -> AccentAmber
        LogDirection.ERROR -> AccentRose
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = timeFmt.format(Date(entry.timestampMs)),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = TextSecondary
            )
            Text(
                text = entry.direction.name,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = badgeColor
            )
            Text(
                text = entry.message,
                fontSize = 12.sp,
                color = TextPrimary
            )
        }
        if (entry.hex != null) {
            Text(
                text = entry.hex,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = badgeColor.copy(alpha = 0.85f),
                modifier = Modifier.padding(start = 12.dp)
            )
        }
    }
}
