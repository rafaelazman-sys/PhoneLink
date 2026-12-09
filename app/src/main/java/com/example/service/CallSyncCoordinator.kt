package com.example.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.KlicLinkContainer
import com.example.ble.EspBleManager
import com.example.data.AppPreferencesRepository
import com.example.data.AppSettings
import com.example.data.CallLogRepository
import com.example.model.BleConnectionState
import com.example.model.CallDirection
import com.example.model.CallRecord
import com.example.model.SmsForwardConfig
import com.example.model.SmsForwardLogEntry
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
import kotlinx.coroutines.isActive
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
    private val smsInboxMutex = Mutex()
    private var observerJob: Job? = null
    private var autoReconnectJob: Job? = null
    private var dialListenerJob: Job? = null
    private var hangupListenerJob: Job? = null
    private var smsListenerJob: Job? = null
    private var testSmsListenerJob: Job? = null
    private var autoDoneListenerJob: Job? = null
    private var uiConfigListenerJob: Job? = null
    private var smsPollJob: Job? = null
    private var smsInboxObserver: ContentObserver? = null
    @Volatile
    private var lastSeenInboxSmsId: Long = -1L

    private val _calls = MutableStateFlow<List<CallRecord>>(emptyList())
    val calls: StateFlow<List<CallRecord>> = _calls.asStateFlow()

    private var cachedDeviceCalls: List<CallRecord> = emptyList()
    @Volatile
    private var transientRingingCall: CallRecord? = null
    @Volatile
    private var lastRingSessionNumber: String = ""
    @Volatile
    private var lastRingSessionName: String = ""
    @Volatile
    private var lastRingSessionTs: Long = 0L

    private val _smsLogs = MutableStateFlow<List<SmsForwardLogEntry>>(emptyList())
    val smsLogs: StateFlow<List<SmsForwardLogEntry>> = _smsLogs.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _isCallActive = MutableStateFlow(false)
    val isCallActive: StateFlow<Boolean> = _isCallActive.asStateFlow()

    private val _isCallRinging = MutableStateFlow(false)
    val isCallRinging: StateFlow<Boolean> = _isCallRinging.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    fun startDialListener() {
        if (dialListenerJob?.isActive != true) {
            dialListenerJob = scope.launch {
                bleManager.dialRequests.collect { req ->
                    val res = withContext(Dispatchers.Main) {
                        PhoneDialer.dialNumber(appContext, req.number, req.callerName)
                    }
                    val activeNow = res.placedDirectly || PhoneDialer.isTelecomInCall(appContext)
                    _isCallActive.value = activeNow
                    bleManager.sendCallState(
                        active = activeNow,
                        ringing = false,
                        number = req.number,
                        name = req.callerName
                    )
                    _syncMessage.value = res.message
                }
            }
        }
        if (hangupListenerJob?.isActive != true) {
            hangupListenerJob = scope.launch {
                bleManager.hangupRequests.collect {
                    val res = withContext(Dispatchers.Main) {
                        PhoneDialer.endActiveCall(appContext)
                    }
                    val stillInCall = PhoneDialer.isTelecomInCall(appContext)
                    val activeNow = !res.placedDirectly && stillInCall
                    if (!activeNow) {
                        _isCallRinging.value = false
                        transientRingingCall = null
                        publishMergedCalls()
                    }
                    _isCallActive.value = activeNow
                    bleManager.sendCallState(active = activeNow, ringing = false)
                    _syncMessage.value = res.message
                }
            }
        }
        if (testSmsListenerJob?.isActive != true) {
            testSmsListenerJob = scope.launch {
                bleManager.testSmsRequests.collect { req ->
                    val settings = prefsRepo.settingsFlow.first()
                    val target = SmsForwarder.sanitizePhoneNumber(
                        req.targetNumber.ifBlank { settings.smsForwardNumber }
                    )
                    val cfg = SmsForwardConfig(
                        enabled = true,
                        targetNumber = target,
                        includeSender = req.includeSender ?: settings.smsIncludeSender,
                        keywordFilter = ""
                    )
                    val str = KlicLinkContainer.currentStrings()
                    if (target.isBlank()) {
                        recordSmsForward(
                            sender = "ESP32 Test",
                            target = str.notConfiguredShort,
                            preview = str.testSmsWebMissingNum,
                            success = false,
                            detailMessage = str.testSmsWebMissingShort
                        )
                    } else {
                        val res = withContext(Dispatchers.IO) {
                            SmsForwarder.forwardSms(
                                context = appContext,
                                sender = "+38641000000",
                                body = str.testSmsWebBody,
                                config = cfg,
                                senderNameOverride = "KlicLink ESP32 Test"
                            )
                        }
                        recordSmsForward(
                            sender = "KlicLink ESP32 Test",
                            target = target,
                            preview = str.testSmsWebBody,
                            success = res.forwarded,
                            detailMessage = res.message
                        )
                    }
                }
            }
        }
        if (smsListenerJob?.isActive != true) {
            smsListenerJob = scope.launch {
                bleManager.smsConfigEvents.collect { ev ->
                    if (ev.fromLiveWebEdit || ev.config.targetNumber.isNotBlank() || ev.config.enabled) {
                        prefsRepo.setSmsForwardConfig(
                            enabled = ev.config.enabled,
                            targetNumber = ev.config.targetNumber,
                            includeSender = ev.config.includeSender,
                            keywordFilter = ev.config.keywordFilter
                        )
                        if (ev.fromLiveWebEdit) {
                            val str = KlicLinkContainer.currentStrings()
                            _syncMessage.value = if (ev.config.enabled) {
                                str.syncSmsWebUpdatedOn
                            } else {
                                str.syncSmsWebUpdatedOff
                            }
                        }
                    } else {
                        val local = prefsRepo.settingsFlow.first()
                        if (local.smsForwardEnabled || local.smsForwardNumber.isNotBlank()) {
                            bleManager.saveSmsForwardConfig(
                                SmsForwardConfig(
                                    enabled = local.smsForwardEnabled,
                                    targetNumber = local.smsForwardNumber,
                                    includeSender = local.smsIncludeSender,
                                    keywordFilter = local.smsKeywordFilter
                                ),
                                rebootEsp = false
                            )
                        }
                    }
                }
            }
        }
        if (autoDoneListenerJob?.isActive != true) {
            autoDoneListenerJob = scope.launch {
                bleManager.autoDoneEvents.collect { ev ->
                    if (ev.fromLiveWebEdit) {
                        prefsRepo.setAutoDoneConfig(ev.enabled, ev.thresholdSec)
                    }
                }
            }
        }
        if (uiConfigListenerJob?.isActive != true) {
            uiConfigListenerJob = scope.launch {
                bleManager.uiConfigEvents.collect { ev ->
                    if (ev.fromLiveWebEdit) {
                        ev.lang?.let { prefsRepo.setEspLanguage(it) }
                        ev.phoneLang?.let { pl ->
                            val clean = pl.trim().lowercase()
                            if (clean == "en" || clean == "sl" || clean == "de" || clean == "hr") {
                                com.example.KlicLinkContainer.currentLanguageCode = clean
                                prefsRepo.setAppLanguage(clean)
                            }
                        }
                        ev.layout?.let { prefsRepo.setViewLayout(it) }
                    }
                }
            }
        }
    }

    fun toggleDialOrHangup(number: String, callerName: String) {
        scope.launch {
            val currentlyActive = _isCallActive.value ||
                _isCallRinging.value ||
                PhoneDialer.isTelecomInCall(appContext)
            if (currentlyActive) {
                val res = withContext(Dispatchers.Main) {
                    PhoneDialer.endActiveCall(appContext)
                }
                val stillInCall = PhoneDialer.isTelecomInCall(appContext)
                val activeNow = !res.placedDirectly && stillInCall
                if (!activeNow) {
                    _isCallRinging.value = false
                    transientRingingCall = null
                    publishMergedCalls()
                }
                _isCallActive.value = activeNow
                bleManager.sendCallState(active = activeNow, ringing = false)
                _syncMessage.value = res.message
            } else {
                val res = withContext(Dispatchers.Main) {
                    PhoneDialer.dialNumber(appContext, number, callerName)
                }
                val activeNow = res.placedDirectly || PhoneDialer.isTelecomInCall(appContext)
                _isCallActive.value = activeNow
                bleManager.sendCallState(
                    active = activeNow,
                    ringing = false,
                    number = number,
                    name = callerName
                )
                _syncMessage.value = res.message
            }
        }
    }

    fun startMonitoring() {
        startDialListener()
        ensureSmsInboxObserver()
        if (observerJob?.isActive != true) {
            observerJob = scope.launch {
                runCatching { refreshCallsFromDevice() }
                runCatching {
                    callLogRepo.observeCallLogChanges().collectLatest {
                        delay(1200)
                        refreshCallsFromDevice()
                        val settings = prefsRepo.settingsFlow.first()
                        if (settings.autoSyncEnabled && bleManager.connectionState.value is BleConnectionState.Connected) {
                            syncPendingCalls()
                        }
                    }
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
                        if (settings.autoReconnectEnabled && bleManager.isBluetoothEnabled()) {
                            val addr = settings.lastDeviceAddress
                            if (!addr.isNullOrBlank() && bleManager.hasConnectPermission()) {
                                delay(if (bleManager.isExpectingReboot()) 2400L else 3200L)
                                val cur = bleManager.connectionState.value
                                if (cur is BleConnectionState.Disconnected || cur is BleConnectionState.Error) {
                                    bleManager.connect(addr, settings.lastDeviceName)
                                }
                            } else if (addr.isNullOrBlank() && bleManager.hasScanPermission() && bleManager.hasConnectPermission()) {
                                delay(1200L)
                                if (bleManager.connectionState.value is BleConnectionState.Disconnected) {
                                    bleManager.scanAndAutoConnectFirstKlicLink { foundAddr, foundName ->
                                        scope.launch {
                                            prefsRepo.saveLastDevice(foundAddr, foundName)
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

    private fun ensureSmsInboxObserver() {
        val hasReadSms = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasReadSms) return

        if (smsInboxObserver == null) {
            scope.launch {
                smsInboxMutex.withLock {
                    if (lastSeenInboxSmsId < 0L) {
                        lastSeenInboxSmsId = queryLatestInboxSmsId()
                    }
                }
            }

            val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    scope.launch {
                        delay(450)
                        checkNewInboxSms()
                    }
                }
            }
            // Watch Telephony.Sms.CONTENT_URI (content://sms) because Android notifies
            // incoming rows at content://sms/<id>, which misses content://sms/inbox observers.
            val registered = runCatching {
                appContext.contentResolver.registerContentObserver(
                    Telephony.Sms.CONTENT_URI,
                    true,
                    obs
                )
                true
            }.getOrDefault(false)
            if (registered) {
                smsInboxObserver = obs
            }
        }

        if (smsPollJob?.isActive != true) {
            smsPollJob = scope.launch {
                while (isActive) {
                    delay(3000)
                    val s = runCatching { prefsRepo.settingsFlow.first() }.getOrNull()
                    if (s?.smsForwardEnabled == true) {
                        checkNewInboxSms()
                    }
                }
            }
        }
    }

    private fun queryLatestInboxSmsId(): Long {
        return runCatching {
            appContext.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms._ID),
                null,
                null,
                "${Telephony.Sms._ID} DESC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }

    private suspend fun checkNewInboxSms() = smsInboxMutex.withLock {
        val hasReadSms = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasReadSms) return@withLock

        val baseline = if (lastSeenInboxSmsId < 0L) {
            queryLatestInboxSmsId().also { lastSeenInboxSmsId = it }
        } else {
            lastSeenInboxSmsId
        }

        val fresh = mutableListOf<Triple<Long, String, String>>()
        val cutoffMs = System.currentTimeMillis() - 90_000L
        runCatching {
            appContext.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(
                    Telephony.Sms._ID,
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.BODY,
                    Telephony.Sms.DATE
                ),
                "${Telephony.Sms._ID} > ?",
                arrayOf(baseline.toString()),
                "${Telephony.Sms._ID} ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(Telephony.Sms._ID)
                val addrCol = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                val bodyCol = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
                val dateCol = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    if (id > lastSeenInboxSmsId) lastSeenInboxSmsId = id
                    val dateMs = cursor.getLong(dateCol)
                    if (dateMs >= cutoffMs) {
                        val sender = cursor.getString(addrCol).orEmpty()
                        val body = cursor.getString(bodyCol).orEmpty()
                        if (body.isNotEmpty()) {
                            fresh.add(Triple(id, sender, body))
                        }
                    }
                }
            }
        }

        if (fresh.isEmpty()) return@withLock

        val settings = prefsRepo.settingsFlow.first()
        val config = SmsForwardConfig(
            enabled = settings.smsForwardEnabled,
            targetNumber = settings.smsForwardNumber,
            includeSender = settings.smsIncludeSender,
            keywordFilter = settings.smsKeywordFilter
        )

        for ((_, sender, body) in fresh) {
            if (SmsForwarder.shouldForward(sender, body, config) &&
                SmsForwarder.tryClaimIncomingSms(sender, body)
            ) {
                val res = SmsForwarder.forwardSms(appContext, sender, body, config)
                if (!res.forwarded) {
                    SmsForwarder.releaseIncomingSmsClaim(sender, body)
                }
                recordSmsForward(
                    sender = res.resolvedSender.ifBlank { sender },
                    target = SmsForwarder.sanitizePhoneNumber(config.targetNumber),
                    preview = body,
                    success = res.forwarded,
                    detailMessage = res.message
                )
            }
        }
    }

    fun onPhoneCallStateChanged(stateStr: String, incomingNumber: String? = null) {
        when (stateStr) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                _isCallRinging.value = true
                _isCallActive.value = false
                val nowSec = System.currentTimeMillis() / 1000L
                if (lastRingSessionTs == 0L || (nowSec - lastRingSessionTs) > 90L) {
                    lastRingSessionTs = nowSec
                    lastRingSessionNumber = ""
                    lastRingSessionName = ""
                }
                val rawNum = incomingNumber?.trim().orEmpty()
                if (rawNum.isNotEmpty()) {
                    lastRingSessionNumber = rawNum
                }
                val effectiveNum = lastRingSessionNumber
                val ringTs = lastRingSessionTs

                scope.launch {
                    val str = KlicLinkContainer.currentStrings()
                    val displayNum = effectiveNum.ifBlank { str.hiddenNumber }
                    val resolvedName = if (effectiveNum.isNotBlank()) {
                        callLogRepo.resolveCallerName(effectiveNum).also { lastRingSessionName = it }
                    } else {
                        lastRingSessionName.ifBlank { str.unknownCaller }
                    }
                    transientRingingCall = CallRecord(
                        id = "ring_${displayNum}_$ringTs",
                        number = displayNum,
                        callerName = resolvedName,
                        direction = CallDirection.INCOMING,
                        timestampSec = ringTs,
                        durationSec = 0,
                        syncStatus = if (bleManager.connectionState.value is BleConnectionState.Connected) {
                            SyncStatus.SYNCED
                        } else {
                            SyncStatus.PENDING
                        },
                        isRinging = true
                    )
                    publishMergedCalls()
                    bleManager.sendCallState(
                        active = false,
                        ringing = true,
                        number = effectiveNum,
                        name = resolvedName,
                        timestampSec = ringTs
                    )
                }
            }

            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                _isCallRinging.value = false
                _isCallActive.value = true
                transientRingingCall = null
                publishMergedCalls()
                val num = lastRingSessionNumber
                val name = lastRingSessionName
                scope.launch {
                    bleManager.sendCallState(
                        active = true,
                        ringing = false,
                        number = num,
                        name = name,
                        timestampSec = System.currentTimeMillis() / 1000L
                    )
                }
            }

            TelephonyManager.EXTRA_STATE_IDLE -> {
                _isCallRinging.value = false
                _isCallActive.value = false
                transientRingingCall = null
                lastRingSessionTs = 0L
                lastRingSessionNumber = ""
                lastRingSessionName = ""
                publishMergedCalls()
                scope.launch {
                    bleManager.sendCallState(active = false, ringing = false)
                }
                onPhoneCallEnded()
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
        cachedDeviceCalls = callLogRepo.fetchRecentCalls(limit = 100, syncedIds = settings.syncedCallIds)
        publishMergedCalls()
    }

    private fun publishMergedCalls() {
        val ring = transientRingingCall
        _calls.value = if (ring != null) {
            listOf(ring) + cachedDeviceCalls
        } else {
            cachedDeviceCalls
        }
    }

    suspend fun syncPendingCalls(): Int = syncMutex.withLock {
        val str = KlicLinkContainer.currentStrings()
        if (bleManager.connectionState.value !is BleConnectionState.Connected) {
            _syncMessage.value = str.syncConnectEspFirst
            return@withLock 0
        }

        _isSyncing.value = true
        val settings = prefsRepo.settingsFlow.first()
        refreshCallsFromDevice()

        val candidates = cachedDeviceCalls.filter { call ->
            !call.isRinging &&
                call.syncStatus != SyncStatus.SYNCED &&
                shouldSyncDirection(call.direction, settings)
        }.sortedBy { it.timestampSec }

        if (candidates.isEmpty()) {
            _isSyncing.value = false
            _syncMessage.value = str.syncAllSynced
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
        val endStr = KlicLinkContainer.currentStrings()
        _syncMessage.value = if (sentCount > 0) {
            endStr.syncSyncedCount.format(sentCount)
        } else {
            endStr.syncTransferFailed
        }
        sentCount
    }

    suspend fun sendSingleCall(call: CallRecord): Boolean = syncMutex.withLock {
        val str = KlicLinkContainer.currentStrings()
        if (bleManager.connectionState.value !is BleConnectionState.Connected) {
            _syncMessage.value = str.syncEspNotConnected
            return@withLock false
        }
        updateCallStatus(call.id, SyncStatus.SENDING)
        val ok = bleManager.sendCallJson(call.toBleJson())
        if (ok) {
            if (!call.isTestPacket) {
                prefsRepo.markCallSynced(call.id, call.timestampSec)
            }
            updateCallStatus(call.id, SyncStatus.SYNCED)
            _syncMessage.value = str.syncSingleCallSent.format(call.number)
        } else {
            updateCallStatus(call.id, SyncStatus.FAILED)
            _syncMessage.value = str.syncSingleCallError
        }
        ok
    }

    suspend fun sendTestPacket(): Boolean {
        val nowSec = System.currentTimeMillis() / 1000L
        val testRecord = CallRecord(
            id = "test_$nowSec",
            number = "+38641123456",
            callerName = KlicLinkContainer.currentStrings().testCallerName,
            direction = CallDirection.MISSED,
            timestampSec = nowSec,
            durationSec = 0,
            syncStatus = SyncStatus.SENDING,
            isTestPacket = true
        )
        return sendSingleCall(testRecord)
    }

    suspend fun recordSmsForward(
        sender: String,
        target: String,
        preview: String,
        success: Boolean,
        detailMessage: String
    ) {
        val entry = SmsForwardLogEntry(
            sender = sender,
            target = target,
            preview = preview.replace("\r", " ").replace("\n", " ").trim().take(120),
            timestampSec = System.currentTimeMillis() / 1000L,
            success = success
        )
        _smsLogs.value = (listOf(entry) + _smsLogs.value).take(25)
        _syncMessage.value = detailMessage
        if (bleManager.hasConfigCharacteristic()) {
            bleManager.sendSmsLog(entry)
        }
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
        cachedDeviceCalls = cachedDeviceCalls.map { if (it.id == id) it.copy(syncStatus = status) else it }
        publishMergedCalls()
    }
}
