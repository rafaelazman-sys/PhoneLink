package com.example.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BleConnectionState
import com.example.model.CallDirection
import com.example.model.CallRecord
import com.example.model.SyncStatus
import com.example.ui.KlicLinkUiState
import com.example.ui.theme.AmberPending
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldSynced
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class CallFilter(val label: String) {
    ALL("Vsi"),
    MISSED("Zgrešeni"),
    INCOMING("Prejeti"),
    OUTGOING("Narejeni"),
    PENDING("Čakajoči")
}

@Composable
fun CallsScreen(
    state: KlicLinkUiState,
    onRefreshCalls: () -> Unit,
    onSyncAll: () -> Unit,
    onSendSingleCall: (CallRecord) -> Unit,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableStateOf(CallFilter.ALL) }
    var searchQuery by remember { mutableStateOf("") }
    var inspectedCall by remember { mutableStateOf<CallRecord?>(null) }

    val filteredCalls = remember(state.calls, selectedFilter, searchQuery) {
        val q = searchQuery.trim().lowercase()
        state.calls.filter { call ->
            val matchesFilter = when (selectedFilter) {
                CallFilter.ALL -> true
                CallFilter.MISSED -> call.direction == CallDirection.MISSED
                CallFilter.INCOMING -> call.direction == CallDirection.INCOMING
                CallFilter.OUTGOING -> call.direction == CallDirection.OUTGOING
                CallFilter.PENDING -> call.syncStatus != SyncStatus.SYNCED
            }
            val matchesQuery = q.isEmpty() ||
                call.number.lowercase().contains(q) ||
                call.callerName.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    val isConnected = state.connectionState is BleConnectionState.Connected

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "Telefon pošlje klice na ESP32-C3 preko BLE. Tabela z dvema oknoma, kljukicami in CSV izvozom teče na ESP32 WWW vmesniku.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Išči številko ali ime...") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("calls_search_input")
                    )
                    IconButton(
                        onClick = onRefreshCalls,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("refresh_calls_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Osveži dnevnik klicev")
                    }
                    IconButton(
                        onClick = onSyncAll,
                        enabled = isConnected && !state.isSyncing,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("sync_all_calls_icon_button")
                    ) {
                        Icon(Icons.Filled.Sync, contentDescription = "Sinhroniziraj čakajoče")
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CallFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text(filter.label) },
                            modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                        )
                    }
                }
            }

            if (!state.permissions.callLog) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Ni dovoljenja za branje klicev",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Odobrite dostop do dnevnika klicev za samodejno pošiljanje na ESP32-C3.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = onRequestPermissions) {
                                Text("Odobri dovoljenje")
                            }
                        }
                    }
                }
            } else if (filteredCalls.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Ni klicev za izbrani filter.",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Ko prejmete ali opravite klic, se prikaže tukaj in se samodejno prenese na ESP32.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(filteredCalls, key = { it.id }) { call ->
                    CallItemCard(
                        call = call,
                        canSend = isConnected,
                        onInspect = { inspectedCall = call },
                        onSend = { onSendSingleCall(call) }
                    )
                }
            }
        }
    }

    inspectedCall?.let { call ->
        AlertDialog(
            onDismissRequest = { inspectedCall = null },
            title = { Text("BLE JSON paket za ESP32") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${call.callerName} (${call.number})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Text(
                            text = call.toBleJson(),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSendSingleCall(call)
                        inspectedCall = null
                    },
                    enabled = isConnected
                ) {
                    Text("Pošlji na ESP32")
                }
            },
            dismissButton = {
                TextButton(onClick = { inspectedCall = null }) {
                    Text("Zapri")
                }
            }
        )
    }
}

@Composable
private fun CallItemCard(
    call: CallRecord,
    canSend: Boolean,
    onInspect: () -> Unit,
    onSend: () -> Unit
) {
    val dirIcon = when (call.direction) {
        CallDirection.INCOMING -> Icons.AutoMirrored.Filled.CallReceived
        CallDirection.MISSED -> Icons.AutoMirrored.Filled.CallMissed
        CallDirection.OUTGOING -> Icons.AutoMirrored.Filled.CallMade
    }
    val dirColor = when (call.direction) {
        CallDirection.INCOMING -> MaterialTheme.colorScheme.primary
        CallDirection.MISSED -> CoralError
        CallDirection.OUTGOING -> EmeraldSynced
    }
    val syncColor = when (call.syncStatus) {
        SyncStatus.SYNCED -> EmeraldSynced
        SyncStatus.SENDING -> MaterialTheme.colorScheme.primary
        SyncStatus.FAILED -> CoralError
        SyncStatus.PENDING -> AmberPending
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onInspect() }
            .testTag("call_card_${call.id}")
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
                Surface(
                    color = dirColor.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = dirIcon,
                            contentDescription = call.direction.labelSl,
                            tint = dirColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = call.callerName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = call.number,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Medium
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${formatCallTime(call.timestampSec)} • ${formatDuration(call.durationSec)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = syncColor.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (call.syncStatus == SyncStatus.SYNCED) Icons.Filled.CheckCircle else Icons.Filled.Schedule,
                                    contentDescription = null,
                                    tint = syncColor,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = call.syncStatus.labelSl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = syncColor
                                )
                            }
                        }
                    }
                }
            }

            IconButton(
                onClick = onSend,
                enabled = canSend,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("send_call_${call.id}")
            ) {
                Icon(
                    imageVector = Icons.Filled.Send,
                    contentDescription = "Pošlji klic na ESP32",
                    tint = if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun formatCallTime(epochSec: Long): String {
    val sdf = SimpleDateFormat("dd.MM. HH:mm", Locale.getDefault())
    return sdf.format(Date(epochSec * 1000L))
}

private fun formatDuration(sec: Int): String {
    val m = sec / 60
    val s = sec % 60
    return String.format(Locale.US, "%02d:%02d", m, s)
}
