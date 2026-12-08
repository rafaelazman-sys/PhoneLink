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
import androidx.compose.material.icons.filled.Share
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
import com.example.ui.theme.JetBrainsMonoFontFamily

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
    modifier: Modifier = Modifier
) {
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
                Toast.makeText(context, "$activeFilename shranjen!", Toast.LENGTH_SHORT).show()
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
                            Text("Odpri ESP32-C3 WWW vmesnik", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "Na malem C3 OLED zaslonu sta prikazana IP naslov in DNS ime (http://$detectedDns). Za nastavitev WiFi povežite telefon z ESP32-C3 prek BLE v zavihku Nastavitve → ESP32 WiFi.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = ipInput,
                            onValueChange = { ipInput = it },
                            label = { Text("IP ali DNS naslov ESP32-C3") },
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
                                Text("Odpri v brskalniku")
                            }
                            OutlinedButton(
                                onClick = {
                                    ipInput = detectedDns
                                    onSaveManualIp(detectedDns)
                                    onRefreshViaHttp(ipInput)
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("DNS / Preberi")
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
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("BLE GATT Protokol (Android ↔ ESP32-C3)", style = MaterialTheme.typography.titleMedium)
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
                            Text("ESP32-C3 Firmware ($activeFilename)", style = MaterialTheme.typography.titleMedium)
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

                        Text(
                            text = if (useIdfCode) {
                                "Nativna ESP-IDF v4.x C koda (NimBLE + I2C SSD1306 OLED na GPIO 5/6 + mDNS kliclink.local + POSIX TZ zimski/letni čas + SPIFFS CSV + esp_http_server). V CMakeLists.txt vključite nvs_flash, esp_wifi, esp_http_server, spiffs, mdns, bt."
                            } else {
                                "Nativna Arduino-ESP32 Core 4.0.0 koda izključno z vgrajenimi knjižnicami (<BLE.h>, WiFi, WebServer, DNSServer, ESPmDNS, Wire, SPIFFS — brez NimBLE). Vključuje OLED (72x40 / 128x64), mDNS kliclink.local, zimski/letni čas, SMS posredovanje, Click-to-Call in reset gumb."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText(activeFilename, activeCode))
                                    Toast.makeText(context, "$activeFilename kopiran v odložišče", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("copy_firmware_button")
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Kopiraj")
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
                                Text("Shrani")
                            }

                            OutlinedButton(
                                onClick = {
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, activeFilename)
                                        putExtra(Intent.EXTRA_TEXT, activeCode)
                                    }
                                    context.startActivity(Intent.createChooser(share, "Deli ESP32-C3 kodo"))
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("share_firmware_button")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = "Deli kodo", modifier = Modifier.size(16.dp))
                            }
                        }

                        OutlinedButton(
                            onClick = { showFullCode = !showFullCode },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("toggle_firmware_preview_button")
                        ) {
                            Text(if (showFullCode) "Skrij izvorno kodo" else "Prikaži izvorno kodo (${activeCode.lines().size} vrstic)")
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
