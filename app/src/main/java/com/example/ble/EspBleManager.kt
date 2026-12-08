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
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.BleProtocol
import com.example.model.DialRequest
import com.example.model.EspResetConfig
import com.example.model.EspStatusInfo
import com.example.model.EspWifiNetwork
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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

    private val _espResetConfig = MutableStateFlow<EspResetConfig?>(null)
    val espResetConfig: StateFlow<EspResetConfig?> = _espResetConfig.asStateFlow()

    private val _espConfigFeedback = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val espConfigFeedback: SharedFlow<String> = _espConfigFeedback.asSharedFlow()

    private val _dialRequests = MutableSharedFlow<DialRequest>(extraBufferCapacity = 8)
    val dialRequests: SharedFlow<DialRequest> = _dialRequests.asSharedFlow()

    private val _lastBleLog = MutableStateFlow("BLE pripravljen")
    val lastBleLog: StateFlow<String> = _lastBleLog.asStateFlow()

    private var activeGatt: BluetoothGatt? = null
    private var currentMtu: Int = 23
    private var scanCallback: ScanCallback? = null
    private val writeMutex = Mutex()
    private var pendingWriteDeferred: CompletableDeferred<Boolean>? = null
    private var pendingDescriptorDeferred: CompletableDeferred<Boolean>? = null
    private val cfgRxBuffer = StringBuilder()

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

    @SuppressLint("MissingPermission")
    fun startScan() {
        if (!isBleSupported()) {
            _connectionState.value = BleConnectionState.Error("Naprava ne podpira Bluetooth Low Energy.")
            return
        }
        if (!isBluetoothEnabled()) {
            _connectionState.value = BleConnectionState.Error("Vklopite Bluetooth na telefonu.")
            return
        }
        if (!hasScanPermission()) {
            _connectionState.value = BleConnectionState.Error("Manjka dovoljenje za iskanje BLE naprav.")
            return
        }

        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: run {
            _connectionState.value = BleConnectionState.Error("BLE skener ni na voljo.")
            return
        }

        stopScan()
        _scannedDevices.value = emptyList()
        _connectionState.value = BleConnectionState.Scanning
        _lastBleLog.value = "Iskanje ESP32-C3 naprav..."

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device ?: return
                val name = try {
                    device.name ?: result.scanRecord?.deviceName ?: "Neznana BLE naprava"
                } catch (_: SecurityException) {
                    result.scanRecord?.deviceName ?: "BLE naprava"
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
                _connectionState.value = BleConnectionState.Error("Napaka BLE iskanja (koda $errorCode).")
                _lastBleLog.value = "BLE skeniranje neuspešno ($errorCode)"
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
                _lastBleLog.value = "Iskanje zaključeno (${_scannedDevices.value.size} naprav)"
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
    fun connect(address: String, displayName: String? = null) {
        if (!hasConnectPermission()) {
            _connectionState.value = BleConnectionState.Error("Manjka dovoljenje BLUETOOTH_CONNECT.")
            return
        }
        val adapter = bluetoothAdapter ?: return
        stopScan()
        disconnect()

        val device: BluetoothDevice = try {
            adapter.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) {
            _connectionState.value = BleConnectionState.Error("Neveljaven MAC naslov: $address")
            return
        }

        val label = displayName ?: try {
            device.name ?: address
        } catch (_: SecurityException) {
            address
        }

        _connectionState.value = BleConnectionState.Connecting(label, address)
        _lastBleLog.value = "Povezovanje z $label ($address)..."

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
        _isEspWifiScanning.value = false
        cfgRxBuffer.clear()
        if (_connectionState.value !is BleConnectionState.Scanning) {
            _connectionState.value = BleConnectionState.Disconnected
        }
    }

    private fun createGattCallback(label: String, address: String): BluetoothGattCallback =
        object : BluetoothGattCallback() {
            @SuppressLint("MissingPermission")
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    _lastBleLog.value = "Povezano, zahtevam MTU 512..."
                    gatt.requestMtu(512)
                } else {
                    try {
                        gatt.close()
                    } catch (_: Exception) {
                    }
                    if (activeGatt == gatt) activeGatt = null
                    _isEspWifiScanning.value = false
                    _connectionState.value = if (status != BluetoothGatt.GATT_SUCCESS && status != 0) {
                        BleConnectionState.Error("BLE povezava prekinjena (status $status)")
                    } else {
                        BleConnectionState.Disconnected
                    }
                    _lastBleLog.value = "Povezava z ESP32 prekinjena ($status)"
                }
            }

            @SuppressLint("MissingPermission")
            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                currentMtu = if (status == BluetoothGatt.GATT_SUCCESS) mtu else 23
                _lastBleLog.value = "MTU=$currentMtu, odkrivam storitve..."
                gatt.discoverServices()
            }

            @SuppressLint("MissingPermission")
            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    _connectionState.value = BleConnectionState.Error("Napaka pri odkrivanju GATT storitev ($status)")
                    return
                }
                val service = gatt.getService(BleProtocol.SERVICE_UUID)
                if (service == null) {
                    _connectionState.value = BleConnectionState.Error("Naprava nima KlicLink GATT storitve.")
                    disconnect()
                    return
                }

                _connectionState.value = BleConnectionState.Connected(
                    deviceName = label,
                    address = address,
                    mtu = currentMtu
                )
                _lastBleLog.value = "KlicLink GATT pripravljen (MTU $currentMtu)"

                scope.launch {
                    val statusChar = service.getCharacteristic(BleProtocol.CHAR_STATUS_UUID)
                    if (statusChar != null) {
                        enableNotificationsAwait(gatt, statusChar)
                    }

                    val configChar = service.getCharacteristic(BleProtocol.CHAR_CONFIG_UUID)
                    if (configChar != null) {
                        enableNotificationsAwait(gatt, configChar)
                    }

                    if (statusChar != null) {
                        delay(150)
                        try {
                            gatt.readCharacteristic(statusChar)
                        } catch (_: Exception) {
                        }
                    }

                    delay(350)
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
            val rstPin = obj.optInt("rstPin", _espResetConfig.value?.pin ?: 9).coerceIn(0, 21)
            val rstPrompt = obj.optInt("rstPrompt", _espResetConfig.value?.promptSec ?: 3).coerceIn(0, 30)
            val rstHold = obj.optInt("rstHold", _espResetConfig.value?.holdSec ?: 5).coerceIn(1, 30)
            _espStatus.value = EspStatusInfo(
                ip = obj.optString("ip", ""),
                dns = obj.optString("dns", "kliclink.local"),
                apMode = obj.optBoolean("ap", false),
                ssid = obj.optString("ssid", ""),
                pendingCount = obj.optInt("pending", 0),
                doneCount = obj.optInt("done", 0),
                resetPin = rstPin,
                resetPromptSec = rstPrompt,
                resetHoldSec = rstHold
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

    private fun processConfigJsonLine(line: String) {
        try {
            val obj = JSONObject(line)
            when (obj.optString("ev")) {
                "wifi" -> {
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
                    _espWifiNetworks.value = nets.distinctBy { it.ssid }.sortedByDescending { it.rssi }
                    _isEspWifiScanning.value = false
                    _lastBleLog.value = "Najdenih ${nets.size} WiFi omrežij"
                }

                "cfg" -> {
                    val pin = obj.optInt("rstPin", 9).coerceIn(0, 21)
                    val prompt = obj.optInt("rstPrompt", 3).coerceIn(0, 30)
                    val hold = obj.optInt("rstHold", 5).coerceIn(1, 30)
                    _espResetConfig.value = EspResetConfig(pin = pin, promptSec = prompt, holdSec = hold)
                    val cur = _espStatus.value
                    if (cur != null) {
                        _espStatus.value = cur.copy(
                            ssid = obj.optString("ssid", cur.ssid),
                            resetPin = pin,
                            resetPromptSec = prompt,
                            resetHoldSec = hold
                        )
                    }
                }

                "ack" -> {
                    val msg = obj.optString("msg", "Nastavitve shranjene na ESP32.")
                    _lastBleLog.value = msg
                    _espConfigFeedback.tryEmit(msg)
                }

                "dial" -> {
                    val num = obj.optString("num", "").trim()
                    val name = obj.optString("name", "").trim()
                    if (num.isNotEmpty()) {
                        _lastBleLog.value = "Klic s spleta: $num"
                        _dialRequests.tryEmit(DialRequest(number = num, callerName = name))
                    }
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

        val ok = writeChunked(gatt, char, jsonLine)
        if (ok) {
            _lastBleLog.value = "Poslano na ESP32 (${jsonLine.length + 1} B)"
        } else {
            _lastBleLog.value = "Napaka pošiljanja BLE paketa"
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
        _isEspWifiScanning.value = true
        val ok = sendConfigCommand(JSONObject().apply { put("cmd", "wifi_scan") })
        if (ok) {
            scope.launch {
                delay(10_000)
                _isEspWifiScanning.value = false
            }
        } else {
            _isEspWifiScanning.value = false
        }
        return ok
    }

    suspend fun saveEspWifi(ssid: String, password: String): Boolean {
        val obj = JSONObject().apply {
            put("cmd", "wifi_set")
            put("ssid", ssid.trim())
            put("pass", password)
        }
        return sendConfigCommand(obj)
    }

    suspend fun saveEspResetConfig(pin: Int, promptSec: Int, holdSec: Int): Boolean {
        val obj = JSONObject().apply {
            put("cmd", "set_reset")
            put("pin", pin.coerceIn(0, 21))
            put("promptSec", promptSec.coerceIn(0, 30))
            put("holdSec", holdSec.coerceIn(1, 30))
        }
        return sendConfigCommand(obj)
    }

    suspend fun requestEspConfig(): Boolean =
        sendConfigCommand(JSONObject().apply { put("cmd", "get_cfg") })

    suspend fun triggerEspFactoryReset(): Boolean =
        sendConfigCommand(JSONObject().apply { put("cmd", "factory_reset") })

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
            _lastBleLog.value = "Ura ESP32-C3 sinhronizirana"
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
