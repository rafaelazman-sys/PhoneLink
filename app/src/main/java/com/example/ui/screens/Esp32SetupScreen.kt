package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.BleProtocol
import com.example.model.SmsForwardConfig
import com.example.ui.KlicLinkUiState
import com.example.ui.components.EspLiveStatusCard
import com.example.ui.components.EspResetTimersCard
import com.example.ui.components.EspWifiSettingsCard
import com.example.ui.components.SmsForwardingCard
import com.example.ui.i18n.LocalStrings
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.util.UsbHtmlExporter

@Composable
fun Esp32SetupScreen(
    state: KlicLinkUiState,
    onSaveManualIp: (String) -> Unit,
    onScanWifi: (String) -> Unit,
    onSaveWifi: (String, String, String) -> Unit,
    onSaveResetConfig: (Int, Int, Int, String) -> Unit,
    onFactoryReset: (String) -> Unit,
    onRefreshViaHttp: (String) -> Unit,
    onSyncClock: () -> Unit,
    onSaveSmsConfig: (SmsForwardConfig, String) -> Unit,
    onSendTestSms: (SmsForwardConfig) -> Unit,
    onRequestPermissions: () -> Unit,
    onShareUsbHtmlEmail: () -> Unit,
    modifier: Modifier = Modifier
) {
    val str = LocalStrings.current
    val context = LocalContext.current
    val detectedIp = state.espStatus?.ip?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
    val detectedDns = state.espStatus?.dns?.takeIf { it.isNotBlank() } ?: "kliclink.local"
    var ipInput by remember(detectedIp, state.settings.manualEspIp) {
        mutableStateOf(detectedIp ?: state.settings.manualEspIp.ifBlank { "kliclink.local" })
    }
    var showFullCode by remember { mutableStateOf(false) }
    var useIdfCode by remember { mutableStateOf(false) }

    val activeCode = if (useIdfCode) state.idfFirmwareCode else state.firmwareCode
    val activeFilename = if (useIdfCode) "main.c" else "esp32_c3_kliclink.ino"

    val saveFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(activeCode.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, str.fileSavedToast.format(activeFilename), Toast.LENGTH_SHORT).show()
            }
        }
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
                EspLiveStatusCard(
                    state = state,
                    onRefreshStatus = onRefreshViaHttp,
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

            item {
                SmsForwardingCard(
                    state = state,
                    onSaveSmsConfig = onSaveSmsConfig,
                    onSendTestSms = onSendTestSms,
                    onRequestPermissions = onRequestPermissions
                )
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
                                imageVector = Icons.Filled.Wifi,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(str.openEspWebTitle, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = str.openEspWebDesc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = ipInput,
                            onValueChange = { ipInput = it },
                            label = { Text(str.espAddrInputLabel) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("esp_ip_input")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    onSaveManualIp(ipInput)
                                    val cleanUrl = if (ipInput.startsWith("http")) ipInput else "http://${ipInput.trim()}/"
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(cleanUrl)))
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("launch_esp_web_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(str.openInBrowserBtn)
                            }
                            OutlinedButton(
                                onClick = {
                                    ipInput = detectedDns
                                    onSaveManualIp(detectedDns)
                                    onRefreshViaHttp(ipInput)
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text(str.dnsReadBtn)
                            }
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
                                imageVector = Icons.Filled.Usb,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(str.sendUsbHtmlEmailTitle, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = str.sendUsbHtmlEmailDesc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilledTonalButton(
                            onClick = onShareUsbHtmlEmail,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("esp_setup_send_usb_html_button")
                        ) {
                            Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(str.sendUsbHtmlEmail)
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
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("BLE GATT Protocol", style = MaterialTheme.typography.titleMedium)
                        UuidRow("Service UUID", BleProtocol.SERVICE_UUID.toString())
                        UuidRow("Call Write JSON", BleProtocol.CHAR_CALL_UUID.toString())
                        UuidRow("Status Notify/Read", BleProtocol.CHAR_STATUS_UUID.toString())
                        UuidRow("Time Sync (Epoch)", BleProtocol.CHAR_TIME_UUID.toString())
                        UuidRow("WiFi & Reset Config", BleProtocol.CHAR_CONFIG_UUID.toString())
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
                                imageVector = Icons.Filled.Code,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("${str.firmwareCardTitle} ($activeFilename)", style = MaterialTheme.typography.titleMedium)
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !useIdfCode,
                                onClick = { useIdfCode = false },
                                label = { Text("Arduino (.ino)") },
                                modifier = Modifier.testTag("chip_arduino_fw")
                            )
                            FilterChip(
                                selected = useIdfCode,
                                onClick = { useIdfCode = true },
                                label = { Text("ESP-IDF 4.x (C)") },
                                modifier = Modifier.testTag("chip_idf_fw")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText(activeFilename, activeCode))
                                    Toast.makeText(context, str.fileCopiedToast.format(activeFilename), Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("copy_firmware_button")
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(str.copyBtn)
                            }

                            FilledTonalButton(
                                onClick = {
                                    saveFileLauncher.launch(activeFilename)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("save_firmware_button")
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(str.saveFileBtn)
                            }

                            OutlinedButton(
                                onClick = {
                                    UsbHtmlExporter.shareFirmwareFile(
                                        context = context,
                                        filename = activeFilename,
                                        content = activeCode
                                    ).onFailure { err ->
                                        Toast.makeText(
                                            context,
                                            err.localizedMessage ?: activeFilename,
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("share_firmware_button")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = str.shareBtn, modifier = Modifier.size(18.dp))
                            }
                        }

                        OutlinedButton(
                            onClick = { showFullCode = !showFullCode },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("toggle_firmware_preview_button")
                        ) {
                            Text(if (showFullCode) str.hideCodeBtn else "${str.showCodeBtn} (${activeCode.lines().size} ${str.linesWord})")
                        }

                        if (showFullCode) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = activeCode,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UuidRow(label: String, uuid: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = uuid,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(4.dp))
    }
}
