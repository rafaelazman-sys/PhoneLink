package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.example.model.BleConnectionState
import com.example.model.EspDeviceConfig
import com.example.ui.KlicLinkUiState
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.LocalStrings
import com.example.ui.theme.AmberPending
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldSynced
import com.example.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EspLiveStatusCard(
    state: KlicLinkUiState,
    onRefreshStatus: (String) -> Unit,
    onSyncClock: () -> Unit,
    onOpenWebUi: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val str = LocalStrings.current
    val esp = state.espStatus
    val bleConnected = state.connectionState is BleConnectionState.Connected
    val targetHost = esp?.ip?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
        ?: state.settings.manualEspIp.ifBlank { "192.168.4.1" }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Filled.DeveloperBoard,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(str.espStatusTitle, style = MaterialTheme.typography.titleMedium)
                }
                Row {
                    IconButton(
                        onClick = { onRefreshStatus(targetHost) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("refresh_esp_status_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = str.refresh,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = onSyncClock,
                        enabled = bleConnected,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("sync_clock_icon_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Schedule,
                            contentDescription = str.syncEspClockBtn,
                            tint = if (bleConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LinkPill(
                    label = if (bleConnected) str.bleConnectedPill else str.bleDisconnectedPill,
                    active = bleConnected,
                    activeColor = EmeraldSynced,
                    inactiveColor = AmberPending
                )
                if (esp != null) {
                    LinkPill(
                        label = when {
                            esp.apMode -> "WiFi: AP KlicLink-Setup"
                            esp.wifiConnected -> "WiFi: ${esp.ssid} (${esp.wifiRssi} dBm)"
                            else -> str.wifiNone
                        },
                        active = esp.wifiConnected,
                        activeColor = EmeraldSynced,
                        inactiveColor = if (esp.apMode) AmberPending else CoralError
                    )
                    LinkPill(
                        label = if (esp.usbConnected) str.usbConnected else str.usbDisconnected,
                        active = esp.usbConnected,
                        activeColor = EmeraldSynced,
                        inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LinkPill(
                        label = if (esp.smsEnabled) "SMS → ${esp.smsTarget}" else "${str.smsCardTitle}: ${str.disabledLabel}",
                        active = esp.smsEnabled,
                        activeColor = MaterialTheme.colorScheme.primary,
                        inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (esp != null) {
                if (esp.lastStatusNote.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "OLED / Status: ${esp.lastStatusNote}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatusMetricBox(
                        label = str.ipAddressLabel,
                        value = esp.ip.ifBlank { "0.0.0.0" },
                        mono = true,
                        modifier = Modifier.weight(1f)
                    )
                    StatusMetricBox(
                        label = "DNS (.local)",
                        value = esp.dns.ifBlank { "${esp.hostname}.local" },
                        mono = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val timeTxt = buildString {
                        append(esp.espTime.ifBlank { "--:--" })
                        if (esp.dstLabel.isNotBlank()) append(" • ${esp.dstLabel}")
                    }
                    StatusMetricBox(
                        label = str.espClockTzLabel,
                        value = timeTxt,
                        modifier = Modifier.weight(1.3f)
                    )
                    StatusMetricBox(
                        label = str.uptimeSpiffsLabel,
                        value = "${formatUptime(esp.uptimeSec)} | ${esp.spiffsUsedPct}%",
                        mono = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatusMetricBox(
                        label = str.awaitingCallLabel,
                        value = "${esp.pendingCount}",
                        accent = AmberPending,
                        modifier = Modifier.weight(1f)
                    )
                    StatusMetricBox(
                        label = str.doneLabel,
                        value = "${esp.doneCount}",
                        accent = EmeraldSynced,
                        modifier = Modifier.weight(1f)
                    )
                    StatusMetricBox(
                        label = "Reset GPIO${esp.resetPin}",
                        value = "${esp.resetPromptSec}s/${esp.resetHoldSec}s",
                        mono = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (esp.ip.isNotBlank() && esp.ip != "0.0.0.0") {
                        OutlinedButton(
                            onClick = { onOpenWebUi(esp.ip) },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.openIpBtn)
                        }
                    }
                    OutlinedButton(
                        onClick = { onOpenWebUi(esp.dns.ifBlank { "${esp.hostname}.local" }) },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.openDnsBtn)
                    }
                }
            } else {
                Text(
                    text = if (bleConnected) str.espStatusLoadingBle else str.espStatusDisconnected,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EspDeviceSettingsCard(
    state: KlicLinkUiState,
    onSaveDeviceConfig: (EspDeviceConfig, String) -> Unit,
    onRebootEsp: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val str = LocalStrings.current
    val cfg = state.espDeviceConfig
    var devName by remember(cfg.deviceName) { mutableStateOf(cfg.deviceName) }
    var hostName by remember(cfg.hostname) { mutableStateOf(cfg.hostname) }
    var tzPosix by remember(cfg.tzPosix) { mutableStateOf(cfg.tzPosix) }
    var oledMode by remember(cfg.oledMode) { mutableStateOf(cfg.oledMode) }

    val targetHost = state.espStatus?.ip?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
        ?: state.settings.manualEspIp.ifBlank { "192.168.4.1" }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(str.espDeviceTitle, style = MaterialTheme.typography.titleMedium)
            }

            Text(
                text = str.espDeviceDesc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = devName,
                onValueChange = { devName = it },
                label = { Text(str.bleDeviceNameLabel) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("esp_device_name_input")
            )

            OutlinedTextField(
                value = hostName,
                onValueChange = { hostName = it },
                label = { Text("DNS Hostname (.local)") },
                supportingText = { Text("http://${hostName.trim().lowercase().ifBlank { "kliclink" }}.local") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("esp_hostname_input")
            )

            Text(
                text = str.oledScreenLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("72x40" to "0.42\" (72x40)", "128x64" to "0.96\" (128x64)", "off" to str.oledOffLabel).forEach { (id, label) ->
                    FilterChip(
                        selected = oledMode == id,
                        onClick = { oledMode = id },
                        label = { Text(label) },
                        modifier = Modifier.testTag("oled_mode_$id")
                    )
                }
            }

            Text(
                text = str.tzLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = tzPosix == "CET-1CEST,M3.5.0,M10.5.0/3",
                    onClick = { tzPosix = "CET-1CEST,M3.5.0,M10.5.0/3" },
                    label = { Text("Slovenija / CET/CEST") }
                )
                FilterChip(
                    selected = tzPosix == "UTC0",
                    onClick = { tzPosix = "UTC0" },
                    label = { Text("UTC") }
                )
            }

            OutlinedTextField(
                value = tzPosix,
                onValueChange = { tzPosix = it },
                label = { Text("POSIX TZ") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("esp_tz_input")
            )

            Button(
                onClick = {
                    onSaveDeviceConfig(
                        EspDeviceConfig(
                            deviceName = devName,
                            hostname = hostName,
                            tzPosix = tzPosix,
                            oledMode = oledMode,
                            ledPin = cfg.ledPin,
                            ledActiveLow = cfg.ledActiveLow,
                            ledHeartbeatSec = cfg.ledHeartbeatSec,
                            noSleep = cfg.noSleep
                        ),
                        targetHost
                    )
                },
                enabled = !state.isRemoteConfigBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("save_esp_device_config_button")
            ) {
                Text(str.saveDeviceRebootBtn)
            }

            OutlinedButton(
                onClick = { onRebootEsp(targetHost) },
                enabled = !state.isRemoteConfigBusy && state.connectionState is BleConnectionState.Connected,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("reboot_esp_button")
            ) {
                Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(str.rebootEspNowBtn)
            }
        }
    }
}

@Composable
fun EspHardwareSettingsCard(
    state: KlicLinkUiState,
    onSaveHardwareConfig: (Int, Boolean, Int, Boolean, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val str = LocalStrings.current
    val cfg = state.espDeviceConfig
    var noSleep by remember(cfg.noSleep) { mutableStateOf(cfg.noSleep) }
    var ledPinText by remember(cfg.ledPin) { mutableStateOf(cfg.ledPin.toString()) }
    var ledActiveLow by remember(cfg.ledActiveLow) { mutableStateOf(cfg.ledActiveLow) }
    var ledHeartbeatSec by remember(cfg.ledHeartbeatSec) {
        mutableIntStateOf(cfg.ledHeartbeatSec.coerceIn(1, 120))
    }

    val targetHost = state.espStatus?.ip?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
        ?: state.settings.manualEspIp.ifBlank { "192.168.4.1" }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Lightbulb,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(str.espNoSleepLabel, style = MaterialTheme.typography.titleMedium)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = str.espNoSleepLabel, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = str.espNoSleepDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = noSleep,
                    onCheckedChange = { noSleep = it },
                    modifier = Modifier.testTag("esp_no_sleep_switch")
                )
            }

            OutlinedTextField(
                value = ledPinText,
                onValueChange = { raw ->
                    ledPinText = raw.filterIndexed { idx, ch -> ch.isDigit() || (idx == 0 && ch == '-') }.take(3)
                },
                label = { Text(str.espLedPinLabel) },
                supportingText = { Text(str.espLedPinHint) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("esp_led_pin_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = str.espLedActiveLowLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = ledActiveLow,
                    onCheckedChange = { ledActiveLow = it },
                    modifier = Modifier.testTag("esp_led_active_low_switch")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = str.espLedHeartbeatLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${ledHeartbeatSec}s",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = ledHeartbeatSec.toFloat(),
                    onValueChange = { ledHeartbeatSec = it.roundToInt().coerceIn(1, 120) },
                    valueRange = 1f..120f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("esp_led_heartbeat_slider")
                )
            }

            Button(
                onClick = {
                    val parsedPin = ledPinText.toIntOrNull()?.coerceIn(-1, 21) ?: 8
                    onSaveHardwareConfig(parsedPin, ledActiveLow, ledHeartbeatSec, noSleep, targetHost)
                },
                enabled = !state.isRemoteConfigBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("save_esp_hardware_button")
            ) {
                Text(str.saveHardwareSettings)
            }
        }
    }
}

@Composable
private fun LinkPill(
    label: String,
    active: Boolean,
    activeColor: Color,
    inactiveColor: Color
) {
    val color = if (active) activeColor else inactiveColor
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun StatusMetricBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    accent: Color? = null
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.small,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = value,
                style = if (mono) MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                else MaterialTheme.typography.bodyMedium,
                color = accent ?: MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatUptime(sec: Long): String {
    if (sec <= 0L) return "0s"
    val h = sec / 3600L
    val m = (sec % 3600L) / 60L
    val s = sec % 60L
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m ${s}s"
        else -> "${s}s"
    }
}
