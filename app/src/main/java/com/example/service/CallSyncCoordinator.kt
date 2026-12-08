package com.example.service

import android.content.Context
import com.example.ble.EspBleManager
import com.example.data.AppPreferencesRepository
import com.example.data.CallLogRepository
import com.example.data.AppSettings
import com.example.model.BleConnectionState
import com.example.model.CallDirection
import com.example.model.CallRecord
import com.example.model.SyncStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class CallSyncCoordinator(
    private val appContext: Context,
    private val prefsRepo: AppPreferencesRepository,
    private val callLogRepo: CallLogRepository,
    private val bleManager: EspBleManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private var observerJob: Job? = null
    private var autoReconnectJob: Job? = null
    private var dialListenerJob: Job? = null

    private val _calls = MutableStateFlow<List<CallRecord>>(emptyList())
    val calls: StateFlow<List<CallRecord>> = _calls.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    fun startDialListener() {
        if (dialListenerJob?.isActive == true) return
        dialListenerJob = scope.launch {
            bleManager.dialRequests.collect { req ->
                val res = withContext(Dispatchers.Main) {
                    PhoneDialer.dialNumber(appContext, req.number, req.callerName)
                }
                _syncMessage.value = res.message
            }
        }
    }

    fun startMonitoring() {
        startDialListener()
        if (observerJob?.isActive == true) return
        observerJob = scope.launch {
            refreshCallsFromDevice()
            callLogRepo.observeCallLogChanges().collectLatest {
                delay(1200)
                refreshCallsFromDevice()
                val settings = prefsRepo.settingsFlow.first()
                if (settings.autoSyncEnabled && bleManager.connectionState.value is BleConnectionState.Connected) {
                    syncPendingCalls()
                }
            }
        }

        if (autoReconnectJob?.isActive != true) {
            autoReconnectJob = scope.launch {
                bleManager.connectionState.collectLatest { state ->
                    if (state is BleConnectionState.Connected) {
                        val settings = prefsRepo.settingsFlow.first()
                        if (settings.autoSyncEnabled) {
                            delay(800)
                            syncPendingCalls()
                        }
                    } else if (state is BleConnectionState.Disconnected || state is BleConnectionState.Error) {
                        val settings = prefsRepo.settingsFlow.first()
                        val addr = settings.lastDeviceAddress
                        if (settings.autoReconnectEnabled && !addr.isNullOrBlank() && bleManager.hasConnectPermission() && bleManager.isBluetoothEnabled()) {
                            delay(6000)
                            if (bleManager.connectionState.value is BleConnectionState.Disconnected) {
                                bleManager.connect(addr, settings.lastDeviceName)
                            }
                        }
                    }
                }
            }
        }
    }

    fun onPhoneCallEnded() {
        scope.launch {
            delay(1400)
            refreshCallsFromDevice()
            val settings = prefsRepo.settingsFlow.first()
            if (settings.autoSyncEnabled && bleManager.connectionState.value is BleConnectionState.Connected) {
                syncPendingCalls()
            }
        }
    }

    suspend fun refreshCallsFromDevice() {
        val settings = prefsRepo.settingsFlow.first()
        val fetched = callLogRepo.fetchRecentCalls(limit = 100, syncedIds = settings.syncedCallIds)
        _calls.value = fetched
    }

    suspend fun syncPendingCalls(): Int = syncMutex.withLock {
        if (bleManager.connectionState.value !is BleConnectionState.Connected) {
            _syncMessage.value = "Najprej povežite ESP32-C3 preko BLE."
            return@withLock 0
        }

        _isSyncing.value = true
        val settings = prefsRepo.settingsFlow.first()
        refreshCallsFromDevice()

        val candidates = _calls.value.filter { call ->
            call.syncStatus != SyncStatus.SYNCED && shouldSyncDirection(call.direction, settings)
        }.sortedBy { it.timestampSec }

        if (candidates.isEmpty()) {
            _isSyncing.value = false
            _syncMessage.value = "Vsi klici so že sinhronizirani z ESP32."
            return@withLock 0
        }

        var sentCount = 0
        for (call in candidates) {
            updateCallStatus(call.id, SyncStatus.SENDING)
            val ok = bleManager.sendCallJson(call.toBleJson())
            if (ok) {
                prefsRepo.markCallSynced(call.id, call.timestampSec)
                updateCallStatus(call.id, SyncStatus.SYNCED)
                sentCount++
            } else {
                updateCallStatus(call.id, SyncStatus.FAILED)
                break
            }
            delay(60)
        }

        _isSyncing.value = false
        _syncMessage.value = if (sentCount > 0) {
            "Sinhroniziranih $sentCount klicev na ESP32-C3."
        } else {
            "Prenos na ESP32-C3 ni uspel."
        }
        sentCount
    }

    suspend fun sendSingleCall(call: CallRecord): Boolean = syncMutex.withLock {
        if (bleManager.connectionState.value !is BleConnectionState.Connected) {
            _syncMessage.value = "ESP32-C3 ni povezan."
            return@withLock false
        }
        updateCallStatus(call.id, SyncStatus.SENDING)
        val ok = bleManager.sendCallJson(call.toBleJson())
        if (ok) {
            if (!call.isTestPacket) {
                prefsRepo.markCallSynced(call.id, call.timestampSec)
            }
            updateCallStatus(call.id, SyncStatus.SYNCED)
            _syncMessage.value = "Klic (${call.number}) poslan na ESP32-C3."
        } else {
            updateCallStatus(call.id, SyncStatus.FAILED)
            _syncMessage.value = "Napaka pri pošiljanju klica."
        }
        ok
    }

    suspend fun sendTestPacket(): Boolean {
        val nowSec = System.currentTimeMillis() / 1000L
        val testRecord = CallRecord(
            id = "test_$nowSec",
            number = "+38641123456",
            callerName = "Testni Klicatelj",
            direction = CallDirection.MISSED,
            timestampSec = nowSec,
            durationSec = 0,
            syncStatus = SyncStatus.SENDING,
            isTestPacket = true
        )
        return sendSingleCall(testRecord)
    }

    fun clearMessage() {
        _syncMessage.value = null
    }

    private fun shouldSyncDirection(dir: CallDirection, settings: AppSettings): Boolean =
        when (dir) {
            CallDirection.INCOMING -> settings.syncIncoming
            CallDirection.MISSED -> settings.syncMissed
            CallDirection.OUTGOING -> settings.syncOutgoing
        }

    private fun updateCallStatus(id: String, status: SyncStatus) {
        _calls.value = _calls.value.map { if (it.id == id) it.copy(syncStatus = status) else it }
    }
}
