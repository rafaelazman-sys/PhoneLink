package com.example.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BleConnectionState
import com.example.model.CallDirection
import com.example.model.CallRecord
import com.example.model.SyncStatus
import com.example.ui.KlicLinkUiState
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.DataViewLayout
import com.example.ui.i18n.LocalStrings
import com.example.ui.theme.AmberPending
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldSynced
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class CallFilter {
    ALL,
    MISSED,
    INCOMING,
    OUTGOING,
    PENDING;

    fun label(s: AppStrings): String = when (this) {
        ALL -> s.filterAll
        MISSED -> s.filterMissed
        INCOMING -> s.filterIncoming
        OUTGOING -> s.filterOutgoing
        PENDING -> s.filterPending
    }
}

@Composable
fun CallsScreen(
    state: KlicLinkUiState,
    onRefreshCalls: () -> Unit,
    onSyncAll: () -> Unit,
    onSendSingleCall: (CallRecord) -> Unit,
    onToggleCallOrHangup: (String, String) -> Unit,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val str = LocalStrings.current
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

    val activeCalls = remember(filteredCalls) {
        filteredCalls.filter { it.syncStatus != SyncStatus.SYNCED }
    }
    val doneCalls = remember(filteredCalls) {
        filteredCalls.filter { it.syncStatus == SyncStatus.SYNCED }
    }

    val isConnected = state.connectionState is BleConnectionState.Connected
    val callBusyOrRinging = state.isCallActive || state.isCallRinging
    val layoutMode = DataViewLayout.fromCode(state.settings.viewLayout)

    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val useSideBySide = when (layoutMode) {
            DataViewLayout.PORTRAIT -> false
            DataViewLayout.LANDSCAPE -> maxWidth >= 600.dp
            DataViewLayout.AUTO -> maxWidth >= 780.dp
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = if (useSideBySide) 1180.dp else 840.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = MaterialTheme.shapes.medium
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = str.callsInfoBanner,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(str.searchPlaceholder) },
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
                    Icon(Icons.Filled.Refresh, contentDescription = str.refresh)
                }
                IconButton(
                    onClick = onSyncAll,
                    enabled = isConnected && !state.isSyncing,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("sync_all_calls_icon_button")
                ) {
                    Icon(Icons.Filled.Sync, contentDescription = str.syncNow)
                }
            }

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
                        label = { Text(filter.label(str)) },
                        modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                    )
                }
            }

            if (!state.permissions.callLog) {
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
                        Text(str.noCallPermissionTitle, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = str.noCallPermissionDesc,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = onRequestPermissions) {
                            Text(str.grantPermission)
                        }
                    }
                }
            } else if (filteredCalls.isEmpty()) {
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
                        Text(str.noCallsForFilter, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = str.noCallsHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (useSideBySide) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            SectionHeaderPill(
                                title = str.sectionActiveCalls,
                                count = activeCalls.size,
                                isDoneSection = false
                            )
                        }
                        items(activeCalls, key = { it.id }) { call ->
                            CallItemCard(
                                call = call,
                                strings = str,
                                canSend = isConnected && !call.isRinging,
                                isCallActive = callBusyOrRinging,
                                isDoneStyle = false,
                                onInspect = { inspectedCall = call },
                                onSend = { onSendSingleCall(call) },
                                onToggleCallOrHangup = { onToggleCallOrHangup(call.number, call.callerName) }
                            )
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            SectionHeaderPill(
                                title = str.sectionDoneCalls,
                                count = doneCalls.size,
                                isDoneSection = true
                            )
                        }
                        items(doneCalls, key = { it.id }) { call ->
                            CallItemCard(
                                call = call,
                                strings = str,
                                canSend = isConnected,
                                isCallActive = callBusyOrRinging,
                                isDoneStyle = true,
                                onInspect = { inspectedCall = call },
                                onSend = { onSendSingleCall(call) },
                                onToggleCallOrHangup = { onToggleCallOrHangup(call.number, call.callerName) }
                            )
                        }
                    }
                }
            } else {
                // Portrait-optimized stacked view: Active calls on TOP, Done calls on BOTTOM
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (activeCalls.isNotEmpty()) {
                        item {
                            SectionHeaderPill(
                                title = str.sectionActiveCalls,
                                count = activeCalls.size,
                                isDoneSection = false
                            )
                        }
                        items(activeCalls, key = { "active_${it.id}" }) { call ->
                            CallItemCard(
                                call = call,
                                strings = str,
                                canSend = isConnected && !call.isRinging,
                                isCallActive = callBusyOrRinging,
                                isDoneStyle = false,
                                onInspect = { inspectedCall = call },
                                onSend = { onSendSingleCall(call) },
                                onToggleCallOrHangup = { onToggleCallOrHangup(call.number, call.callerName) }
                            )
                        }
                    }

                    if (doneCalls.isNotEmpty()) {
                        item {
                            SectionHeaderPill(
                                title = str.sectionDoneCalls,
                                count = doneCalls.size,
                                isDoneSection = true
                            )
                        }
                        items(doneCalls, key = { "done_${it.id}" }) { call ->
                            CallItemCard(
                                call = call,
                                strings = str,
                                canSend = isConnected,
                                isCallActive = callBusyOrRinging,
                                isDoneStyle = true,
                                onInspect = { inspectedCall = call },
                                onSend = { onSendSingleCall(call) },
                                onToggleCallOrHangup = { onToggleCallOrHangup(call.number, call.callerName) }
                            )
                        }
                    }
                }
            }
        }
    }

    inspectedCall?.let { call ->
        AlertDialog(
            onDismissRequest = { inspectedCall = null },
            title = { Text(str.bleJsonTitle) },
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
                    Text(str.sendToEsp)
                }
            },
            dismissButton = {
                TextButton(onClick = { inspectedCall = null }) {
                    Text(str.close)
                }
            }
        )
    }
}

@Composable
private fun SectionHeaderPill(
    title: String,
    count: Int,
    isDoneSection: Boolean
) {
    val badgeColor = if (isDoneSection) EmeraldSynced else AmberPending
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (isDoneSection) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
        )
        Surface(
            color = badgeColor.copy(alpha = 0.16f),
            shape = RoundedCornerShape(999.dp)
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = badgeColor,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun CallItemCard(
    call: CallRecord,
    strings: AppStrings,
    canSend: Boolean,
    isCallActive: Boolean,
    isDoneStyle: Boolean,
    onInspect: () -> Unit,
    onSend: () -> Unit,
    onToggleCallOrHangup: () -> Unit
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

    val ringPulseAlpha = if (call.isRinging) {
        val transition = rememberInfiniteTransition(label = "ringPulse")
        val alpha by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 550),
                repeatMode = RepeatMode.Reverse
            ),
            label = "ringAlpha"
        )
        alpha
    } else 1f

    Card(
        colors = CardDefaults.cardColors(
            containerColor = when {
                call.isRinging -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                isDoneStyle -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                else -> MaterialTheme.colorScheme.surface
            }
        ),
        border = if (call.isRinging) BorderStroke(1.5.dp, AmberPending) else null,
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
                    color = (if (call.isRinging) AmberPending else dirColor).copy(alpha = 0.18f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .size(40.dp)
                        .alpha(ringPulseAlpha)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (call.isRinging) Icons.Filled.NotificationsActive else dirIcon,
                            contentDescription = if (call.isRinging) strings.callRinging else strings.directionLabel(call.direction),
                            tint = if (call.isRinging) AmberPending else dirColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = call.callerName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (call.isRinging) {
                            Surface(
                                color = AmberPending.copy(alpha = 0.22f),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.alpha(ringPulseAlpha)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.NotificationsActive,
                                        contentDescription = strings.callRinging,
                                        tint = AmberPending,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = strings.callRinging,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = AmberPending
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = call.number,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold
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
                                    text = if (call.isRinging) strings.callRinging else strings.syncStatusLabel(call.syncStatus),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = syncColor
                                )
                            }
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onToggleCallOrHangup,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("toggle_call_${call.id}")
                ) {
                    Icon(
                        imageVector = if (isCallActive) Icons.Filled.CallEnd else Icons.Filled.Call,
                        contentDescription = if (isCallActive) strings.hangupAction else strings.callAction,
                        tint = if (isCallActive) CoralError else EmeraldSynced
                    )
                }

                IconButton(
                    onClick = onSend,
                    enabled = canSend,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("send_call_${call.id}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = strings.sendCallDesc,
                        tint = if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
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
