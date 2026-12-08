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
import com.example.model.EspStatusInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

    private val _lastBleLog = MutableStateFlow("BLE pripravljen")
    val lastBleLog: StateFlow<String> = _lastBleLog.asStateFlow()

    private var activeGatt: BluetoothGatt? = null
    private var currentMtu: Int = 23
    private var scanCallback: ScanCallback? = null
    private val writeMutex = Mutex()
    private var pendingWriteDeferred: CompletableDeferred<Boolean>? = null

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

                // Enable notifications on Status characteristic and read initial WiFi IP
                val statusChar = service.getCharacteristic(BleProtocol.CHAR_STATUS_UUID)
                if (statusChar != null) {
                    gatt.setCharacteristicNotification(statusChar, true)
                    val cccd = statusChar.getDescriptor(BleProtocol.CCCD_UUID)
                    if (cccd != null) {
                        writeDescriptorCompat(gatt, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    }
                    scope.launch {
                        delay(300)
                        try {
                            gatt.readCharacteristic(statusChar)
                        } catch (_: Exception) {
                        }
                    }
                }

                // Sync phone clock to ESP32-C3 automatically on connect
                scope.launch {
                    delay(500)
                    syncDeviceClock()
                }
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
                if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == BleProtocol.CHAR_STATUS_UUID) {
                    parseStatusBytes(characteristic.value)
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == BleProtocol.CHAR_STATUS_UUID) {
                    parseStatusBytes(value)
                }
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic
            ) {
                if (characteristic.uuid == BleProtocol.CHAR_STATUS_UUID) {
                    parseStatusBytes(characteristic.value)
                }
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray
            ) {
                if (characteristic.uuid == BleProtocol.CHAR_STATUS_UUID) {
                    parseStatusBytes(value)
                }
            }
        }

    private fun parseStatusBytes(bytes: ByteArray?) {
        if (bytes == null || bytes.isEmpty()) return
        val raw = bytes.toString(Charsets.UTF_8)
        try {
            val obj = JSONObject(raw)
            _espStatus.value = EspStatusInfo(
                ip = obj.optString("ip", ""),
                dns = obj.optString("dns", "kliclink.local"),
                apMode = obj.optBoolean("ap", false),
                ssid = obj.optString("ssid", ""),
                pendingCount = obj.optInt("pending", 0),
                doneCount = obj.optInt("done", 0)
            )
        } catch (_: Exception) {
        }
    }

    suspend fun sendCallJson(jsonLine: String): Boolean = writeMutex.withLock {
        val gatt = activeGatt ?: return@withLock false
        val service = gatt.getService(BleProtocol.SERVICE_UUID) ?: return@withLock false
        val char = service.getCharacteristic(BleProtocol.CHAR_CALL_UUID) ?: return@withLock false
        if (!hasConnectPermission()) return@withLock false

        val payload = (jsonLine.trimEnd('\n') + "\n").toByteArray(Charsets.UTF_8)
        val chunkSize = (currentMtu - 3).coerceIn(20, 480)
        var offset = 0

        while (offset < payload.size) {
            val end = (offset + chunkSize).coerceAtMost(payload.size)
            val chunk = payload.copyOfRange(offset, end)
            val ok = writeCharacteristicAwait(gatt, char, chunk)
            if (!ok) {
                _lastBleLog.value = "Napaka pošiljanja BLE paketa"
                return@withLock false
            }
            offset = end
        }
        _lastBleLog.value = "Poslano na ESP32 (${payload.size} B)"
        true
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

    @SuppressLint("MissingPermission")
    private fun writeDescriptorCompat(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(descriptor, value)
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = value
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(descriptor)
        }
    }
}
