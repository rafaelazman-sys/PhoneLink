package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.example.model.BleConnectionState
import com.example.model.EspDeviceConfig
import com.example.model.SmsForwardConfig
import com.example.ui.KlicLinkUiState
import com.example.ui.components.EspDeviceSettingsCard
import com.example.ui.components.EspHardwareSettingsCard
import com.example.ui.components.EspLiveStatusCard
import com.example.ui.components.EspResetTimersCard
import com.example.ui.components.EspWifiSettingsCard
import com.example.ui.components.SmsForwardingCard
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.DataViewLayout
import com.example.ui.i18n.LocalStrings
import com.example.ui.theme.AmberPending
import com.example.ui.theme.CoralError
import com.example.ui.theme.EmeraldSynced

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: KlicLinkUiState,
    onSetAutoSync: (Boolean) -> Unit,
    onSetAutoReconnect: (Boolean) -> Unit,
    onSetBackgroundService: (Boolean) -> Unit,
    onSetKeepAwake: (Boolean) -> Unit,
    onRequestIgnoreBatteryOpt: () -> Unit,
    onSetDirectionFilters: (Boolean, Boolean, Boolean) -> Unit,
    onSaveAutoDoneConfig: (Boolean, Int, String) -> Unit,
    onSyncClock: () -> Unit,
    onScanWifi: (String) -> Unit,
    onSaveWifi: (String, String, String) -> Unit,
    onSaveDeviceConfig: (EspDeviceConfig, String) -> Unit,
    onSaveHardwareConfig: (Int, Boolean, Int, Boolean, String) -> Unit,
    onRebootEsp: (String) -> Unit,
    onRefreshStatus: (String) -> Unit,
    onSaveResetConfig: (Int, Int, Int, String) -> Unit,
    onFactoryReset: (String) -> Unit,
    onSaveSmsConfig: (SmsForwardConfig, String) -> Unit,
    onSendTestSms: (SmsForwardConfig) -> Unit,
    onRequestPermissions: () -> Unit,
    onShareUsbHtmlEmail: () -> Unit,
    onOpenWebUi: (String) -> Unit,
    onSetViewLayout: (String, String) -> Unit,
    onSetAppLanguage: (String) -> Unit,
    onSetEspLanguage: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val str = LocalStrings.current
    val s = state.settings
    val isConnected = state.connectionState is BleConnectionState.Connected
    val targetHost = state.espStatus?.ip?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
        ?: s.manualEspIp.ifBlank { "192.168.4.1" }
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }

    val tabs = listOf(
        str.tabCalls to "tab_settings_calls",
        str.tabSms to "tab_settings_sms",
        str.tabWifi to "tab_settings_wifi",
        str.tabSystem to "tab_settings_system"
    )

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
            tabs.forEachIndexed { index, (title, tag) ->
                Tab(
                    selected = selectedTabIndex == index,
                    onClick = { selectedTabIndex = index },
                    text = {
                        Text(
                            text = title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.testTag(tag)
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
                when (selectedTabIndex) {
                    0 -> { // CALLS tab
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(str.bleAndBgTitle, style = MaterialTheme.typography.titleMedium)

                                    SettingSwitchRow(
                                        title = str.autoSyncTitle,
                                        subtitle = str.autoSyncDesc,
                                        checked = s.autoSyncEnabled,
                                        onCheckedChange = onSetAutoSync,
                                        tag = "switch_auto_sync"
                                    )

                                    SettingSwitchRow(
                                        title = str.autoReconnectTitle,
                                        subtitle = str.autoReconnectDesc,
                                        checked = s.autoReconnectEnabled,
                                        onCheckedChange = onSetAutoReconnect,
                                        tag = "switch_auto_reconnect"
                                    )

                                    SettingSwitchRow(
                                        title = str.bgServiceTitle,
                                        subtitle = str.bgServiceDesc,
                                        checked = s.backgroundServiceEnabled,
                                        onCheckedChange = onSetBackgroundService,
                                        tag = "switch_bg_service"
                                    )

                                    SettingSwitchRow(
                                        title = str.keepAwakeTitle,
                                        subtitle = str.keepAwakeSubtitle,
                                        checked = s.keepAwakeEnabled,
                                        onCheckedChange = onSetKeepAwake,
                                        tag = "switch_keep_awake"
                                    )

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (state.isIgnoringBatteryOptimizations) EmeraldSynced
                                                    else AmberPending
                                                )
                                                .semantics {
                                                    contentDescription =
                                                        if (state.isIgnoringBatteryOptimizations) str.granted else str.missing
                                                }
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(str.batteryOptTitle, style = MaterialTheme.typography.bodyLarge)
                                            Text(
                                                text = if (state.isIgnoringBatteryOptimizations) {
                                                    str.batteryOptIgnored
                                                } else {
                                                    str.batteryOptNotIgnored
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (!state.isIgnoringBatteryOptimizations) {
                                        OutlinedButton(
                                            onClick = onRequestIgnoreBatteryOpt,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .testTag("ignore_battery_opt_button")
                                        ) {
                                            Icon(Icons.Filled.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(str.btnIgnoreBatteryOpt)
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
                                    Text(str.viewLayoutTitle, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = str.viewLayoutDesc,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    val currentLayout = DataViewLayout.fromCode(s.viewLayout)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = currentLayout == DataViewLayout.PORTRAIT,
                                            onClick = { onSetViewLayout("portrait", targetHost) },
                                            label = { Text(str.layoutPortrait) },
                                            modifier = Modifier.testTag("layout_chip_portrait")
                                        )
                                        FilterChip(
                                            selected = currentLayout == DataViewLayout.LANDSCAPE,
                                            onClick = { onSetViewLayout("landscape", targetHost) },
                                            label = { Text(str.layoutLandscape) },
                                            modifier = Modifier.testTag("layout_chip_landscape")
                                        )
                                        FilterChip(
                                            selected = currentLayout == DataViewLayout.AUTO,
                                            onClick = { onSetViewLayout("auto", targetHost) },
                                            label = { Text(str.layoutAuto) },
                                            modifier = Modifier.testTag("layout_chip_auto")
                                        )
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
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(str.directionsTitle, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = str.directionsDesc,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    DirectionCheckRow(
                                        label = str.dirCheckIncoming,
                                        checked = s.syncIncoming,
                                        onCheckedChange = { onSetDirectionFilters(it, s.syncMissed, s.syncOutgoing) },
                                        tag = "cb_sync_incoming"
                                    )
                                    DirectionCheckRow(
                                        label = str.dirCheckMissed,
                                        checked = s.syncMissed,
                                        onCheckedChange = { onSetDirectionFilters(s.syncIncoming, it, s.syncOutgoing) },
                                        tag = "cb_sync_missed"
                                    )
                                    DirectionCheckRow(
                                        label = str.dirCheckOutgoing,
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
                                    Text(str.autoDoneTitle, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = str.autoDoneDesc,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    SettingSwitchRow(
                                        title = str.autoDoneSwitch,
                                        subtitle = if (autoDoneEnabled) {
                                            "${str.autoDoneThresholdPrefix} ${formatThresholdSec(autoDoneSec)}"
                                        } else {
                                            str.disabledLabel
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
                                                text = "${str.autoDoneThresholdPrefix} ${formatThresholdSec(autoDoneSec)}",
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
                                    }
                                    Button(
                                        onClick = { onSaveAutoDoneConfig(autoDoneEnabled, autoDoneSec, targetHost) },
                                        enabled = !state.isRemoteConfigBusy,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("save_auto_done_button")
                                    ) {
                                        Text(str.saveAutoDoneBtn)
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
                                        Text(str.webDialTitle, style = MaterialTheme.typography.titleMedium)
                                    }
                                    Text(
                                        text = if (state.permissions.callPhone && state.permissions.answerPhoneCalls) {
                                            str.webDialActiveDesc
                                        } else {
                                            str.webDialMissingDesc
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
                                            Text(str.grantCallHangupBtn)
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
                                        Text(str.syncEspClockBtn)
                                    }
                                }
                            }
                        }
                    }

                    1 -> { // SMS tab
                        item {
                            SmsForwardingCard(
                                state = state,
                                onSaveSmsConfig = onSaveSmsConfig,
                                onSendTestSms = onSendTestSms,
                                onRequestPermissions = onRequestPermissions
                            )
                        }
                    }

                    2 -> { // ESP_WIFI tab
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
                        item {
                            EspHardwareSettingsCard(
                                state = state,
                                onSaveHardwareConfig = onSaveHardwareConfig
                            )
                        }
                    }

                    3 -> { // SYSTEM tab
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
                                            imageVector = Icons.Filled.Language,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(str.languageCardTitle, style = MaterialTheme.typography.titleMedium)
                                    }
                                    Text(
                                        text = str.languageCardDesc,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    Text(
                                        text = str.phoneLangLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AppLanguage.entries.forEach { lang ->
                                            FilterChip(
                                                selected = s.appLanguage == lang.code,
                                                onClick = { onSetAppLanguage(lang.code) },
                                                label = { Text(lang.nativeName) },
                                                modifier = Modifier.testTag("app_lang_${lang.code}")
                                            )
                                        }
                                    }

                                    Text(
                                        text = str.espLangLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        AppLanguage.entries.forEach { lang ->
                                            FilterChip(
                                                selected = s.espLanguage == lang.code,
                                                onClick = { onSetEspLanguage(lang.code, targetHost) },
                                                label = { Text(lang.nativeName) },
                                                modifier = Modifier.testTag("esp_lang_${lang.code}")
                                            )
                                        }
                                    }

                                    OutlinedButton(
                                        onClick = { onSetEspLanguage(s.appLanguage, targetHost) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("sync_both_lang_button")
                                    ) {
                                        Text(str.syncBothLangBtn)
                                    }
                                }
                            }
                        }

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
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.Usb, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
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
                                            .testTag("settings_send_usb_html_button")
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
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(8.dp))
                                        Text(str.permSummaryTitle, style = MaterialTheme.typography.titleMedium)
                                    }
                                    val p = state.permissions
                                    PermSummaryLine(str.permBle, p.bleScan && p.bleConnect, str)
                                    PermSummaryLine(str.permCallLog, p.callLog && p.phoneState, str)
                                    PermSummaryLine(str.permContacts, p.contacts, str)
                                    PermSummaryLine(str.permCallPhone, p.callPhone, str)
                                    PermSummaryLine(str.permAnswerCalls, p.answerPhoneCalls, str)
                                    PermSummaryLine(str.permSms, p.smsGranted, str)
                                    PermSummaryLine(str.permBgNotif, p.notifications, str)
                                    OutlinedButton(
                                        onClick = onRequestPermissions,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("settings_grant_permissions_button")
                                    ) {
                                        Text(str.checkPermissionsBtn)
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
private fun PermSummaryLine(label: String, ok: Boolean, str: com.example.ui.i18n.AppStrings) {
    val statusDesc = if (ok) str.granted else str.missing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(if (ok) EmeraldSynced else CoralError)
                .semantics { contentDescription = statusDesc }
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
