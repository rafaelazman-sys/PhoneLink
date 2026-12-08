package com.example.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.KlicLinkContainer
import com.example.ble.EspHttpClient
import com.example.data.AppSettings
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.CallRecord
import com.example.model.EspDeviceConfig
import com.example.model.EspResetConfig
import com.example.model.EspStatusInfo
import com.example.model.EspWifiNetwork
import com.example.model.SmsForwardConfig
import com.example.model.SmsForwardLogEntry
import com.example.service.BleCallBridgeService
import com.example.service.SmsForwarder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PermissionStatus(
    val bleScan: Boolean = false,
    val bleConnect: Boolean = false,
    val callLog: Boolean = false,
    val phoneState: Boolean = false,
    val contacts: Boolean = false,
    val callPhone: Boolean = false,
    val answerPhoneCalls: Boolean = false,
    val receiveSms: Boolean = false,
    val readSms: Boolean = false,
    val sendSms: Boolean = false,
    val notifications: Boolean = true
) {
    val allCoreGranted: Boolean
        get() = bleScan && bleConnect && callLog && phoneState

    val smsGranted: Boolean
        get() = receiveSms && readSms && sendSms

    val allRecommendedGranted: Boolean
        get() = allCoreGranted && callPhone && answerPhoneCalls && smsGranted
}

data class KlicLinkUiState(
    val connectionState: BleConnectionState = BleConnectionState.Disconnected,
    val scannedDevices: List<BleDeviceItem> = emptyList(),
    val espStatus: EspStatusInfo? = null,
    val lastBleLog: String = "",
    val calls: List<CallRecord> = emptyList(),
    val isSyncing: Boolean = false,
    val isCallActive: Boolean = false,
    val syncMessage: String? = null,
    val settings: AppSettings = AppSettings(),
    val permissions: PermissionStatus = PermissionStatus(),
    val isBleSupported: Boolean = true,
    val isBluetoothEnabled: Boolean = true,
    val firmwareCode: String = "",
    val idfFirmwareCode: String = "",
    val espWifiNetworks: List<EspWifiNetwork> = emptyList(),
    val espWifiScanEmpty: Boolean = false,
    val isScanningEspWifi: Boolean = false,
    val espResetConfig: EspResetConfig = EspResetConfig(),
    val espDeviceConfig: EspDeviceConfig = EspDeviceConfig(),
    val isRemoteConfigBusy: Boolean = false,
    val remoteStatusMessage: String? = null,
    val smsLogs: List<SmsForwardLogEntry> = emptyList(),
    val hasBleConfigChar: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    init {
        KlicLinkContainer.init(application)
    }

    private val prefsRepo = KlicLinkContainer.prefsRepo
    private val bleManager = KlicLinkContainer.bleManager
    private val syncCoordinator = KlicLinkContainer.syncCoordinator

    private val _permissions = MutableStateFlow(readPermissionStatus())
    private val _firmwareCode = MutableStateFlow("")
    private val _idfFirmwareCode = MutableStateFlow("")
    private val _btEnabled = MutableStateFlow(bleManager.isBluetoothEnabled())

    private val _httpWifiNetworks = MutableStateFlow<List<EspWifiNetwork>>(emptyList())
    private val _httpWifiScanEmpty = MutableStateFlow(false)
    private val _isHttpWifiScanning = MutableStateFlow(false)
    private val _httpResetConfig = MutableStateFlow<EspResetConfig?>(null)
    private val _httpDeviceConfig = MutableStateFlow<EspDeviceConfig?>(null)
    private val _httpEspStatus = MutableStateFlow<EspStatusInfo?>(null)
    private val _isRemoteBusy = MutableStateFlow(false)
    private val _remoteStatusMessage = MutableStateFlow<String?>(null)

    private val bleCombined = combine(
        bleManager.connectionState,
        bleManager.scannedDevices,
        bleManager.espStatus,
        bleManager.lastBleLog,
        _btEnabled
    ) { conn, devices, esp, log, bt ->
        BleBundle(conn, devices, esp, log, bt)
    }

    private val syncCombined = combine(
        syncCoordinator.calls,
        syncCoordinator.isSyncing,
        syncCoordinator.syncMessage,
        prefsRepo.settingsFlow,
        combine(syncCoordinator.smsLogs, syncCoordinator.isCallActive) { smsLogs, callActive ->
            smsLogs to callActive
        }
    ) { calls, syncing, msg, settings, smsAndCall ->
        SyncBundle(calls, syncing, msg, settings, smsAndCall.first, smsAndCall.second)
    }

    private val remoteInnerCombined = combine(
        bleManager.espResetConfig,
        _httpResetConfig,
        combine(
            bleManager.espDeviceConfig,
            _httpDeviceConfig,
            _httpEspStatus
        ) { bleDev, httpDev, httpSt ->
            Triple(bleDev, httpDev, httpSt)
        },
        _isRemoteBusy,
        _remoteStatusMessage
    ) { bleCfg, httpCfg, devTriple, busy, msg ->
        RemoteInnerBundle(
            bleResetConfig = bleCfg,
            httpResetConfig = httpCfg,
            bleDeviceConfig = devTriple.first,
            httpDeviceConfig = devTriple.second,
            httpEspStatus = devTriple.third,
            isBusy = busy,
            remoteMsg = msg
        )
    }

    private val remoteCombined = combine(
        combine(bleManager.espWifiNetworks, _httpWifiNetworks) { bleN, httpN -> bleN.ifEmpty { httpN } },
        combine(bleManager.espWifiScanEmpty, _httpWifiScanEmpty) { bleE, httpE -> bleE || httpE },
        combine(bleManager.isEspWifiScanning, _isHttpWifiScanning) { bleS, httpS -> bleS || httpS },
        remoteInnerCombined
    ) { nets, scanEmpty, scanning, inner ->
        RemoteBundle(
            wifiNetworks = nets,
            wifiScanEmpty = scanEmpty && nets.isEmpty() && !scanning,
            isScanningWifi = scanning,
            inner = inner
        )
    }

    val uiState: StateFlow<KlicLinkUiState> = combine(
        combine(bleCombined, syncCombined, remoteCombined) { ble, sync, remote ->
            Triple(ble, sync, remote)
        },
        _permissions,
        _firmwareCode,
        _idfFirmwareCode
    ) { (ble, sync, remote), perms, firmware, idfFirmware ->
        val inner = remote.inner
        val effectiveReset = inner.bleResetConfig
            ?: inner.httpResetConfig
            ?: EspResetConfig(
                pin = sync.settings.espResetPin,
                promptSec = sync.settings.espResetPromptSec,
                holdSec = sync.settings.espResetHoldSec
            )
        val effectiveDevice = inner.bleDeviceConfig
            ?: inner.httpDeviceConfig
            ?: EspDeviceConfig()
        val effectiveStatus = ble.esp ?: inner.httpEspStatus

        KlicLinkUiState(
            connectionState = ble.conn,
            scannedDevices = ble.devices,
            espStatus = effectiveStatus,
            lastBleLog = ble.log,
            calls = sync.calls,
            isSyncing = sync.syncing,
            isCallActive = sync.isCallActive,
            syncMessage = sync.msg,
            settings = sync.settings,
            permissions = perms,
            isBleSupported = bleManager.isBleSupported(),
            isBluetoothEnabled = ble.btEnabled,
            firmwareCode = firmware,
            idfFirmwareCode = idfFirmware,
            espWifiNetworks = remote.wifiNetworks,
            espWifiScanEmpty = remote.wifiScanEmpty,
            isScanningEspWifi = remote.isScanningWifi,
            espResetConfig = effectiveReset,
            espDeviceConfig = effectiveDevice,
            isRemoteConfigBusy = inner.isBusy,
            remoteStatusMessage = inner.remoteMsg,
            smsLogs = sync.smsLogs,
            hasBleConfigChar = bleManager.hasConfigCharacteristic()
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = KlicLinkUiState(
            permissions = readPermissionStatus(),
            isBleSupported = bleManager.isBleSupported(),
            isBluetoothEnabled = bleManager.isBluetoothEnabled()
        )
    )

    init {
        loadFirmwareAsset()
        onPermissionsChanged()
        viewModelScope.launch {
            bleManager.espConfigFeedback.collect { msg ->
                _remoteStatusMessage.value = msg
            }
        }
        viewModelScope.launch {
            bleManager.espResetConfig.collect { cfg ->
                if (cfg != null) {
                    prefsRepo.setEspResetConfig(cfg.pin, cfg.promptSec, cfg.holdSec)
                }
            }
        }
        viewModelScope.launch {
            prefsRepo.settingsFlow.collect { s ->
                KlicLinkContainer.currentLanguageCode = s.appLanguage
            }
        }
    }

    private fun loadFirmwareAsset() {
        viewModelScope.launch(Dispatchers.IO) {
            val assets = getApplication<Application>().assets
            _firmwareCode.value = runCatching {
                assets.open("esp32_c3_kliclink.ino").bufferedReader().use { it.readText() }
            }.getOrDefault("// Napaka pri nalaganju esp32_c3_kliclink.ino")
            _idfFirmwareCode.value = runCatching {
                assets.open("esp32_c3_kliclink_idf4.c").bufferedReader().use { it.readText() }
            }.getOrDefault("// Napaka pri nalaganju esp32_c3_kliclink_idf4.c")
        }
    }

    fun onPermissionsChanged() {
        val status = readPermissionStatus()
        _permissions.value = status
        _btEnabled.value = bleManager.isBluetoothEnabled()
        syncCoordinator.startMonitoring()
        if (status.callLog) {
            viewModelScope.launch {
                syncCoordinator.refreshCallsFromDevice()
            }
        }
        viewModelScope.launch {
            val s = prefsRepo.settingsFlow.first()
            if (s.backgroundServiceEnabled &&
                BleCallBridgeService.hasConnectedDevicePermission(getApplication())
            ) {
                runCatching { BleCallBridgeService.start(getApplication()) }
            }
        }
    }

    fun refreshBluetoothState() {
        _btEnabled.value = bleManager.isBluetoothEnabled()
    }

    fun requiredPermissionsList(): Array<String> {
        val perms = mutableListOf(
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            perms.add(Manifest.permission.ANSWER_PHONE_CALLS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_SCAN)
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return perms.toTypedArray()
    }

    private fun readPermissionStatus(): PermissionStatus {
        val ctx = getApplication<Application>()
        fun granted(p: String) =
            ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

        val scan = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            granted(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            granted(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val connect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            granted(Manifest.permission.BLUETOOTH_CONNECT)
        } else true
        val answerCalls = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            granted(Manifest.permission.ANSWER_PHONE_CALLS)
        } else true
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            granted(Manifest.permission.POST_NOTIFICATIONS)
        } else true

        return PermissionStatus(
            bleScan = scan,
            bleConnect = connect,
            callLog = granted(Manifest.permission.READ_CALL_LOG),
            phoneState = granted(Manifest.permission.READ_PHONE_STATE),
            contacts = granted(Manifest.permission.READ_CONTACTS),
            callPhone = granted(Manifest.permission.CALL_PHONE),
            answerPhoneCalls = answerCalls,
            receiveSms = granted(Manifest.permission.RECEIVE_SMS),
            readSms = granted(Manifest.permission.READ_SMS),
            sendSms = granted(Manifest.permission.SEND_SMS),
            notifications = notif
        )
    }

    fun startScan() {
        _btEnabled.value = bleManager.isBluetoothEnabled()
        bleManager.startScan()
    }

    fun stopScan() {
        bleManager.stopScan()
    }

    fun connectToDevice(address: String, name: String) {
        viewModelScope.launch {
            prefsRepo.saveLastDevice(address, name)
            bleManager.connect(address, name)
        }
    }

    fun disconnect() {
        bleManager.disconnect()
    }

    fun syncNow() {
        viewModelScope.launch {
            syncCoordinator.syncPendingCalls()
        }
    }

    fun sendSingleCall(call: CallRecord) {
        viewModelScope.launch {
            syncCoordinator.sendSingleCall(call)
        }
    }

    fun toggleCallOrHangup(number: String, callerName: String) {
        syncCoordinator.toggleDialOrHangup(number, callerName)
    }

    fun sendTestPacket() {
        viewModelScope.launch {
            syncCoordinator.sendTestPacket()
        }
    }

    fun syncClock() {
        viewModelScope.launch {
            bleManager.syncDeviceClock()
        }
    }

    fun refreshCalls() {
        viewModelScope.launch {
            syncCoordinator.refreshCallsFromDevice()
        }
    }

    fun clearSyncMessage() {
        syncCoordinator.clearMessage()
    }

    fun clearRemoteStatusMessage() {
        _remoteStatusMessage.value = null
    }

    fun setAutoSync(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoSync(enabled) }
    }

    fun setAutoReconnect(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoReconnect(enabled) }
    }

    fun setBackgroundService(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setBackgroundService(enabled)
            val ctx = getApplication<Application>()
            if (enabled) {
                val started = runCatching { BleCallBridgeService.start(ctx) }.getOrDefault(false)
                if (!started) {
                    _remoteStatusMessage.value =
                        "Stalna storitev se bo zagnala takoj po potrditvi dovoljenja za Bluetooth."
                }
            } else {
                BleCallBridgeService.stop(ctx)
            }
        }
    }

    fun setDirectionFilters(incoming: Boolean, missed: Boolean, outgoing: Boolean) {
        viewModelScope.launch {
            prefsRepo.setDirectionFilters(incoming, missed, outgoing)
        }
    }

    fun setManualEspIp(ip: String) {
        viewModelScope.launch {
            prefsRepo.setManualEspIp(ip)
        }
    }

    fun setAppLanguage(langCode: String) {
        viewModelScope.launch {
            val clean = langCode.trim().lowercase()
            KlicLinkContainer.currentLanguageCode = clean
            prefsRepo.setAppLanguage(clean)
        }
    }

    fun setEspLanguage(langCode: String, hostOverride: String = "") {
        val clean = langCode.trim().lowercase()
        viewModelScope.launch {
            prefsRepo.setEspLanguage(clean)
            if (bleManager.hasConfigCharacteristic()) {
                val ok = bleManager.saveUiConfig(lang = clean)
                if (ok) return@launch
            }
            val host = resolveTargetHost(hostOverride)
            val currentLayout = uiState.value.settings.viewLayout
            EspHttpClient.saveUiPreferences(host, clean, currentLayout)
        }
    }

    fun setViewLayout(layoutCode: String, hostOverride: String = "") {
        val clean = layoutCode.trim().lowercase()
        viewModelScope.launch {
            prefsRepo.setViewLayout(clean)
            if (bleManager.hasConfigCharacteristic()) {
                val ok = bleManager.saveUiConfig(layout = clean)
                if (ok) return@launch
            }
            val host = resolveTargetHost(hostOverride)
            val currentLang = uiState.value.settings.espLanguage
            EspHttpClient.saveUiPreferences(host, currentLang, clean)
        }
    }

    fun saveAutoDoneConfig(enabled: Boolean, thresholdSec: Int, hostOverride: String = "") {
        val cleanSec = thresholdSec.coerceIn(1, 300)
        viewModelScope.launch {
            _isRemoteBusy.value = true
            prefsRepo.setAutoDoneConfig(enabled, cleanSec)
            if (bleManager.hasConfigCharacteristic()) {
                val ok = bleManager.saveAutoDoneConfig(enabled, cleanSec)
                _isRemoteBusy.value = false
                if (ok) {
                    _remoteStatusMessage.value =
                        "Samod. opravljeno (${if (enabled) "nad ${cleanSec}s" else "izklopljeno"}) shranjeno na telefon in ESP32."
                    return@launch
                }
            }
            val host = resolveTargetHost(hostOverride)
            val res = EspHttpClient.saveAutoDoneSettings(host, enabled, cleanSec)
            _isRemoteBusy.value = false
            res.onSuccess {
                _remoteStatusMessage.value = "Samod. opravljeno shranjeno na ESP32 ($host)."
            }.onFailure {
                _remoteStatusMessage.value = "Shranjeno lokalno na telefonu (ESP32 ni dosegljiv)."
            }
        }
    }

    private fun resolveTargetHost(hostOverride: String = ""): String {
        val current = uiState.value
        val override = hostOverride.trim()
        if (override.isNotEmpty()) return override
        val espIp = current.espStatus?.ip?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
        if (espIp != null) return espIp
        val manual = current.settings.manualEspIp.trim()
        if (manual.isNotEmpty()) return manual
        return if (current.espStatus?.apMode == true) "192.168.4.1" else "kliclink.local"
    }

    fun scanEspWifi(hostOverride: String = "") {
        viewModelScope.launch {
            _httpWifiScanEmpty.value = false
            if (bleManager.hasConfigCharacteristic()) {
                val ok = bleManager.requestWifiScan()
                if (ok) {
                    _remoteStatusMessage.value = "ESP32-C3 skenira bližnja WiFi omrežja prek BLE..."
                    return@launch
                }
            } else if (bleManager.connectionState.value is BleConnectionState.Connected) {
                _remoteStatusMessage.value =
                    "ESP32 ima starejšo kodo brez BLE WiFi storitve — posodobite esp32_c3_kliclink.ino."
            }
            val host = resolveTargetHost(hostOverride)
            _isHttpWifiScanning.value = true
            val res = EspHttpClient.scanWifi(host)
            _isHttpWifiScanning.value = false
            res.onSuccess { list ->
                _httpWifiNetworks.value = list
                _httpWifiScanEmpty.value = list.isEmpty()
                _remoteStatusMessage.value = if (list.isEmpty()) {
                    "ESP32 ni našel bližnjih WiFi omrežij ($host)."
                } else {
                    "Najdenih ${list.size} WiFi omrežij ($host)"
                }
            }.onFailure { err ->
                _remoteStatusMessage.value =
                    "WiFi skeniranje ni uspelo: najprej povežite ESP32-C3 preko BLE (${err.message ?: "brez odziva"})"
            }
        }
    }

    fun saveEspWifi(ssid: String, password: String, hostOverride: String = "") {
        val cleanSsid = ssid.trim()
        if (cleanSsid.isEmpty()) {
            _remoteStatusMessage.value = "Vnesite ime WiFi omrežja (SSID)."
            return
        }
        viewModelScope.launch {
            _isRemoteBusy.value = true
            if (bleManager.hasConfigCharacteristic()) {
                val ok = bleManager.saveEspWifi(cleanSsid, password)
                _isRemoteBusy.value = false
                if (ok) {
                    _remoteStatusMessage.value = "WiFi '$cleanSsid' poslan na ESP32-C3 — ponovni zagon..."
                    return@launch
                }
            }
            val host = resolveTargetHost(hostOverride)
            val res = EspHttpClient.saveWifi(host, cleanSsid, password)
            _isRemoteBusy.value = false
            res.onSuccess { msg ->
                _remoteStatusMessage.value = msg
            }.onFailure { err ->
                _remoteStatusMessage.value =
                    "Shranjevanje WiFi ni uspelo ($host): ${err.message ?: "preverite povezavo"}"
            }
        }
    }

    fun saveEspDeviceConfig(config: EspDeviceConfig, hostOverride: String = "") {
        val normalized = EspDeviceConfig(
            deviceName = config.deviceName.trim().ifBlank { "KlicLink-ESP32C3" },
            hostname = config.hostname.trim().lowercase().replace(" ", "-").ifBlank { "kliclink" },
            tzPosix = config.tzPosix.trim().ifBlank { "CET-1CEST,M3.5.0,M10.5.0/3" },
            oledMode = config.oledMode.ifBlank { "72x40" }
        )
        viewModelScope.launch {
            _isRemoteBusy.value = true
            _httpDeviceConfig.value = normalized
            if (bleManager.hasConfigCharacteristic()) {
                val ok = bleManager.saveEspDeviceConfig(normalized)
                _isRemoteBusy.value = false
                if (ok) {
                    _remoteStatusMessage.value =
                        "Nastavitve naprave (${normalized.hostname}.local) shranjene — ponovni zagon ESP32..."
                    return@launch
                }
            }
            val host = resolveTargetHost(hostOverride)
            val res = EspHttpClient.saveDeviceSettings(host, normalized)
            _isRemoteBusy.value = false
            res.onSuccess {
                _remoteStatusMessage.value = "Nastavitve naprave shranjene na ESP32 ($host)."
            }.onFailure { err ->
                _remoteStatusMessage.value =
                    "Shranjevanje naprave ni uspelo ($host): ${err.message ?: "ni povezave"}"
            }
        }
    }

    fun rebootEsp(hostOverride: String = "") {
        viewModelScope.launch {
            _isRemoteBusy.value = true
            if (bleManager.hasConfigCharacteristic()) {
                val ok = bleManager.rebootEsp()
                _isRemoteBusy.value = false
                if (ok) {
                    _remoteStatusMessage.value = "ESP32-C3 se ponovno zaganja..."
                    return@launch
                }
            }
            val host = resolveTargetHost(hostOverride)
            _isRemoteBusy.value = false
            _remoteStatusMessage.value = "Za ponovni zagon prek telefona povežite ESP32 preko BLE ($host)."
        }
    }

    fun refreshEspStatus(hostOverride: String = "") {
        viewModelScope.launch {
            _isRemoteBusy.value = true
            var gotBle = false
            if (bleManager.connectionState.value is BleConnectionState.Connected) {
                gotBle = bleManager.refreshStatusNow()
            }
            if (!gotBle) {
                val host = resolveTargetHost(hostOverride)
                val res = EspHttpClient.getSettings(host)
                res.onSuccess { remote ->
                    _httpEspStatus.value = remote.statusInfo
                    _httpResetConfig.value = remote.resetConfig
                    _httpDeviceConfig.value = remote.deviceConfig
                    _remoteStatusMessage.value = "Status osvežen ($host)"
                }.onFailure {
                    _remoteStatusMessage.value = "Status osvežen (BLE)."
                }
            } else {
                _remoteStatusMessage.value = "Status ESP32-C3 osvežen."
            }
            _isRemoteBusy.value = false
        }
    }

    fun saveEspResetConfig(pin: Int, promptSec: Int, holdSec: Int, hostOverride: String = "") {
        val cleanPin = pin.coerceIn(0, 21)
        val cleanPrompt = promptSec.coerceIn(0, 30)
        val cleanHold = holdSec.coerceIn(1, 30)
        viewModelScope.launch {
            _isRemoteBusy.value = true
            prefsRepo.setEspResetConfig(cleanPin, cleanPrompt, cleanHold)
            _httpResetConfig.value = EspResetConfig(cleanPin, cleanPrompt, cleanHold)

            if (bleManager.hasConfigCharacteristic()) {
                val ok = bleManager.saveEspResetConfig(cleanPin, cleanPrompt, cleanHold)
                _isRemoteBusy.value = false
                if (ok) {
                    _remoteStatusMessage.value =
                        "Časovniki (${cleanPrompt}s/${cleanHold}s, GPIO$cleanPin) shranjeni — ponovni zagon ESP32..."
                    return@launch
                }
            }

            val host = resolveTargetHost(hostOverride)
            val res = EspHttpClient.saveResetSettings(host, cleanPin, cleanPrompt, cleanHold)
            _isRemoteBusy.value = false
            res.onSuccess {
                _remoteStatusMessage.value =
                    "Časovniki ponastavitve shranjeni na ESP32 ($host)."
            }.onFailure {
                _remoteStatusMessage.value =
                    "Shranjeno lokalno na telefonu; za prenos na ESP32 povežite BLE ali WiFi ($host)."
            }
        }
    }

    fun saveSmsForwardConfig(config: SmsForwardConfig, hostOverride: String = "") {
        val cleanNumber = SmsForwarder.sanitizePhoneNumber(config.targetNumber)
        if (config.enabled && cleanNumber.isBlank()) {
            _remoteStatusMessage.value = "Vnesite ciljno telefonsko številko za posredovanje SMS."
            return
        }
        val normalized = config.copy(
            targetNumber = cleanNumber,
            keywordFilter = config.keywordFilter.trim()
        )
        viewModelScope.launch {
            _isRemoteBusy.value = true
            prefsRepo.setSmsForwardConfig(
                enabled = normalized.enabled,
                targetNumber = normalized.targetNumber,
                includeSender = normalized.includeSender,
                keywordFilter = normalized.keywordFilter
            )

            if (bleManager.hasConfigCharacteristic()) {
                val ok = bleManager.saveSmsForwardConfig(normalized, rebootEsp = true)
                _isRemoteBusy.value = false
                if (ok) {
                    _remoteStatusMessage.value =
                        "SMS posredovanje shranjeno — ponovni zagon ESP32..."
                    return@launch
                }
            }

            val host = resolveTargetHost(hostOverride)
            val res = EspHttpClient.saveSmsSettings(host, normalized)
            _isRemoteBusy.value = false
            res.onSuccess {
                _remoteStatusMessage.value = "SMS posredovanje shranjeno na telefonu in ESP32 ($host)."
            }.onFailure {
                _remoteStatusMessage.value =
                    "SMS nastavitve shranjene na telefonu (za prenos na ESP32 povežite BLE ali WiFi)."
            }
        }
    }

    fun sendTestForwardedSms(config: SmsForwardConfig) {
        val cleanNumber = SmsForwarder.sanitizePhoneNumber(config.targetNumber)
        if (cleanNumber.isBlank()) {
            _remoteStatusMessage.value = "Najprej vnesite ciljno telefonsko številko."
            return
        }
        val testCfg = config.copy(enabled = true, targetNumber = cleanNumber)
        viewModelScope.launch {
            _isRemoteBusy.value = true
            val res = withContext(Dispatchers.IO) {
                SmsForwarder.forwardSms(
                    context = getApplication(),
                    sender = "+38641000000",
                    body = "Testno sporočilo iz aplikacije KlicLink.",
                    config = testCfg,
                    senderNameOverride = "KlicLink Test"
                )
            }
            syncCoordinator.recordSmsForward(
                sender = "KlicLink Test",
                target = cleanNumber,
                preview = "Testno sporočilo iz aplikacije KlicLink.",
                success = res.forwarded,
                detailMessage = res.message
            )
            _isRemoteBusy.value = false
            _remoteStatusMessage.value = res.message
        }
    }

    fun refreshEspSettingsViaHttp(hostOverride: String = "") {
        viewModelScope.launch {
            _isRemoteBusy.value = true
            val host = resolveTargetHost(hostOverride)
            val res = EspHttpClient.getSettings(host)
            _isRemoteBusy.value = false
            res.onSuccess { remote ->
                _httpEspStatus.value = remote.statusInfo
                _httpResetConfig.value = remote.resetConfig
                _httpDeviceConfig.value = remote.deviceConfig
                prefsRepo.setEspResetConfig(
                    remote.resetConfig.pin,
                    remote.resetConfig.promptSec,
                    remote.resetConfig.holdSec
                )
                prefsRepo.setAutoDoneConfig(
                    remote.statusInfo.autoDoneEnabled,
                    remote.statusInfo.autoDoneSec
                )
                if (remote.statusInfo.lang.isNotBlank()) {
                    prefsRepo.setEspLanguage(remote.statusInfo.lang)
                }
                if (remote.statusInfo.layout.isNotBlank()) {
                    prefsRepo.setViewLayout(remote.statusInfo.layout)
                }
                if (remote.smsConfig.enabled || remote.smsConfig.targetNumber.isNotBlank()) {
                    prefsRepo.setSmsForwardConfig(
                        enabled = remote.smsConfig.enabled,
                        targetNumber = remote.smsConfig.targetNumber,
                        includeSender = remote.smsConfig.includeSender,
                        keywordFilter = remote.smsConfig.keywordFilter
                    )
                }
                if (remote.ip.isNotBlank() && remote.ip != "0.0.0.0") {
                    prefsRepo.setManualEspIp(remote.ip)
                }
                _remoteStatusMessage.value = "Nastavitve in status prebrani z ESP32 ($host)"
            }.onFailure { err ->
                _remoteStatusMessage.value = "Branje z $host ni uspelo: ${err.message ?: "brez povezave"}"
            }
        }
    }

    fun triggerEspFactoryReset(hostOverride: String = "") {
        viewModelScope.launch {
            _isRemoteBusy.value = true
            if (bleManager.hasConfigCharacteristic()) {
                val ok = bleManager.triggerEspFactoryReset()
                _isRemoteBusy.value = false
                if (ok) {
                    _remoteStatusMessage.value = "Ukaz za ponastavitev in čiščenje pomnilnika poslan na ESP32."
                    return@launch
                }
            }
            val host = resolveTargetHost(hostOverride)
            val res = EspHttpClient.factoryReset(host)
            _isRemoteBusy.value = false
            res.onSuccess {
                _remoteStatusMessage.value = "ESP32-C3 ponastavlja nastavitve in čisti pomnilnik..."
            }.onFailure { err ->
                _remoteStatusMessage.value = "Ponastavitev ni uspela: ${err.message ?: "ni povezave z ESP32"}"
            }
        }
    }

    private data class BleBundle(
        val conn: BleConnectionState,
        val devices: List<BleDeviceItem>,
        val esp: EspStatusInfo?,
        val log: String,
        val btEnabled: Boolean
    )

    private data class SyncBundle(
        val calls: List<CallRecord>,
        val syncing: Boolean,
        val msg: String?,
        val settings: AppSettings,
        val smsLogs: List<SmsForwardLogEntry>,
        val isCallActive: Boolean
    )

    private data class RemoteInnerBundle(
        val bleResetConfig: EspResetConfig?,
        val httpResetConfig: EspResetConfig?,
        val bleDeviceConfig: EspDeviceConfig?,
        val httpDeviceConfig: EspDeviceConfig?,
        val httpEspStatus: EspStatusInfo?,
        val isBusy: Boolean,
        val remoteMsg: String?
    )

    private data class RemoteBundle(
        val wifiNetworks: List<EspWifiNetwork>,
        val wifiScanEmpty: Boolean,
        val isScanningWifi: Boolean,
        val inner: RemoteInnerBundle
    )
}
