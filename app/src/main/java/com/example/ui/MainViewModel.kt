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
import com.example.model.EspResetConfig
import com.example.model.EspStatusInfo
import com.example.model.EspWifiNetwork
import com.example.service.BleCallBridgeService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PermissionStatus(
    val bleScan: Boolean = false,
    val bleConnect: Boolean = false,
    val callLog: Boolean = false,
    val phoneState: Boolean = false,
    val contacts: Boolean = false,
    val callPhone: Boolean = false,
    val notifications: Boolean = true
) {
    val allCoreGranted: Boolean
        get() = bleScan && bleConnect && callLog && phoneState
}

data class KlicLinkUiState(
    val connectionState: BleConnectionState = BleConnectionState.Disconnected,
    val scannedDevices: List<BleDeviceItem> = emptyList(),
    val espStatus: EspStatusInfo? = null,
    val lastBleLog: String = "",
    val calls: List<CallRecord> = emptyList(),
    val isSyncing: Boolean = false,
    val syncMessage: String? = null,
    val settings: AppSettings = AppSettings(),
    val permissions: PermissionStatus = PermissionStatus(),
    val isBleSupported: Boolean = true,
    val isBluetoothEnabled: Boolean = true,
    val firmwareCode: String = "",
    val idfFirmwareCode: String = "",
    val espWifiNetworks: List<EspWifiNetwork> = emptyList(),
    val isScanningEspWifi: Boolean = false,
    val espResetConfig: EspResetConfig = EspResetConfig(),
    val isRemoteConfigBusy: Boolean = false,
    val remoteStatusMessage: String? = null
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
    private val _isHttpWifiScanning = MutableStateFlow(false)
    private val _httpResetConfig = MutableStateFlow<EspResetConfig?>(null)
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
        prefsRepo.settingsFlow
    ) { calls, syncing, msg, settings ->
        SyncBundle(calls, syncing, msg, settings)
    }

    private val remoteCombined = combine(
        bleManager.espWifiNetworks,
        _httpWifiNetworks,
        bleManager.isEspWifiScanning,
        _isHttpWifiScanning,
        combine(
            bleManager.espResetConfig,
            _httpResetConfig,
            _isRemoteBusy,
            _remoteStatusMessage
        ) { bleCfg, httpCfg, busy, msg ->
            RemoteInnerBundle(bleCfg, httpCfg, busy, msg)
        }
    ) { bleNets, httpNets, bleScanning, httpScanning, inner ->
        RemoteBundle(
            wifiNetworks = bleNets.ifEmpty { httpNets },
            isScanningWifi = bleScanning || httpScanning,
            bleResetConfig = inner.bleResetConfig,
            httpResetConfig = inner.httpResetConfig,
            isBusy = inner.isBusy,
            remoteMsg = inner.remoteMsg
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
        val effectiveReset = remote.bleResetConfig
            ?: remote.httpResetConfig
            ?: EspResetConfig(
                pin = sync.settings.espResetPin,
                promptSec = sync.settings.espResetPromptSec,
                holdSec = sync.settings.espResetHoldSec
            )

        KlicLinkUiState(
            connectionState = ble.conn,
            scannedDevices = ble.devices,
            espStatus = ble.esp,
            lastBleLog = ble.log,
            calls = sync.calls,
            isSyncing = sync.syncing,
            syncMessage = sync.msg,
            settings = sync.settings,
            permissions = perms,
            isBleSupported = bleManager.isBleSupported(),
            isBluetoothEnabled = ble.btEnabled,
            firmwareCode = firmware,
            idfFirmwareCode = idfFirmware,
            espWifiNetworks = remote.wifiNetworks,
            isScanningEspWifi = remote.isScanningWifi,
            espResetConfig = effectiveReset,
            isRemoteConfigBusy = remote.isBusy,
            remoteStatusMessage = remote.remoteMsg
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
        if (status.callLog) {
            syncCoordinator.startMonitoring()
            viewModelScope.launch {
                syncCoordinator.refreshCallsFromDevice()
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
            Manifest.permission.CALL_PHONE
        )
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
                BleCallBridgeService.start(ctx)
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
            if (bleManager.hasConfigCharacteristic()) {
                val ok = bleManager.requestWifiScan()
                if (ok) {
                    _remoteStatusMessage.value = "ESP32-C3 skenira bližnja WiFi omrežja prek BLE..."
                    return@launch
                }
            }
            val host = resolveTargetHost(hostOverride)
            _isHttpWifiScanning.value = true
            val res = EspHttpClient.scanWifi(host)
            _isHttpWifiScanning.value = false
            res.onSuccess { list ->
                _httpWifiNetworks.value = list
                _remoteStatusMessage.value = "Najdenih ${list.size} WiFi omrežij ($host)"
            }.onFailure { err ->
                _remoteStatusMessage.value =
                    "WiFi skeniranje ni uspelo: povežite se prek BLE ali na omrežje KlicLink-Setup (${err.message ?: "brez odziva"})"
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
                    _remoteStatusMessage.value = "WiFi '$cleanSsid' poslan na ESP32-C3 (ponovni zagon)..."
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
                        "Časovniki (${cleanPrompt}s poziv / ${cleanHold}s držanje, GPIO$cleanPin) poslani na ESP32."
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

    fun refreshEspSettingsViaHttp(hostOverride: String = "") {
        viewModelScope.launch {
            _isRemoteBusy.value = true
            val host = resolveTargetHost(hostOverride)
            val res = EspHttpClient.getSettings(host)
            _isRemoteBusy.value = false
            res.onSuccess { remote ->
                _httpResetConfig.value = remote.resetConfig
                prefsRepo.setEspResetConfig(
                    remote.resetConfig.pin,
                    remote.resetConfig.promptSec,
                    remote.resetConfig.holdSec
                )
                if (remote.ip.isNotBlank() && remote.ip != "0.0.0.0") {
                    prefsRepo.setManualEspIp(remote.ip)
                }
                _remoteStatusMessage.value = "Nastavitve prebrane z ESP32 ($host)"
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
        val settings: AppSettings
    )

    private data class RemoteInnerBundle(
        val bleResetConfig: EspResetConfig?,
        val httpResetConfig: EspResetConfig?,
        val isBusy: Boolean,
        val remoteMsg: String?
    )

    private data class RemoteBundle(
        val wifiNetworks: List<EspWifiNetwork>,
        val isScanningWifi: Boolean,
        val bleResetConfig: EspResetConfig?,
        val httpResetConfig: EspResetConfig?,
        val isBusy: Boolean,
        val remoteMsg: String?
    )
}
