package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.example.model.BleConnectionState
import com.example.model.EspDeviceConfig
import com.example.model.SmsForwardConfig
import com.example.ui.KlicLinkUiState
import com.example.ui.components.EspDeviceSettingsCard
import com.example.ui.components.EspLiveStatusCard
import com.example.ui.components.EspResetTimersCard
import com.example.ui.components.EspWifiSettingsCard
import com.example.ui.components.SmsForwardingCard
import com.example.ui.theme.AmberPending
import com.example.ui.theme.EmeraldSynced

private enum class SettingsTab(val title: String, val tag: String) {
    CALLS("Klici", "tab_settings_calls"),
    SMS("SMS", "tab_settings_sms"),
    ESP_WIFI("ESP32 WiFi", "tab_settings_wifi"),
    SYSTEM("Sistem", "tab_settings_system")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: KlicLinkUiState,
    onSetAutoSync: (Boolean) -> Unit,
    onSetAutoReconnect: (Boolean) -> Unit,
    onSetBackgroundService: (Boolean) -> Unit,
    onSetDirectionFilters: (Boolean, Boolean, Boolean) -> Unit,
    onSaveAutoDoneConfig: (Boolean, Int, String) -> Unit,
    onSyncClock: () -> Unit,
    onScanWifi: (String) -> Unit,
    onSaveWifi: (String, String, String) -> Unit,
    onSaveDeviceConfig: (EspDeviceConfig, String) -> Unit,
    onRebootEsp: (String) -> Unit,
    onRefreshStatus: (String) -> Unit,
    onSaveResetConfig: (Int, Int, Int, String) -> Unit,
    onFactoryReset: (String) -> Unit,
    onSaveSmsConfig: (SmsForwardConfig, String) -> Unit,
    onSendTestSms: (SmsForwardConfig) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenWebUi: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = state.settings
    val isConnected = state.connectionState is BleConnectionState.Connected
    val targetHost = state.espStatus?.ip?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
        ?: s.manualEspIp.ifBlank { "192.168.4.1" }
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val tabs = SettingsTab.entries

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        PrimaryTabRow(
            selectedTabIndex = selectedTabIndex,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 840.dp)
        ) {
            tabs.forEachIndexed { index, tab ->
                Tab(
                    selected = selectedTabIndex == index,
                    onClick = { selectedTabIndex = index },
                    text = {
                        Text(
                            text = tab.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.testTag(tab.tag)
                )
            }
        }

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 840.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (tabs[selectedTabIndex]) {
                    SettingsTab.CALLS -> {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text("BLE prenos in stalno delovanje", style = MaterialTheme.typography.titleMedium)

                                    SettingSwitchRow(
                                        title = "Samodejni prenos po klicu",
                                        subtitle = "Takoj po končanem klicu pošlje podatke na ESP32-C3",
                                        checked = s.autoSyncEnabled,
                                        onCheckedChange = onSetAutoSync,
                                        tag = "switch_auto_sync"
                                    )

                                    SettingSwitchRow(
                                        title = "Samodejna ponovna povezava",
                                        subtitle = "Ob prekinitvi ali restartu ESP32 samodejno ponovno poveže BLE",
                                        checked = s.autoReconnectEnabled,
                                        onCheckedChange = onSetAutoReconnect,
                                        tag = "switch_auto_reconnect"
                                    )

                                    SettingSwitchRow(
                                        title = "Stalna storitev v ozadju",
                                        subtitle = "Deluje ob zagonu telefona, zamenjavi aplikacij in zaklenjenem zaslonu",
                                        checked = s.backgroundServiceEnabled,
                                        onCheckedChange = onSetBackgroundService,
                                        tag = "switch_bg_service"
                                    )
                                }
                            }
                        }

                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("Vrste klicev za pošiljanje na ESP32", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "Izberite katere klice naj aplikacija posreduje v tabelo na ESP32-C3.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    DirectionCheckRow(
                                        label = "Prejeti klici (Incoming)",
                                        checked = s.syncIncoming,
                                        onCheckedChange = { onSetDirectionFilters(it, s.syncMissed, s.syncOutgoing) },
                                        tag = "cb_sync_incoming"
                                    )
                                    DirectionCheckRow(
                                        label = "Zgrešeni klici (Missed)",
                                        checked = s.syncMissed,
                                        onCheckedChange = { onSetDirectionFilters(s.syncIncoming, it, s.syncOutgoing) },
                                        tag = "cb_sync_missed"
                                    )
                                    DirectionCheckRow(
                                        label = "Narejeni klici (Outgoing)",
                                        checked = s.syncOutgoing,
                                        onCheckedChange = { onSetDirectionFilters(s.syncIncoming, s.syncMissed, it) },
                                        tag = "cb_sync_outgoing"
                                    )
                                }
                            }
                        }

                        item {
                            val initEnabled = state.espStatus?.autoDoneEnabled ?: s.autoDoneEnabled
                            val initSec = (state.espStatus?.autoDoneSec ?: s.autoDoneSec).coerceIn(1, 300)
                            var autoDoneEnabled by remember(initEnabled) { mutableStateOf(initEnabled) }
                            var autoDoneSec by remember(initSec) { mutableIntStateOf(initSec) }

                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text("Samodejno opravljeno po trajanju klica", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "Vsak klic, ki traja dlje od nastavljenega praga (1 s do 5 min), se v tabeli na ESP32 samodejno označi kot opravljen.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    SettingSwitchRow(
                                        title = "Samodejno odkljukaj dolge klice",
                                        subtitle = if (autoDoneEnabled) {
                                            "Aktivno nad ${formatThresholdSec(autoDoneSec)}"
                                        } else {
                                            "Izklopljeno"
                                        },
                                        checked = autoDoneEnabled,
                                        onCheckedChange = { autoDoneEnabled = it },
                                        tag = "switch_auto_done_duration"
                                    )
                                    if (autoDoneEnabled) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Prag trajanja: ${formatThresholdSec(autoDoneSec)}",
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                OutlinedButton(
                                                    onClick = { autoDoneSec = (autoDoneSec - 5).coerceIn(1, 300) },
                                                    enabled = autoDoneSec > 1,
                                                    modifier = Modifier
                                                        .minimumInteractiveComponentSize()
                                                        .testTag("auto_done_minus")
                                                ) {
                                                    Text("-5s")
                                                }
                                                OutlinedButton(
                                                    onClick = { autoDoneSec = (autoDoneSec + 5).coerceIn(1, 300) },
                                                    enabled = autoDoneSec < 300,
                                                    modifier = Modifier
                                                        .minimumInteractiveComponentSize()
                                                        .testTag("auto_done_plus")
                                                ) {
                                                    Text("+5s")
                                                }
                                            }
                                        }
                                        Slider(
                                            value = autoDoneSec.toFloat(),
                                            onValueChange = { autoDoneSec = it.roundToInt().coerceIn(1, 300) },
                                            valueRange = 1f..300f,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("auto_done_slider")
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("1 s", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text("2 min (120 s)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text("5 min (300 s)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Button(
                                        onClick = { onSaveAutoDoneConfig(autoDoneEnabled, autoDoneSec, targetHost) },
                                        enabled = !state.isRemoteConfigBusy,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("save_auto_done_button")
                                    ) {
                                        Text("Shrani prag (Telefon + ESP32)")
                                    }
                                }
                            }
                        }

                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Filled.Call,
                                            contentDescription = null,
                                            tint = if (state.permissions.callPhone && state.permissions.answerPhoneCalls) EmeraldSynced else MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Klic in prekinitev s spletnega vmesnika", style = MaterialTheme.typography.titleMedium)
                                    }
                                    Text(
                                        text = if (state.permissions.callPhone && state.permissions.answerPhoneCalls) {
                                            "Aktivno: Na spletnem vmesniku lahko s klikom začnete klic ('Pokliči') in ga po potrebi končate ('Prekini')."
                                        } else {
                                            "Za samodejno klicanje in prekinitev klica s spletnega vmesnika odobrite dovoljenji za telefonske klice (CALL_PHONE / ANSWER_PHONE_CALLS)."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (!state.permissions.callPhone || !state.permissions.answerPhoneCalls) {
                                        OutlinedButton(
                                            onClick = onRequestPermissions,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .testTag("grant_call_phone_button")
                                        ) {
                                            Text("Odobri dovoljenja za klic in prekinitev")
                                        }
                                    }
                                    Button(
                                        onClick = onSyncClock,
                                        enabled = isConnected,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("settings_sync_clock_button")
                                    ) {
                                        Icon(Icons.Filled.Schedule, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Sinhroniziraj uro ESP32 preko BLE")
                                    }
                                }
                            }
                        }
                    }

                    SettingsTab.SMS -> {
                        item {
                            SmsForwardingCard(
                                state = state,
                                onSaveSmsConfig = onSaveSmsConfig,
                                onSendTestSms = onSendTestSms,
                                onRequestPermissions = onRequestPermissions
                            )
                        }
                    }

                    SettingsTab.ESP_WIFI -> {
                        item {
                            EspLiveStatusCard(
                                state = state,
                                onRefreshStatus = onRefreshStatus,
                                onSyncClock = onSyncClock,
                                onOpenWebUi = onOpenWebUi
                            )
                        }
                        item {
                            EspWifiSettingsCard(
                                state = state,
                                onScanWifi = onScanWifi,
                                onSaveWifi = onSaveWifi
                            )
                        }
                        item {
                            EspDeviceSettingsCard(
                                state = state,
                                onSaveDeviceConfig = onSaveDeviceConfig,
                                onRebootEsp = onRebootEsp
                            )
                        }
                    }

                    SettingsTab.SYSTEM -> {
                        item {
                            EspResetTimersCard(
                                state = state,
                                onSaveResetConfig = onSaveResetConfig,
                                onFactoryReset = onFactoryReset
                            )
                        }
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Pregled dovoljenj telefona", style = MaterialTheme.typography.titleMedium)
                                    }
                                    val p = state.permissions
                                    PermSummaryLine("BLE povezava & iskanje", p.bleScan && p.bleConnect)
                                    PermSummaryLine("Dnevnik & stanje klicev", p.callLog && p.phoneState)
                                    PermSummaryLine("Telefonski imenik", p.contacts)
                                    PermSummaryLine("Samodejni klic s spleta", p.callPhone)
                                    PermSummaryLine("Prekinitev klica s spleta", p.answerPhoneCalls)
                                    PermSummaryLine("Posredovanje SMS sporočil", p.smsGranted)
                                    PermSummaryLine("Obvestila storitve v ozadju", p.notifications)
                                    OutlinedButton(
                                        onClick = onRequestPermissions,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("settings_grant_permissions_button")
                                    ) {
                                        Text("Preveri / odobri dovoljenja")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermSummaryLine(label: String, ok: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = if (ok) "Odobreno" else "Manjka",
            style = MaterialTheme.typography.labelLarge,
            color = if (ok) EmeraldSynced else AmberPending
        )
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun DirectionCheckRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag(tag)
        )
        Spacer(Modifier.width(6.dp))
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun formatThresholdSec(sec: Int): String {
    val m = sec / 60
    val s = sec % 60
    return if (m > 0) "${m}m ${s.toString().padStart(2, '0')}s (${sec} s)" else "$sec s"
}
