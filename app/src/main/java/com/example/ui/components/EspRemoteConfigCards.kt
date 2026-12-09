package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BleConnectionState
import com.example.model.EspWifiNetwork
import com.example.ui.KlicLinkUiState
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.LocalStrings
import com.example.ui.theme.AmberPending
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldSynced
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun EspWifiSettingsCard(
    state: KlicLinkUiState,
    onScanWifi: (String) -> Unit,
    onSaveWifi: (String, String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val str = LocalStrings.current
    val isBleConnected = state.connectionState is BleConnectionState.Connected
    val currentSsid = state.espStatus?.ssid.orEmpty()
    var ssidInput by remember(currentSsid) {
        mutableStateOf(if (state.espStatus?.apMode == true) "" else currentSsid)
    }
    var passInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Filled.Wifi,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(str.espWifiTitle, style = MaterialTheme.typography.titleMedium)
                }
                Surface(
                    color = (if (isBleConnected) EmeraldSynced else AmberPending).copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = if (isBleConnected) str.viaBle else str.viaHttp,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isBleConnected) EmeraldSynced else AmberPending,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            OutlinedButton(
                onClick = { onScanWifi(targetHost) },
                enabled = !state.isScanningEspWifi,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("esp_wifi_scan_button")
            ) {
                if (state.isScanningEspWifi) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(str.scanningEspWifi)
                } else {
                    Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(str.scanEspWifiBtn)
                }
            }

            AnimatedVisibility(visible = state.espWifiNetworks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.espWifiNetworks.forEach { net ->
                        WifiNetworkItemRow(
                            network = net,
                            selected = net.ssid == ssidInput,
                            onSelect = { ssidInput = net.ssid }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = ssidInput,
                onValueChange = { ssidInput = it },
                label = { Text(str.wifiSsidLabel) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("esp_wifi_ssid_input")
            )

            OutlinedTextField(
                value = passInput,
                onValueChange = { passInput = it },
                label = { Text(str.wifiPassLabel) },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(
                        onClick = { showPassword = !showPassword },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = null
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("esp_wifi_pass_input")
            )

            Button(
                onClick = { onSaveWifi(ssidInput, passInput, targetHost) },
                enabled = ssidInput.trim().isNotEmpty() && !state.isRemoteConfigBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("esp_wifi_save_button")
            ) {
                Text(str.saveWifiRebootBtn)
            }
        }
    }
}

@Composable
private fun WifiNetworkItemRow(
    network: EspWifiNetwork,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Surface(
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable { onSelect() }
            .testTag("esp_wifi_item_${network.ssid}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (network.encrypted) Icons.Filled.Lock else Icons.Filled.LockOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = network.ssid,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${network.rssi} dBm",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun EspResetTimersCard(
    state: KlicLinkUiState,
    onSaveResetConfig: (Int, Int, Int, String) -> Unit,
    onFactoryReset: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val str = LocalStrings.current
    val cfg = state.espResetConfig
    var promptSec by remember(cfg.promptSec) { mutableIntStateOf(cfg.promptSec) }
    var holdSec by remember(cfg.holdSec) { mutableIntStateOf(cfg.holdSec) }
    var pinNum by remember(cfg.pin) { mutableIntStateOf(cfg.pin) }
    var factoryResetStep by remember { mutableIntStateOf(0) }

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
                    imageVector = Icons.Filled.RestartAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(str.resetTimersTitle, style = MaterialTheme.typography.titleMedium)
            }

            Text(
                text = str.resetTimersDesc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StepPill(str.resetStepPrompt, if (promptSec == 0) str.disabledLabel else "${promptSec}s")
                    Text("→", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    StepPill(str.resetStepHold, "${holdSec}s")
                    Text("→", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    StepPill(str.resetStepRelease, str.factoryResetBtn.take(6))
                }
            }

            SecondsStepperRow(
                title = str.resetWaitTitle,
                subtitle = if (promptSec == 0) str.resetWaitSubZero else str.resetWaitSub,
                value = promptSec,
                unit = "s",
                min = 0,
                max = 30,
                onValueChange = { promptSec = it },
                tagPrefix = "reset_prompt_sec"
            )

            SecondsStepperRow(
                title = str.resetHoldTitle,
                subtitle = str.resetHoldSub,
                value = holdSec,
                unit = "s",
                min = 1,
                max = 30,
                onValueChange = { holdSec = it },
                tagPrefix = "reset_hold_sec"
            )

            SecondsStepperRow(
                title = str.resetPinTitle,
                subtitle = str.resetPinSub,
                value = pinNum,
                unit = "",
                min = 0,
                max = 21,
                onValueChange = { pinNum = it },
                tagPrefix = "reset_pin"
            )

            Button(
                onClick = { onSaveResetConfig(pinNum, promptSec, holdSec, targetHost) },
                enabled = !state.isRemoteConfigBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("save_esp_reset_config_button")
            ) {
                Text(str.saveResetTimersBtn)
            }

            OutlinedButton(
                onClick = { factoryResetStep = 1 },
                enabled = !state.isRemoteConfigBusy,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralError),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("esp_factory_reset_button")
            ) {
                Icon(Icons.Filled.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(str.factoryResetBtn)
            }
        }
    }

    if (factoryResetStep == 1) {
        AlertDialog(
            onDismissRequest = { factoryResetStep = 0 },
            title = { Text(str.factoryResetTitle1) },
            text = { Text(str.factoryResetBody1) },
            confirmButton = {
                Button(
                    onClick = { factoryResetStep = 2 },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralError),
                    modifier = Modifier.testTag("factory_reset_step1_confirm")
                ) {
                    Text(str.factoryResetConfirm1)
                }
            },
            dismissButton = {
                TextButton(onClick = { factoryResetStep = 0 }) {
                    Text(str.cancel)
                }
            }
        )
    }

    if (factoryResetStep == 2) {
        AlertDialog(
            onDismissRequest = { factoryResetStep = 0 },
            title = { Text(str.factoryResetTitle2) },
            text = { Text(str.factoryResetBody2) },
            confirmButton = {
                Button(
                    onClick = {
                        factoryResetStep = 0
                        onFactoryReset(targetHost)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CoralError),
                    modifier = Modifier.testTag("factory_reset_step2_confirm")
                ) {
                    Text(str.factoryResetConfirm2)
                }
            },
            dismissButton = {
                TextButton(onClick = { factoryResetStep = 0 }) {
                    Text(str.cancel)
                }
            }
        )
    }
}

@Composable
private fun StepPill(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun SecondsStepperRow(
    title: String,
    subtitle: String,
    value: Int,
    unit: String,
    min: Int,
    max: Int,
    onValueChange: (Int) -> Unit,
    tagPrefix: String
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
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(
                onClick = { if (value > min) onValueChange(value - 1) },
                enabled = value > min,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("${tagPrefix}_minus")
            ) {
                Icon(Icons.Filled.Remove, contentDescription = null)
            }
            Text(
                text = if (unit.isNotEmpty()) "$value $unit" else "$value",
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            FilledTonalIconButton(
                onClick = { if (value < max) onValueChange(value + 1) },
                enabled = value < max,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("${tagPrefix}_plus")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
            }
        }
    }
}
