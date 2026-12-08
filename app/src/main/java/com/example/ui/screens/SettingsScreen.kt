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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.BleConnectionState
import com.example.ui.KlicLinkUiState
import com.example.ui.components.EspResetTimersCard
import com.example.ui.components.EspWifiSettingsCard
import com.example.ui.theme.EmeraldSynced

@Composable
fun SettingsScreen(
    state: KlicLinkUiState,
    onSetAutoSync: (Boolean) -> Unit,
    onSetAutoReconnect: (Boolean) -> Unit,
    onSetBackgroundService: (Boolean) -> Unit,
    onSetDirectionFilters: (Boolean, Boolean, Boolean) -> Unit,
    onSyncClock: () -> Unit,
    onScanWifi: (String) -> Unit,
    onSaveWifi: (String, String, String) -> Unit,
    onSaveResetConfig: (Int, Int, Int, String) -> Unit,
    onFactoryReset: (String) -> Unit,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = state.settings
    val isConnected = state.connectionState is BleConnectionState.Connected

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("BLE prenos in delovanje v ozadju", style = MaterialTheme.typography.titleMedium)

                        SettingSwitchRow(
                            title = "Samodejni prenos po klicu",
                            subtitle = "Takoj po končanem klicu pošlje podatke na ESP32-C3",
                            checked = s.autoSyncEnabled,
                            onCheckedChange = onSetAutoSync,
                            tag = "switch_auto_sync"
                        )

                        SettingSwitchRow(
                            title = "Samodejna ponovna povezava",
                            subtitle = "Ob prekinitvi BLE se samodejno poveže na zadnji ESP32",
                            checked = s.autoReconnectEnabled,
                            onCheckedChange = onSetAutoReconnect,
                            tag = "switch_auto_reconnect"
                        )

                        SettingSwitchRow(
                            title = "Stalna storitev v ozadju",
                            subtitle = "Ohrani BLE povezavo aktivno tudi ob zaklenjenem zaslonu",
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
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Sinhronizacija ure na ESP32-C3", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Če ESP32-C3 še nima dostopa do interneta (NTP), lahko točen datum in uro za dnevne CSV datoteke pošljete preko BLE.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                                tint = if (state.permissions.callPhone) EmeraldSynced else MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Klic s spletnega vmesnika (Click-to-Call)", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = if (state.permissions.callPhone) {
                                "Aktivno: Ko v tabeli na ESP32 spletnem vmesniku kliknete številko ali gumb 'Pokliči', telefon samodejno začne klic preko BLE."
                            } else {
                                "Za samodejno klicanje s spletnega vmesnika odobrite dovoljenje za telefonske klice (CALL_PHONE)."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!state.permissions.callPhone) {
                            OutlinedButton(
                                onClick = onRequestPermissions,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("grant_call_phone_button")
                            ) {
                                Text("Odobri dovoljenje za klicanje")
                            }
                        }
                    }
                }
            }

            item {
                EspWifiSettingsCard(
                    state = state,
                    onScanWifi = onScanWifi,
                    onSaveWifi = onSaveWifi
                )
            }

            item {
                EspResetTimersCard(
                    state = state,
                    onSaveResetConfig = onSaveResetConfig,
                    onFactoryReset = onFactoryReset
                )
            }
        }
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
