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
import com.example.ui.KlicLinkUiState
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun Esp32SetupScreen(
    state: KlicLinkUiState,
    onSaveManualIp: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val detectedIp = state.espStatus?.ip?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
    var ipInput by remember(detectedIp, state.settings.manualEspIp) {
        mutableStateOf(detectedIp ?: state.settings.manualEspIp.ifBlank { "192.168.4.1" })
    }
    var showFullCode by remember { mutableStateOf(false) }

    val saveInoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(state.firmwareCode.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(context, "Firmware shranjen!", Toast.LENGTH_SHORT).show()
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
                            text = "Ob prvem zagonu ESP32-C3 ustvari omrežje KlicLink-Setup (192.168.4.1) s samodejnim skeniranjem WiFi omrežij. Ko se poveže na vaš WiFi, je vmesnik dosegljiv na njegovem IP naslovu ali http://kliclink.local/",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = ipInput,
                            onValueChange = { ipInput = it },
                            label = { Text("IP ali naslov ESP32-C3") },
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
                                    ipInput = "kliclink.local"
                                    onSaveManualIp("kliclink.local")
                                },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text("mDNS")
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
                            Text("ESP32-C3 Firmware (esp32_c3_kliclink.ino)", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "Vključuje: BLE strežnik, LittleFS dnevne CSV datoteke (/logs/YYYY-MM-DD.csv), spletno tabelo z dvema oknoma (levo čakajoči / desno opravljeni v sivi barvi), Excel CSV izvoz, WiFi skener in Backup/Restore nastavitev.\nArduino IDE: Board = ESP32C3 Dev Module, Partition Scheme = Default 4MB with spiffs.",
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
                                    cm.setPrimaryClip(ClipData.newPlainText("esp32_c3_kliclink.ino", state.firmwareCode))
                                    Toast.makeText(context, "Koda kopirana v odložišče", Toast.LENGTH_SHORT).show()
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
                                    saveInoLauncher.launch("esp32_c3_kliclink.ino")
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("save_firmware_button")
                            ) {
                                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Shrani .ino")
                            }

                            OutlinedButton(
                                onClick = {
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "esp32_c3_kliclink.ino")
                                        putExtra(Intent.EXTRA_TEXT, state.firmwareCode)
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
                            Text(if (showFullCode) "Skrij izvorno kodo" else "Prikaži izvorno kodo (${state.firmwareCode.lines().size} vrstic)")
                        }

                        if (showFullCode) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = state.firmwareCode,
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
