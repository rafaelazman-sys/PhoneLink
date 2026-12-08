package com.example.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.KlicLinkContainer
import com.example.data.AppSettings
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.CallRecord
import com.example.model.EspStatusInfo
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
    val idfFirmwareCode: String = ""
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

    val uiState: StateFlow<KlicLinkUiState> = combine(
        bleCombined,
        syncCombined,
        _permissions,
        _firmwareCode,
        _idfFirmwareCode
    ) { ble, sync, perms, firmware, idfFirmware ->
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
            idfFirmwareCode = idfFirmware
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
            Manifest.permission.READ_CONTACTS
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
}
