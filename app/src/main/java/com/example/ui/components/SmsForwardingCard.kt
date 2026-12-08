package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BleConnectionState
import com.example.model.SmsForwardConfig
import com.example.ui.KlicLinkUiState
import com.example.ui.theme.AmberPending
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldSynced
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SmsForwardingCard(
    state: KlicLinkUiState,
    onSaveSmsConfig: (SmsForwardConfig, String) -> Unit,
    onSendTestSms: (SmsForwardConfig) -> Unit,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = state.settings
    val isBleConnected = state.connectionState is BleConnectionState.Connected
    val targetHost = state.espStatus?.ip?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
        ?: s.manualEspIp.ifBlank { "192.168.4.1" }

    var enabled by remember(s.smsForwardEnabled) { mutableStateOf(s.smsForwardEnabled) }
    var targetNumber by remember(s.smsForwardNumber) { mutableStateOf(s.smsForwardNumber) }
    var includeSender by remember(s.smsIncludeSender) { mutableStateOf(s.smsIncludeSender) }
    var keywordFilter by remember(s.smsKeywordFilter) { mutableStateOf(s.smsKeywordFilter) }

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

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
                        imageVector = Icons.Filled.Sms,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Posredovanje SMS sporočil", style = MaterialTheme.typography.titleMedium)
                }
                Surface(
                    color = (if (isBleConnected) EmeraldSynced else AmberPending).copy(alpha = 0.16f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = if (isBleConnected) "Sinhro BLE" else "Telefon/HTTP",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isBleConnected) EmeraldSynced else AmberPending,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = "Prejeta SMS sporočila samodejno pošlje naprej na izbrano številko. Nastavitev se sinhronizira z ESP32-C3 spletnim vmesnikom.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!state.permissions.smsGranted) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = "Manjkajo SMS dovoljenja",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Za sprejem in pošiljanje SMS sporočil odobrite dovoljenja (RECEIVE_SMS / SEND_SMS).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        OutlinedButton(
                            onClick = onRequestPermissions,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("grant_sms_permissions_button")
                        ) {
                            Text("Odobri SMS dovoljenja")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Vklopi posredovanje SMS", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Samodejno prepošlji dohodni SMS na ciljno številko",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = enabled,
                    onCheckedChange = { enabled = it },
                    modifier = Modifier.testTag("sms_fwd_enabled_switch")
                )
            }

            OutlinedTextField(
                value = targetNumber,
                onValueChange = { targetNumber = it },
                label = { Text("Ciljna telefonska številka") },
                placeholder = { Text("+38641123456") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sms_fwd_number_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Vključi pošiljatelja v SMS", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "Doda ime in številko prvotnega pošiljatelja na začetek",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = includeSender,
                    onCheckedChange = { includeSender = it },
                    modifier = Modifier.testTag("sms_include_sender_switch")
                )
            }

            OutlinedTextField(
                value = keywordFilter,
                onValueChange = { keywordFilter = it },
                label = { Text("Filter besed ali številk (neobvezno)") },
                placeholder = { Text("npr. koda, račun, +38640 (prazno = vsi SMS)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sms_filter_input")
            )

            val currentConfig = SmsForwardConfig(
                enabled = enabled,
                targetNumber = targetNumber,
                includeSender = includeSender,
                keywordFilter = keywordFilter
            )

            Button(
                onClick = { onSaveSmsConfig(currentConfig, targetHost) },
                enabled = !state.isRemoteConfigBusy && (!enabled || targetNumber.trim().isNotEmpty()),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("sms_fwd_save_button")
            ) {
                Text("Shrani SMS nastavitve (Telefon + ESP32)")
            }

            OutlinedButton(
                onClick = { onSendTestSms(currentConfig) },
                enabled = !state.isRemoteConfigBusy &&
                    targetNumber.trim().isNotEmpty() &&
                    state.permissions.sendSms,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("sms_fwd_test_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Pošlji testni SMS na ciljno številko")
            }

            if (state.smsLogs.isNotEmpty()) {
                Text(
                    text = "Zadnja posredovana SMS sporočila:",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                state.smsLogs.take(5).forEach { item ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${item.sender} → ${item.target}",
                                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${timeFmt.format(Date(item.timestampSec * 1000L))} • ${if (item.success) "OK" else "Napaka"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (item.success) EmeraldSynced else CoralError
                                )
                            }
                            Text(
                                text = item.preview,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
