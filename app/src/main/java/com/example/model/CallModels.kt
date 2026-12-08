package com.example.model

import org.json.JSONObject
import java.util.UUID

enum class CallDirection(val wireValue: String, val labelSl: String) {
    INCOMING("incoming", "Prejet"),
    MISSED("missed", "Zgrešen"),
    OUTGOING("outgoing", "Narejen")
}

enum class SyncStatus(val labelSl: String) {
    PENDING("Čaka na prenos"),
    SENDING("Pošiljanje..."),
    SYNCED("Poslano na ESP32"),
    FAILED("Napaka prenosa")
}

data class CallRecord(
    val id: String,
    val number: String,
    val callerName: String,
    val direction: CallDirection,
    val timestampSec: Long,
    val durationSec: Int,
    val syncStatus: SyncStatus = SyncStatus.PENDING,
    val isTestPacket: Boolean = false
) {
    fun toBleJson(): String {
        val obj = JSONObject()
        obj.put("id", id)
        obj.put("num", number)
        obj.put("name", callerName.ifBlank { "Neznan" })
        obj.put("type", direction.wireValue)
        obj.put("ts", timestampSec)
        obj.put("dur", durationSec)
        return obj.toString()
    }
}

data class BleDeviceItem(
    val name: String,
    val address: String,
    val rssi: Int,
    val isKlicLinkDevice: Boolean
)

sealed interface BleConnectionState {
    data object Disconnected : BleConnectionState
    data object Scanning : BleConnectionState
    data class Connecting(val deviceName: String, val address: String) : BleConnectionState
    data class Connected(
        val deviceName: String,
        val address: String,
        val mtu: Int,
        val rssi: Int? = null
    ) : BleConnectionState
    data class Error(val message: String) : BleConnectionState
}

data class EspStatusInfo(
    val ip: String = "",
    val dns: String = "",
    val apMode: Boolean = false,
    val ssid: String = "",
    val pendingCount: Int = 0,
    val doneCount: Int = 0,
    val resetPin: Int = 9,
    val resetPromptSec: Int = 3,
    val resetHoldSec: Int = 5
)

data class EspWifiNetwork(
    val ssid: String,
    val rssi: Int,
    val encrypted: Boolean
)

data class EspResetConfig(
    val pin: Int = 9,
    val promptSec: Int = 3,
    val holdSec: Int = 5
)

data class DialRequest(
    val number: String,
    val callerName: String = ""
)

object BleProtocol {
    val SERVICE_UUID: UUID = UUID.fromString("4fafc201-1fb5-459e-8fcc-c5c9c331914b")
    val CHAR_CALL_UUID: UUID = UUID.fromString("beb5483e-36e1-4688-b7f5-ea07361b26a8")
    val CHAR_STATUS_UUID: UUID = UUID.fromString("beb5483f-36e1-4688-b7f5-ea07361b26a8")
    val CHAR_TIME_UUID: UUID = UUID.fromString("beb54840-36e1-4688-b7f5-ea07361b26a8")
    val CHAR_CONFIG_UUID: UUID = UUID.fromString("beb54841-36e1-4688-b7f5-ea07361b26a8")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
}
