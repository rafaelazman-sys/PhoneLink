package com.example.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.example.KlicLinkContainer
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.BleProtocol
import com.example.model.DialRequest
import com.example.model.EspDeviceConfig
import com.example.model.EspResetConfig
import com.example.model.EspStatusInfo
import com.example.model.EspWifiNetwork
import com.example.model.SmsForwardConfig
import com.example.model.SmsForwardLogEntry
import com.example.model.TestSmsRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

class EspBleManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val _connectionState = MutableStateFlow<BleConnectionState>(BleConnectionState.Disconnected)
    val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val _scannedDevices = MutableStateFlow<List<BleDeviceItem>>(emptyList())
    val scannedDevices: StateFlow<List<BleDeviceItem>> = _scannedDevices.asStateFlow()

    private val _espStatus = MutableStateFlow<EspStatusInfo?>(null)
    val espStatus: StateFlow<EspStatusInfo?> = _espStatus.asStateFlow()

    private val _espWifiNetworks = MutableStateFlow<List<EspWifiNetwork>>(emptyList())
    val espWifiNetworks: StateFlow<List<EspWifiNetwork>> = _espWifiNetworks.asStateFlow()

    private val _isEspWifiScanning = MutableStateFlow(false)
    val isEspWifiScanning: StateFlow<Boolean> = _isEspWifiScanning.asStateFlow()

    private val _espWifiScanEmpty = MutableStateFlow(false)
    val espWifiScanEmpty: StateFlow<Boolean> = _espWifiScanEmpty.asStateFlow()

    private val _espResetConfig = MutableStateFlow<EspResetConfig?>(null)
    val espResetConfig: StateFlow<EspResetConfig?> = _espResetConfig.asStateFlow()

    private val _espDeviceConfig = MutableStateFlow<EspDeviceConfig?>(null)
    val espDeviceConfig: StateFlow<EspDeviceConfig?> = _espDeviceConfig.asStateFlow()

    private val _espConfigFeedback = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val espConfigFeedback: SharedFlow<String> = _espConfigFeedback.asSharedFlow()

    private val _dialRequests = MutableSharedFlow<DialRequest>(extraBufferCapacity = 8)
    val dialRequests: SharedFlow<DialRequest> = _dialRequests.asSharedFlow()

    private val _hangupRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val hangupRequests: SharedFlow<Unit> = _hangupRequests.asSharedFlow()

    private val _testSmsRequests = MutableSharedFlow<TestSmsRequest>(extraBufferCapacity = 8)
    val testSmsRequests: SharedFlow<TestSmsRequest> = _testSmsRequests.asSharedFlow()

    data class SmsConfigSyncEvent(
        val config: SmsForwardConfig,
        val fromLiveWebEdit: Boolean
    )

    private val _smsConfigEvents = MutableSharedFlow<SmsConfigSyncEvent>(extraBufferCapacity = 8)
    val smsConfigEvents: SharedFlow<SmsConfigSyncEvent> = _smsConfigEvents.asSharedFlow()

    data class AutoDoneSyncEvent(
        val enabled: Boolean,
        val thresholdSec: Int,
        val fromLiveWebEdit: Boolean
    )

    private val _autoDoneEvents = MutableSharedFlow<AutoDoneSyncEvent>(extraBufferCapacity = 8)
    val autoDoneEvents: SharedFlow<AutoDoneSyncEvent> = _autoDoneEvents.asSharedFlow()

    data class UiConfigSyncEvent(
        val lang: String?,
        val layout: String?,
        val phoneLang: String? = null,
        val fromLiveWebEdit: Boolean
    )

    private val _uiConfigEvents = MutableSharedFlow<UiConfigSyncEvent>(extraBufferCapacity = 8)
    val uiConfigEvents: SharedFlow<UiConfigSyncEvent> = _uiConfigEvents.asSharedFlow()

    private val _lastBleLog = MutableStateFlow("BLE Ready")
    val lastBleLog: StateFlow<String> = _lastBleLog.asStateFlow()

    private var activeGatt: BluetoothGatt? = null
    private var currentMtu: Int = 23
    private var scanCallback: ScanCallback? = null
    private var wifiScanTimeoutJob: Job? = null
    private val writeMutex = Mutex()
    private var pendingWriteDeferred: CompletableDeferred<Boolean>? = null
    private var pendingDescriptorDeferred: CompletableDeferred<Boolean>? = null
    private val cfgRxBuffer = StringBuilder()
    @Volatile
    private var expectingRebootUntilMs: Long = 0L
    @Volatile
    private var retriedServiceRefresh: Boolean = false

    fun isExpectingReboot(): Boolean = System.currentTimeMillis() < expectingRebootUntilMs

    fun isBleSupported(): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) &&
            bluetoothAdapter != null

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    fun hasScanPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }

    fun hasConnectPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    fun hasConfigCharacteristic(): Boolean {
        val gatt = activeGatt ?: return false
        val service = gatt.getService(BleProtocol.SERVICE_UUID) ?: return false
        return service.getCharacteristic(BleProtocol.CHAR_CONFIG_UUID) != null
    }

    private fun refreshGattCache(gatt: BluetoothGatt): Boolean =
        runCatching {
            val method = gatt.javaClass.getMethod("refresh")
            (method.invoke(gatt) as? Boolean) ?: false
        }.getOrDefault(false)

    @SuppressLint("MissingPermission")
    fun startScan() {
        val str = KlicLinkContainer.currentStrings()
        if (!isBleSupported()) {
            _connectionState.value = BleConnectionState.Error(str.bleNotSupported)
            return
        }
        if (!isBluetoothEnabled()) {
            _connectionState.value = BleConnectionState.Error(str.bleDisabledError)
            return
        }
        if (!hasScanPermission()) {
            _connectionState.value = BleConnectionState.Error(str.bleMissingScanPerm)
            return
        }

        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: run {
            _connectionState.value = BleConnectionState.Error(str.bleScannerUnavailable)
            return
        }

        stopScan()
        _scannedDevices.value = emptyList()
        _connectionState.value = BleConnectionState.Scanning
        _lastBleLog.value = str.bleScanningDevices

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                val curStr = KlicLinkContainer.currentStrings()
                val name = try {
                    device.name ?: result.scanRecord?.deviceName ?: curStr.bleUnknownDevice
                } catch (_: SecurityException) {
                    result.scanRecord?.deviceName ?: curStr.bleUnknownDevice
                }
                val hasKlicService = result.scanRecord?.serviceUuids
                    ?.any { it == ParcelUuid(BleProtocol.SERVICE_UUID) } == true
                val isKlicName = name.contains("KlicLink", ignoreCase = true) ||
                    name.contains("ESP32", ignoreCase = true)

                val item = BleDeviceItem(
                    name = name,
                    address = device.address,
                    rssi = result.rssi,
                    isKlicLinkDevice = hasKlicService || isKlicName
                )

                val current = _scannedDevices.value.toMutableList()
                val idx = current.indexOfFirst { it.address == item.address }
                if (idx >= 0) {
                    current[idx] = item
                } else {
                    current.add(item)
                }
                current.sortWith(compareByDescending<BleDeviceItem> { it.isKlicLinkDevice }.thenByDescending { it.rssi })
                _scannedDevices.value = current
            }

            override fun onScanFailed(errorCode: Int) {
                val curStr = KlicLinkContainer.currentStrings()
                val msg = curStr.bleScanFailed.format(errorCode)
                _connectionState.value = BleConnectionState.Error(msg)
                _lastBleLog.value = msg
            }
        }

        scanCallback = callback
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner.startScan(null, settings, callback)

        scope.launch {
            delay(12_000)
            if (_connectionState.value is BleConnectionState.Scanning) {
                stopScan()
                _connectionState.value = BleConnectionState.Disconnected
                _lastBleLog.value = KlicLinkContainer.currentStrings().bleScanFinished.format(_scannedDevices.value.size)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        val cb = scanCallback ?: return
        if (hasScanPermission()) {
            try {
                bluetoothAdapter?.bluetoothLeScanner?.stopScan(cb)
            } catch (_: Exception) {
            }
        }
        scanCallback = null
        if (_connectionState.value is BleConnectionState.Scanning) {
            _connectionState.value = BleConnectionState.Disconnected
        }
    }

    @SuppressLint("MissingPermission")
    fun scanAndAutoConnectFirstKlicLink(onConnectedCandidate: (String, String) -> Unit) {
        if (!isBleSupported() || !isBluetoothEnabled() || !hasScanPermission() || !hasConnectPermission()) return
        if (_connectionState.value !is BleConnectionState.Disconnected) return

        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: return
        stopScan()
        _connectionState.value = BleConnectionState.Scanning
        _lastBleLog.value = KlicLinkContainer.currentStrings().bleAutoSearching

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                val name = try {
                    device.name ?: result.scanRecord?.deviceName ?: "KlicLink-ESP32C3"
                } catch (_: SecurityException) {
                    result.scanRecord?.deviceName ?: "KlicLink-ESP32C3"
                }
                val hasKlicService = result.scanRecord?.serviceUuids
                    ?.any { it == ParcelUuid(BleProtocol.SERVICE_UUID) } == true
                val isKlicName = name.contains("KlicLink", ignoreCase = true) ||
                    name.contains("ESP32", ignoreCase = true)

                val item = BleDeviceItem(
                    name = name,
                    address = device.address,
                    rssi = result.rssi,
                    isKlicLinkDevice = hasKlicService || isKlicName
                )
                val current = _scannedDevices.value.toMutableList()
                val idx = current.indexOfFirst { it.address == item.address }
                if (idx >= 0) current[idx] = item else current.add(item)
                current.sortWith(compareByDescending<BleDeviceItem> { it.isKlicLinkDevice }.thenByDescending { it.rssi })
                _scannedDevices.value = current

                if (item.isKlicLinkDevice) {
                    stopScan()
                    onConnectedCandidate(item.address, item.name)
                    connect(item.address, item.name)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                _connectionState.value = BleConnectionState.Disconnected
            }
        }

        scanCallback = callback
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner.startScan(null, settings, callback)

        scope.launch {
            delay(5_500)
            if (_connectionState.value is BleConnectionState.Scanning && scanCallback == callback) {
                stopScan()
                _connectionState.value = BleConnectionState.Disconnected
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(address: String, displayName: String? = null) {
        val str = KlicLinkContainer.currentStrings()
        if (!hasConnectPermission()) {
            _connectionState.value = BleConnectionState.Error(str.bleMissingConnectPerm)
            return
        }
        val adapter = bluetoothAdapter ?: return
        stopScan()
        disconnect()

        val device: BluetoothDevice = try {
            adapter.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) {
            _connectionState.value = BleConnectionState.Error(str.bleInvalidMac.format(address))
            return
        }

        val label = displayName ?: try {
            device.name ?: address
        } catch (_: SecurityException) {
            address
        }

        retriedServiceRefresh = false
        _connectionState.value = BleConnectionState.Connecting(label, address)
        _lastBleLog.value = "${str.connectingPrefix} $label ($address)..."

        activeGatt = device.connectGatt(
            context,
            false,
            createGattCallback(label, address),
            BluetoothDevice.TRANSPORT_LE
        )
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        try {
            activeGatt?.disconnect()
            activeGatt?.close()
        } catch (_: Exception) {
        }
        activeGatt = null
        currentMtu = 23
        wifiScanTimeoutJob?.cancel()
        wifiScanTimeoutJob = null
        _isEspWifiScanning.value = false
        synchronized(cfgRxBuffer) { cfgRxBuffer.clear() }
        if (_connectionState.value !is BleConnectionState.Scanning) {
            _connectionState.value = BleConnectionState.Disconnected
        }
    }

    private fun createGattCallback(label: String, address: String): BluetoothGattCallback =
        object : BluetoothGattCallback() {
            @SuppressLint("MissingPermission")
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                val str = KlicLinkContainer.currentStrings()
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    expectingRebootUntilMs = 0L
                    synchronized(cfgRxBuffer) { cfgRxBuffer.clear() }
                    refreshGattCache(gatt)
                    _lastBleLog.value = str.bleConnectedMtuReq
                    gatt.requestMtu(512)
                } else {
                    try {
                        gatt.close()
                    } catch (_: Exception) {
                    }
                    if (activeGatt == gatt) activeGatt = null
                    wifiScanTimeoutJob?.cancel()
                    wifiScanTimeoutJob = null
                    _isEspWifiScanning.value = false
                    synchronized(cfgRxBuffer) { cfgRxBuffer.clear() }
                    val rebooting = isExpectingReboot()
                    if (rebooting) {
                        _connectionState.value = BleConnectionState.Disconnected
                        _lastBleLog.value = str.bleEspRebootingLog
                    } else {
                        val discMsg = str.bleDisconnectedStatus.format(status)
                        _connectionState.value = if (status != BluetoothGatt.GATT_SUCCESS && status != 0) {
                            BleConnectionState.Error(discMsg)
                        } else {
                            BleConnectionState.Disconnected
                        }
                        _lastBleLog.value = discMsg
                    }
                }
            }

            @SuppressLint("MissingPermission")
            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                currentMtu = if (status == BluetoothGatt.GATT_SUCCESS) mtu else 23
                _lastBleLog.value = KlicLinkContainer.currentStrings().bleMtuDiscovering.format(currentMtu)
                scope.launch {
                    delay(200)
                    gatt.discoverServices()
                }
            }

            @SuppressLint("MissingPermission")
            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val str = KlicLinkContainer.currentStrings()
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    _connectionState.value = BleConnectionState.Error(str.bleGattDiscoveryError.format(status))
                    return
                }
                val service = gatt.getService(BleProtocol.SERVICE_UUID)
                if (service == null) {
                    if (!retriedServiceRefresh) {
                        retriedServiceRefresh = true
                        refreshGattCache(gatt)
                        scope.launch {
                            delay(250)
                            gatt.discoverServices()
                        }
                        return
                    }
                    _connectionState.value = BleConnectionState.Error(str.bleNoServiceError)
                    disconnect()
                    return
                }

                val configChar = service.getCharacteristic(BleProtocol.CHAR_CONFIG_UUID)
                if (configChar == null && !retriedServiceRefresh) {
                    retriedServiceRefresh = true
                    refreshGattCache(gatt)
                    scope.launch {
                        delay(250)
                        gatt.discoverServices()
                    }
                    return
                }

                _connectionState.value = BleConnectionState.Connected(
                    deviceName = label,
                    address = address,
                    mtu = currentMtu
                )
                _lastBleLog.value = if (configChar != null) {
                    str.bleGattReady.format(currentMtu)
                } else {
                    str.bleOldFirmwareWarn
                }

                scope.launch {
                    synchronized(cfgRxBuffer) { cfgRxBuffer.clear() }
                    val statusChar = service.getCharacteristic(BleProtocol.CHAR_STATUS_UUID)
                    if (statusChar != null) {
                        val okSt = enableNotificationsAwait(gatt, statusChar)
                        if (!okSt) {
                            delay(200)
                            enableNotificationsAwait(gatt, statusChar)
                        }
                    }

                    if (configChar != null) {
                        var okCfg = enableNotificationsAwait(gatt, configChar)
                        if (!okCfg) {
                            delay(200)
                            okCfg = enableNotificationsAwait(gatt, configChar)
                        }
                        if (!okCfg) {
                            _lastBleLog.value = KlicLinkContainer.currentStrings().bleCccdWarn
                        }
                    }

                    if (statusChar != null) {
                        delay(150)
                        try {
                            gatt.readCharacteristic(statusChar)
                        } catch (_: Exception) {
                        }
                    }

                    delay(300)
                    syncDeviceClock()

                    if (configChar != null) {
                        delay(200)
                        requestEspConfig()
                    }
                }
            }

            override fun onDescriptorWrite(
                gatt: BluetoothGatt,
                descriptor: BluetoothGattDescriptor,
                status: Int
            ) {
                pendingDescriptorDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                pendingWriteDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    handleCharacteristicPayload(characteristic.uuid, characteristic.value)
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    handleCharacteristicPayload(characteristic.uuid, value)
                }
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                handleCharacteristicPayload(characteristic.uuid, characteristic.value)
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                handleCharacteristicPayload(characteristic.uuid, value)
            }
        }

    private fun handleCharacteristicPayload(uuid: java.util.UUID, bytes: ByteArray?) {
        when (uuid) {
            BleProtocol.CHAR_STATUS_UUID -> parseStatusBytes(bytes)
            BleProtocol.CHAR_CONFIG_UUID -> parseConfigChunk(bytes)
        }
    }

    private fun parseStatusBytes(bytes: ByteArray?) {
        if (bytes == null || bytes.isEmpty()) return
        val raw = bytes.toString(Charsets.UTF_8)
        try {
            val obj = JSONObject(raw)
            val prev = _espStatus.value ?: EspStatusInfo()
            val rstPin = obj.optInt("rstPin", _espResetConfig.value?.pin ?: prev.resetPin).coerceIn(0, 21)
            val rstPrompt = obj.optInt("rstPrompt", _espResetConfig.value?.promptSec ?: prev.resetPromptSec).coerceIn(0, 30)
            val rstHold = obj.optInt("rstHold", _espResetConfig.value?.holdSec ?: prev.resetHoldSec).coerceIn(1, 30)
            val ap = obj.optBoolean("ap", prev.apMode)
            val ip = obj.optString("ip", prev.ip)
            _espStatus.value = prev.copy(
                ip = ip,
                dns = obj.optString("dns", prev.dns.ifBlank { "kliclink.local" }),
                apMode = ap,
                wifiConnected = obj.optBoolean("wifiOk", !ap && ip.isNotBlank() && ip != "0.0.0.0"),
                bleConnected = obj.optBoolean("bleOk", true),
                wifiRssi = obj.optInt("rssi", prev.wifiRssi),
                ssid = obj.optString("ssid", prev.ssid),
                uptimeSec = obj.optLong("up", prev.uptimeSec),
                espTime = obj.optString("t", prev.espTime),
                dstLabel = obj.optString("dst", prev.dstLabel),
                spiffsUsedPct = obj.optInt("spiffs", prev.spiffsUsedPct),
                smsEnabled = obj.optBoolean("smsEn", prev.smsEnabled),
                smsTarget = obj.optString("smsNum", prev.smsTarget),
                pendingCount = obj.optInt("pending", prev.pendingCount),
                doneCount = obj.optInt("done", prev.doneCount),
                resetPin = rstPin,
                resetPromptSec = rstPrompt,
                resetHoldSec = rstHold,
                lastStatusNote = obj.optString("msg", prev.lastStatusNote),
                ringing = obj.optBoolean("ringing", prev.ringing),
                ringNumber = obj.optString("ringNum", prev.ringNumber),
                ringName = obj.optString("ringName", prev.ringName),
                usbConnected = obj.optBoolean("usbOk", prev.usbConnected),
                ledPin = obj.optInt("ledPin", prev.ledPin).coerceIn(-1, 21),
                ledActiveLow = obj.optBoolean("ledActiveLow", prev.ledActiveLow),
                ledHeartbeatSec = obj.optInt("ledHeartbeatSec", prev.ledHeartbeatSec).coerceIn(1, 120),
                noSleep = obj.optBoolean("noSleep", prev.noSleep)
            )
            if (obj.has("rstPrompt") || obj.has("rstHold")) {
                _espResetConfig.value = EspResetConfig(pin = rstPin, promptSec = rstPrompt, holdSec = rstHold)
            }
        } catch (_: Exception) {
        }
    }

    private fun parseConfigChunk(bytes: ByteArray?) {
        if (bytes == null || bytes.isEmpty()) return
        val chunk = bytes.toString(Charsets.UTF_8)
        synchronized(cfgRxBuffer) {
            cfgRxBuffer.append(chunk)
            if (cfgRxBuffer.length > 8192) {
                cfgRxBuffer.clear()
                return
            }
            var nlIdx = cfgRxBuffer.indexOf("\n")
            if (nlIdx < 0 && cfgRxBuffer.startsWith("{") && cfgRxBuffer.endsWith("}")) {
                // Handle single-frame notifications without trailing newline
                val single = cfgRxBuffer.toString().trim()
                if (runCatching { JSONObject(single) }.isSuccess) {
                    cfgRxBuffer.clear()
                    processConfigJsonLine(single)
                    return
                }
            }
            while (nlIdx >= 0) {
                val line = cfgRxBuffer.substring(0, nlIdx).trim()
                cfgRxBuffer.delete(0, nlIdx + 1)
                if (line.isNotEmpty()) {
                    processConfigJsonLine(line)
                }
                nlIdx = cfgRxBuffer.indexOf("\n")
            }
        }
    }

    private fun processConfigJsonLine(rawLine: String) {
        val candidate = runCatching {
            JSONObject(rawLine)
            rawLine
        }.getOrElse {
            val evIdx = rawLine.lastIndexOf("{\"ev\":")
            if (evIdx > 0) rawLine.substring(evIdx) else rawLine
        }
        try {
            val obj = JSONObject(candidate)
            when (obj.optString("ev")) {
                "wifi" -> {
                    wifiScanTimeoutJob?.cancel()
                    wifiScanTimeoutJob = null
                    val errCode = if (obj.has("err")) obj.optInt("err", 0) else 0
                    val arr = obj.optJSONArray("nets")
                    val nets = mutableListOf<EspWifiNetwork>()
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val n = arr.getJSONObject(i)
                            val ssid = n.optString("s", n.optString("ssid", "")).trim()
                            if (ssid.isNotEmpty()) {
                                nets.add(
                                    EspWifiNetwork(
                                        ssid = ssid,
                                        rssi = n.optInt("r", n.optInt("rssi", -99)),
                                        encrypted = n.optBoolean("e", n.optBoolean("enc", true))
                                    )
                                )
                            }
                        }
                    }
                    val sorted = nets.distinctBy { it.ssid }.sortedByDescending { it.rssi }
                    _espWifiNetworks.value = sorted
                    _espWifiScanEmpty.value = sorted.isEmpty()
                    _isEspWifiScanning.value = false
                    val str = KlicLinkContainer.currentStrings()
                    val foundLog = str.wifiFoundCount.format(sorted.size, "BLE")
                    _lastBleLog.value = foundLog
                    if (sorted.isEmpty()) {
                        val extra = if (errCode < 0) " ($errCode)" else ""
                        _espConfigFeedback.tryEmit(str.wifiNoneFound.format("BLE$extra"))
                    } else {
                        _espConfigFeedback.tryEmit(foundLog)
                    }
                }

                "cfg" -> {
                    val pin = obj.optInt("rstPin", 9).coerceIn(0, 21)
                    val prompt = obj.optInt("rstPrompt", 3).coerceIn(0, 30)
                    val hold = obj.optInt("rstHold", 5).coerceIn(1, 30)
                    _espResetConfig.value = EspResetConfig(pin = pin, promptSec = prompt, holdSec = hold)

                    val prev = _espStatus.value ?: EspStatusInfo()
                    val devName = obj.optString("dev", prev.deviceName)
                    val hostName = obj.optString("host", prev.hostname)
                    val tzPosix = obj.optString("tz", prev.tzPosix)
                    val oledMode = obj.optString("oled", prev.oledMode)
                    val ledPin = obj.optInt("ledPin", prev.ledPin).coerceIn(-1, 21)
                    val ledActiveLow = obj.optBoolean("ledActiveLow", prev.ledActiveLow)
                    val ledHeartbeatSec = obj.optInt("ledHeartbeatSec", prev.ledHeartbeatSec).coerceIn(1, 120)
                    val noSleep = obj.optBoolean("noSleep", prev.noSleep)
                    _espDeviceConfig.value = EspDeviceConfig(
                        deviceName = devName,
                        hostname = hostName,
                        tzPosix = tzPosix,
                        oledMode = oledMode,
                        ledPin = ledPin,
                        ledActiveLow = ledActiveLow,
                        ledHeartbeatSec = ledHeartbeatSec,
                        noSleep = noSleep
                    )

                    val ap = obj.optBoolean("ap", prev.apMode)
                    val ip = obj.optString("ip", prev.ip)
                    _espStatus.value = prev.copy(
                        ip = ip,
                        dns = obj.optString("dns", prev.dns.ifBlank { "$hostName.local" }),
                        apMode = ap,
                        wifiConnected = obj.optBoolean("wifiOk", !ap && ip.isNotBlank() && ip != "0.0.0.0"),
                        bleConnected = obj.optBoolean("bleOk", true),
                        wifiRssi = obj.optInt("rssi", prev.wifiRssi),
                        ssid = obj.optString("ssid", prev.ssid),
                        uptimeSec = obj.optLong("up", prev.uptimeSec),
                        espTime = obj.optString("t", prev.espTime),
                        dstLabel = obj.optString("dst", prev.dstLabel),
                        spiffsUsedPct = obj.optInt("spiffs", prev.spiffsUsedPct),
                        smsEnabled = obj.optBoolean("smsEn", prev.smsEnabled),
                        smsTarget = obj.optString("smsNum", prev.smsTarget),
                        pendingCount = obj.optInt("pending", prev.pendingCount),
                        doneCount = obj.optInt("done", prev.doneCount),
                        resetPin = pin,
                        resetPromptSec = prompt,
                        resetHoldSec = hold,
                        lastStatusNote = obj.optString("msg", prev.lastStatusNote),
                        deviceName = devName,
                        hostname = hostName,
                        tzPosix = tzPosix,
                        oledMode = oledMode,
                        autoDoneEnabled = obj.optBoolean("autoDoneEn", prev.autoDoneEnabled),
                        autoDoneSec = obj.optInt("autoDoneSec", prev.autoDoneSec).coerceIn(1, 300),
                        lang = obj.optString("lang", prev.lang).ifBlank { prev.lang },
                        layout = obj.optString("layout", prev.layout).ifBlank { prev.layout },
                        ringing = obj.optBoolean("ringing", prev.ringing),
                        ringNumber = obj.optString("ringNum", prev.ringNumber),
                        ringName = obj.optString("ringName", prev.ringName),
                        usbConnected = obj.optBoolean("usbOk", prev.usbConnected),
                        ledPin = ledPin,
                        ledActiveLow = ledActiveLow,
                        ledHeartbeatSec = ledHeartbeatSec,
                        noSleep = noSleep
                    )
                    if (obj.has("smsEn") || obj.has("smsNum")) {
                        val smsCfg = SmsForwardConfig(
                            enabled = obj.optBoolean("smsEn", false),
                            targetNumber = obj.optString("smsNum", "").trim(),
                            includeSender = obj.optBoolean("smsInc", true),
                            keywordFilter = obj.optString("smsFlt", "").trim()
                        )
                        _smsConfigEvents.tryEmit(SmsConfigSyncEvent(smsCfg, fromLiveWebEdit = false))
                    }
                    if (obj.has("autoDoneEn") || obj.has("autoDoneSec")) {
                        _autoDoneEvents.tryEmit(
                            AutoDoneSyncEvent(
                                enabled = obj.optBoolean("autoDoneEn", true),
                                thresholdSec = obj.optInt("autoDoneSec", 120).coerceIn(1, 300),
                                fromLiveWebEdit = false
                            )
                        )
                    }
                    if (obj.has("lang") || obj.has("layout") || obj.has("phoneLang")) {
                        _uiConfigEvents.tryEmit(
                            UiConfigSyncEvent(
                                lang = if (obj.has("lang")) obj.optString("lang", "en") else null,
                                layout = if (obj.has("layout")) obj.optString("layout", "portrait") else null,
                                phoneLang = if (obj.has("phoneLang")) obj.optString("phoneLang", "").takeIf { it.isNotBlank() } else null,
                                fromLiveWebEdit = false
                            )
                        )
                    }
                }

                "sms_cfg" -> {
                    val smsCfg = SmsForwardConfig(
                        enabled = obj.optBoolean("en", false),
                        targetNumber = obj.optString("num", "").trim(),
                        includeSender = obj.optBoolean("inc", true),
                        keywordFilter = obj.optString("flt", "").trim()
                    )
                    _smsConfigEvents.tryEmit(SmsConfigSyncEvent(smsCfg, fromLiveWebEdit = true))
                }

                "auto_done_cfg" -> {
                    val en = obj.optBoolean("en", true)
                    val sec = obj.optInt("sec", 120).coerceIn(1, 300)
                    _autoDoneEvents.tryEmit(AutoDoneSyncEvent(en, sec, fromLiveWebEdit = true))
                }

                "ui_cfg" -> {
                    _uiConfigEvents.tryEmit(
                        UiConfigSyncEvent(
                            lang = if (obj.has("lang")) obj.optString("lang", "en") else null,
                            layout = if (obj.has("layout")) obj.optString("layout", "portrait") else null,
                            phoneLang = if (obj.has("phoneLang")) obj.optString("phoneLang", "").takeIf { it.isNotBlank() } else null,
                            fromLiveWebEdit = true
                        )
                    )
                }

                "ack" -> {
                    val str = KlicLinkContainer.currentStrings()
                    val msg = obj.optString("msg", str.bleAckFallback).ifBlank { str.bleAckFallback }
                    if (obj.optBoolean("reboot", false)) {
                        expectingRebootUntilMs = System.currentTimeMillis() + 12_000L
                    }
                    _lastBleLog.value = msg
                    _espConfigFeedback.tryEmit(msg)
                }

                "dial" -> {
                    val num = obj.optString("num", "").trim()
                    val name = obj.optString("name", "").trim()
                    if (num.isNotEmpty()) {
                        _lastBleLog.value = KlicLinkContainer.currentStrings().bleWebDialLog.format(num)
                        _dialRequests.tryEmit(DialRequest(number = num, callerName = name))
                    }
                }

                "hangup" -> {
                    _lastBleLog.value = KlicLinkContainer.currentStrings().bleWebHangupLog
                    _hangupRequests.tryEmit(Unit)
                }

                "test_sms" -> {
                    val num = obj.optString("num", "").trim()
                    val inc = if (obj.has("inc")) obj.optBoolean("inc", true) else null
                    val flt = if (obj.has("flt")) obj.optString("flt", "") else null
                    _lastBleLog.value = KlicLinkContainer.currentStrings().bleWebTestSmsLog
                    _testSmsRequests.tryEmit(
                        TestSmsRequest(
                            targetNumber = num,
                            includeSender = inc,
                            keywordFilter = flt
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
    }

    suspend fun sendCallJson(jsonLine: String): Boolean = writeMutex.withLock {
        val gatt = activeGatt ?: return@withLock false
        val service = gatt.getService(BleProtocol.SERVICE_UUID) ?: return@withLock false
        val char = service.getCharacteristic(BleProtocol.CHAR_CALL_UUID) ?: return@withLock false
        if (!hasConnectPermission()) return@withLock false

        val str = KlicLinkContainer.currentStrings()
        val ok = writeChunked(gatt, char, jsonLine)
        if (ok) {
            _lastBleLog.value = str.blePacketSentLog.format(jsonLine.length + 1)
        } else {
            _lastBleLog.value = str.blePacketErrorLog
        }
        ok
    }

    suspend fun sendConfigCommand(jsonObj: JSONObject): Boolean = writeMutex.withLock {
        val gatt = activeGatt ?: return@withLock false
        val service = gatt.getService(BleProtocol.SERVICE_UUID) ?: return@withLock false
        val char = service.getCharacteristic(BleProtocol.CHAR_CONFIG_UUID) ?: return@withLock false
        if (!hasConnectPermission()) return@withLock false

        writeChunked(gatt, char, jsonObj.toString())
    }

    suspend fun requestWifiScan(): Boolean {
        wifiScanTimeoutJob?.cancel()
        _espWifiScanEmpty.value = false
        _isEspWifiScanning.value = true
        val ok = sendConfigCommand(JSONObject().apply { put("cmd", "wifi_scan") })
        if (ok) {
            wifiScanTimeoutJob = scope.launch {
                delay(16_000)
                if (_isEspWifiScanning.value) {
                    _isEspWifiScanning.value = false
                    _espConfigFeedback.tryEmit(KlicLinkContainer.currentStrings().bleWifiTimeoutMsg)
                }
            }
        } else {
            _isEspWifiScanning.value = false
        }
        return ok
    }

    suspend fun saveEspWifi(ssid: String, password: String): Boolean {
        expectingRebootUntilMs = System.currentTimeMillis() + 12_000L
        val obj = JSONObject().apply {
            put("cmd", "wifi_set")
            put("ssid", ssid.trim())
            put("pass", password)
        }
        val ok = sendConfigCommand(obj)
        if (!ok) expectingRebootUntilMs = 0L
        return ok
    }

    suspend fun saveEspResetConfig(pin: Int, promptSec: Int, holdSec: Int): Boolean {
        expectingRebootUntilMs = System.currentTimeMillis() + 12_000L
        val obj = JSONObject().apply {
            put("cmd", "set_reset")
            put("pin", pin.coerceIn(0, 21))
            put("promptSec", promptSec.coerceIn(0, 30))
            put("holdSec", holdSec.coerceIn(1, 30))
        }
        val ok = sendConfigCommand(obj)
        if (!ok) expectingRebootUntilMs = 0L
        return ok
    }

    suspend fun saveEspDeviceConfig(config: EspDeviceConfig): Boolean {
        expectingRebootUntilMs = System.currentTimeMillis() + 12_000L
        val obj = JSONObject().apply {
            put("cmd", "set_device")
            put("dev", config.deviceName.trim())
            put("host", config.hostname.trim().lowercase().replace(" ", "-"))
            put("tz", config.tzPosix.trim())
            put("oled", config.oledMode)
            put("ledPin", config.ledPin.coerceIn(-1, 21))
            put("ledActiveLow", config.ledActiveLow)
            put("ledHeartbeatSec", config.ledHeartbeatSec.coerceIn(1, 120))
            put("noSleep", config.noSleep)
            put("reboot", true)
        }
        val ok = sendConfigCommand(obj)
        if (!ok) expectingRebootUntilMs = 0L
        return ok
    }

    suspend fun saveEspHardwareConfig(
        ledPin: Int,
        ledActiveLow: Boolean,
        ledHeartbeatSec: Int,
        noSleep: Boolean
    ): Boolean {
        val obj = JSONObject().apply {
            put("cmd", "set_device")
            put("ledPin", ledPin.coerceIn(-1, 21))
            put("ledActiveLow", ledActiveLow)
            put("ledHeartbeatSec", ledHeartbeatSec.coerceIn(1, 120))
            put("noSleep", noSleep)
            put("reboot", false)
        }
        return sendConfigCommand(obj)
    }

    suspend fun saveSmsForwardConfig(config: SmsForwardConfig, rebootEsp: Boolean = true): Boolean {
        if (rebootEsp) expectingRebootUntilMs = System.currentTimeMillis() + 12_000L
        val obj = JSONObject().apply {
            put("cmd", "set_sms")
            put("en", config.enabled)
            put("num", config.targetNumber.trim())
            put("inc", config.includeSender)
            put("flt", config.keywordFilter.trim())
            put("reboot", rebootEsp)
        }
        val ok = sendConfigCommand(obj)
        if (!ok) expectingRebootUntilMs = 0L
        return ok
    }

    suspend fun sendSmsLog(entry: SmsForwardLogEntry): Boolean {
        val cleanPreview = entry.preview
            .replace("\r", " ")
            .replace("\n", " ")
            .trim()
            .take(100)
        val obj = JSONObject().apply {
            put("cmd", "sms_log")
            put("sender", entry.sender.take(40))
            put("target", entry.target.take(32))
            put("preview", cleanPreview)
            put("ts", entry.timestampSec)
            put("ok", entry.success)
        }
        return sendConfigCommand(obj)
    }

    suspend fun saveAutoDoneConfig(enabled: Boolean, thresholdSec: Int): Boolean {
        val obj = JSONObject().apply {
            put("cmd", "set_auto_done")
            put("en", enabled)
            put("sec", thresholdSec.coerceIn(1, 300))
        }
        return sendConfigCommand(obj)
    }

    suspend fun saveUiConfig(
        lang: String? = null,
        layout: String? = null,
        phoneLang: String? = null,
        noSleep: Boolean? = null
    ): Boolean {
        val obj = JSONObject().apply {
            put("cmd", "set_ui")
            if (lang != null) put("lang", lang.trim().lowercase())
            if (layout != null) put("layout", layout.trim().lowercase())
            if (phoneLang != null) put("phoneLang", phoneLang.trim().lowercase())
            if (noSleep != null) put("noSleep", noSleep)
        }
        return sendConfigCommand(obj)
    }

    suspend fun sendCallState(
        active: Boolean,
        ringing: Boolean = false,
        number: String = "",
        name: String = "",
        timestampSec: Long = System.currentTimeMillis() / 1000L
    ): Boolean {
        val stateName = when {
            ringing -> "ringing"
            active -> "active"
            else -> "idle"
        }
        val obj = JSONObject().apply {
            put("cmd", "call_state")
            put("state", stateName)
            put("active", active)
            put("ringing", ringing)
            if (number.isNotBlank()) put("num", number.trim())
            if (name.isNotBlank()) put("name", name.trim())
            if (timestampSec > 0L) put("ts", timestampSec)
        }
        return sendConfigCommand(obj)
    }

    suspend fun requestEspConfig(): Boolean =
        sendConfigCommand(JSONObject().apply { put("cmd", "get_cfg") })

    suspend fun rebootEsp(): Boolean {
        expectingRebootUntilMs = System.currentTimeMillis() + 12_000L
        val ok = sendConfigCommand(JSONObject().apply { put("cmd", "reboot") })
        if (!ok) expectingRebootUntilMs = 0L
        return ok
    }

    suspend fun triggerEspFactoryReset(): Boolean {
        expectingRebootUntilMs = System.currentTimeMillis() + 12_000L
        val ok = sendConfigCommand(JSONObject().apply { put("cmd", "factory_reset") })
        if (!ok) expectingRebootUntilMs = 0L
        return ok
    }

    @SuppressLint("MissingPermission")
    suspend fun refreshStatusNow(): Boolean {
        val gatt = activeGatt ?: return false
        val service = gatt.getService(BleProtocol.SERVICE_UUID) ?: return false
        val statusChar = service.getCharacteristic(BleProtocol.CHAR_STATUS_UUID)
        if (statusChar != null && hasConnectPermission()) {
            try {
                gatt.readCharacteristic(statusChar)
            } catch (_: Exception) {
            }
        }
        return requestEspConfig()
    }

    private suspend fun writeChunked(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        jsonLine: String
    ): Boolean {
        val payload = (jsonLine.trimEnd('\n') + "\n").toByteArray(Charsets.UTF_8)
        val chunkSize = (currentMtu - 3).coerceIn(20, 480)
        var offset = 0

        while (offset < payload.size) {
            val end = (offset + chunkSize).coerceAtMost(payload.size)
            val chunk = payload.copyOfRange(offset, end)
            val ok = writeCharacteristicAwait(gatt, characteristic, chunk)
            if (!ok) return false
            offset = end
        }
        return true
    }

    suspend fun syncDeviceClock(): Boolean = writeMutex.withLock {
        val gatt = activeGatt ?: return@withLock false
        val service = gatt.getService(BleProtocol.SERVICE_UUID) ?: return@withLock false
        val char = service.getCharacteristic(BleProtocol.CHAR_TIME_UUID) ?: return@withLock false
        if (!hasConnectPermission()) return@withLock false

        val epochBytes = (System.currentTimeMillis() / 1000L).toString().toByteArray(Charsets.UTF_8)
        val ok = writeCharacteristicAwait(gatt, char, epochBytes)
        if (ok) {
            _lastBleLog.value = KlicLinkContainer.currentStrings().bleClockSyncedLog
        }
        ok
    }

    @SuppressLint("MissingPermission")
    private suspend fun enableNotificationsAwait(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic
    ): Boolean = writeMutex.withLock {
        if (!hasConnectPermission()) return@withLock false
        gatt.setCharacteristicNotification(characteristic, true)
        val cccd = characteristic.getDescriptor(BleProtocol.CCCD_UUID) ?: return@withLock false
        val deferred = CompletableDeferred<Boolean>()
        pendingDescriptorDeferred = deferred

        val initiated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(cccd)
        }
        if (!initiated) {
            pendingDescriptorDeferred = null
            return@withLock false
        }
        val res = withTimeoutOrNull(2500) { deferred.await() } ?: false
        pendingDescriptorDeferred = null
        res
    }

    @SuppressLint("MissingPermission")
    private suspend fun writeCharacteristicAwait(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        data: ByteArray
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        pendingWriteDeferred = deferred

        val writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        val initiated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(characteristic, data, writeType) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            characteristic.writeType = writeType
            @Suppress("DEPRECATION")
            characteristic.value = data
            @Suppress("DEPRECATION")
            gatt.writeCharacteristic(characteristic)
        }

        if (!initiated) {
            pendingWriteDeferred = null
            return false
        }

        val result = withTimeoutOrNull(3500) { deferred.await() } ?: false
        pendingWriteDeferred = null
        return result
    }
}
