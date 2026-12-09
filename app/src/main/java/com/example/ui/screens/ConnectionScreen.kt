package com.example.ui.screens

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.SyncStatus
import com.example.ui.KlicLinkUiState
import com.example.ui.components.EspLiveStatusCard
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.LocalStrings
import com.example.ui.theme.AmberPending
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldSynced

@Composable
fun ConnectionScreen(
    state: KlicLinkUiState,
    onRequestPermissions: () -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnect: (String, String) -> Unit,
    onDisconnect: () -> Unit,
    onSyncNow: () -> Unit,
    onSendTestPacket: () -> Unit,
    onSyncClock: () -> Unit,
    onRefreshStatus: (String) -> Unit,
    onBluetoothEnableReturn: () -> Unit,
    modifier: Modifier = Modifier
) {
    val str = LocalStrings.current
    val context = LocalContext.current
    var showAllBleDevices by remember { mutableStateOf(false) }

    val filteredDevices = remember(state.scannedDevices, showAllBleDevices) {
        if (showAllBleDevices) state.scannedDevices
        else {
            val klicOnly = state.scannedDevices.filter { it.isKlicLinkDevice }
            klicOnly.ifEmpty { state.scannedDevices }
        }
    }

    val pendingCallsCount = remember(state.calls) {
        state.calls.count { it.syncStatus != SyncStatus.SYNCED }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                HeroTelemetryCard(
                    state = state,
                    strings = str,
                    pendingCallsCount = pendingCallsCount,
                    onDisconnect = onDisconnect,
                    onOpenWebUi = { ip ->
                        val url = if (ip.startsWith("http")) ip else "http://$ip/"
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    }
                )
            }

            if (!state.permissions.allCoreGranted || !state.permissions.callPhone || !state.permissions.answerPhoneCalls || !state.permissions.smsGranted) {
                item {
                    PermissionsCard(
                        state = state,
                        strings = str,
                        onRequestPermissions = onRequestPermissions
                    )
                }
            }

            if (!state.isBluetoothEnabled && state.isBleSupported) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = str.btOffWarning,
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = str.btOffWarning,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Button(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                                    }
                                    onBluetoothEnableReturn()
                                },
                                modifier = Modifier.testTag("enable_bluetooth_button")
                            ) {
                                Text(str.turnOn)
                            }
                        }
                    }
                }
            }

            item {
                QuickActionsRow(
                    state = state,
                    strings = str,
                    onStartScan = onStartScan,
                    onStopScan = onStopScan,
                    onSyncNow = onSyncNow,
                    onSendTestPacket = onSendTestPacket
                )
            }

            item {
                EspLiveStatusCard(
                    state = state,
                    onRefreshStatus = onRefreshStatus,
                    onSyncClock = onSyncClock,
                    onOpenWebUi = { ip ->
                        val url = if (ip.startsWith("http")) ip else "http://$ip/"
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    }
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = str.foundBleDevices,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (showAllBleDevices) str.allNearbyBle
                            else str.preferKlicLinkBle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = str.allLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(6.dp))
                        Switch(
                            checked = showAllBleDevices,
                            onCheckedChange = { showAllBleDevices = it },
                            modifier = Modifier.testTag("show_all_ble_switch")
                        )
                    }
                }
            }

            if (filteredDevices.isEmpty()) {
                item {
                    EmptyScannerCard(
                        isScanning = state.connectionState is BleConnectionState.Scanning,
                        lastKnownAddress = state.settings.lastDeviceAddress,
                        lastKnownName = state.settings.lastDeviceName,
                        strings = str,
                        onQuickReconnect = { addr, name -> onConnect(addr, name) },
                        onStartScan = onStartScan
                    )
                }
            } else {
                items(filteredDevices, key = { it.address }) { device ->
                    BleDeviceRow(
                        device = device,
                        strings = str,
                        isConnected = (state.connectionState as? BleConnectionState.Connected)?.address == device.address,
                        isConnecting = (state.connectionState as? BleConnectionState.Connecting)?.address == device.address,
                        onConnect = { onConnect(device.address, device.name) },
                        onDisconnect = onDisconnect
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroTelemetryCard(
    state: KlicLinkUiState,
    strings: AppStrings,
    pendingCallsCount: Int,
    onDisconnect: () -> Unit,
    onOpenWebUi: (String) -> Unit
) {
    val conn = state.connectionState
    val statusColor = when (conn) {
        is BleConnectionState.Connected -> EmeraldSynced
        is BleConnectionState.Scanning, is BleConnectionState.Connecting -> MaterialTheme.colorScheme.primary
        is BleConnectionState.Error -> CoralError
        BleConnectionState.Disconnected -> AmberPending
    }
    val statusText = when (conn) {
        is BleConnectionState.Connected -> "${strings.connectedPrefix} ${conn.deviceName}"
        is BleConnectionState.Scanning -> strings.scanningEsp
        is BleConnectionState.Connecting -> "${strings.connectingPrefix} ${conn.deviceName}..."
        is BleConnectionState.Error -> conn.message
        BleConnectionState.Disconnected -> strings.disconnectedEsp
    }

    Card(
        shape = MaterialTheme.shapes.large,
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_esp32_hero),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(144.dp),
                contentScale = ContentScale.Crop
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(144.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xCC0B1220),
                                Color(0xEE0B1220)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = statusColor.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (conn is BleConnectionState.Connected) {
                        Surface(
                            color = Color.White.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "MTU ${conn.mtu}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Text(
                    text = strings.bleBridgeTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${state.lastBleLog} • ${strings.waitingShort}: $pendingCallsCount",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFB7C7DF),
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (conn is BleConnectionState.Connected) {
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = onDisconnect,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            modifier = Modifier.testTag("disconnect_ble_button")
                        ) {
                            Icon(Icons.Filled.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.disconnect)
                        }
                    }
                }

                val ip = state.espStatus?.ip?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
                    ?: state.settings.manualEspIp.takeIf { it.isNotBlank() }
                AnimatedVisibility(visible = ip != null) {
                    if (ip != null) {
                        FilledTonalButton(
                            onClick = { onOpenWebUi(ip) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("open_esp_web_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("${strings.openWebUi} (http://$ip)")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionsCard(
    state: KlicLinkUiState,
    strings: AppStrings,
    onRequestPermissions: () -> Unit
) {
    val p = state.permissions
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = strings.permissionsNeededTitle,
                    style = MaterialTheme.typography.titleMedium
                )
            }
            Text(
                text = strings.permissionsNeededDesc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            PermissionBadgeRow(strings.permBle, p.bleScan && p.bleConnect)
            PermissionBadgeRow(strings.permCallLog, p.callLog)
            PermissionBadgeRow(strings.permPhoneState, p.phoneState)
            PermissionBadgeRow(strings.permContacts, p.contacts)
            PermissionBadgeRow(strings.permCallPhone, p.callPhone)
            PermissionBadgeRow(strings.permAnswerCalls, p.answerPhoneCalls)
            PermissionBadgeRow(strings.permSms, p.smsGranted)
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onRequestPermissions,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("grant_permissions_button")
            ) {
                Text(strings.grantPermissions)
            }
        }
    }
}

@Composable
private fun PermissionBadgeRow(label: String, granted: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = null,
            tint = if (granted) EmeraldSynced else AmberPending,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun QuickActionsRow(
    state: KlicLinkUiState,
    strings: AppStrings,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onSyncNow: () -> Unit,
    onSendTestPacket: () -> Unit
) {
    val isScanning = state.connectionState is BleConnectionState.Scanning
    val isConnected = state.connectionState is BleConnectionState.Connected

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = if (isScanning) onStopScan else onStartScan,
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("scan_ble_button")
            ) {
                if (isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(strings.stopScan)
                } else {
                    Icon(Icons.Filled.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(strings.scanBle)
                }
            }

            FilledTonalButton(
                onClick = onSyncNow,
                enabled = isConnected && !state.isSyncing,
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("sync_calls_button")
            ) {
                if (state.isSyncing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(strings.syncNow)
            }
        }

        OutlinedButton(
            onClick = onSendTestPacket,
            enabled = isConnected,
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("send_test_packet_button")
        ) {
            Icon(Icons.Filled.Send, contentDescription = null, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(8.dp))
            Text(strings.sendTestPacket)
        }
    }
}

@Composable
private fun BleDeviceRow(
    device: BleDeviceItem,
    strings: AppStrings,
    isConnected: Boolean,
    isConnecting: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (device.isKlicLinkDevice) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (isConnected) Icons.Filled.BluetoothConnected else Icons.Filled.Bluetooth,
                    contentDescription = null,
                    tint = if (isConnected) EmeraldSynced else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = device.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (device.isKlicLinkDevice) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "ESP32",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = device.address,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(10.dp))
                        Icon(
                            imageVector = Icons.Filled.SignalCellularAlt,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = "${device.rssi} dBm",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            if (isConnected) {
                OutlinedButton(
                    onClick = onDisconnect,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("device_disconnect_${device.address}")
                ) {
                    Text(strings.disconnect)
                }
            } else {
                Button(
                    onClick = onConnect,
                    enabled = !isConnecting,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("device_connect_${device.address}")
                ) {
                    if (isConnecting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text(strings.connect)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyScannerCard(
    isScanning: Boolean,
    lastKnownAddress: String?,
    lastKnownName: String?,
    strings: AppStrings,
    onQuickReconnect: (String, String) -> Unit,
    onStartScan: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.BluetoothSearching,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = if (isScanning) strings.searchingKlicLink else strings.pressScanToFind,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = strings.ensureEspOn,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!lastKnownAddress.isNullOrBlank()) {
                FilledTonalButton(
                    onClick = { onQuickReconnect(lastKnownAddress, lastKnownName ?: "ESP32-C3") },
                    modifier = Modifier.testTag("quick_reconnect_button")
                ) {
                    Text("${strings.reconnectPrefix} ${lastKnownName ?: lastKnownAddress}")
                }
            } else if (!isScanning) {
                Button(onClick = onStartScan) {
                    Text(strings.startScan)
                }
            }
        }
    }
}
