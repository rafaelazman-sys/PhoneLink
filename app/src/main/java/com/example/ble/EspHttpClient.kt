package com.example.ble

import com.example.KlicLinkContainer
import com.example.model.EspDeviceConfig
import com.example.model.EspResetConfig
import com.example.model.EspStatusInfo
import com.example.model.EspWifiNetwork
import com.example.model.SmsForwardConfig
import com.example.model.SmsForwardLogEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class EspRemoteSettingsResult(
    val wifiSsid: String,
    val ip: String,
    val resetConfig: EspResetConfig,
    val smsConfig: SmsForwardConfig,
    val deviceConfig: EspDeviceConfig,
    val statusInfo: EspStatusInfo
)

object EspHttpClient {

    private fun normalizeBaseUrl(hostOrUrl: String): String {
        val clean = hostOrUrl.trim().trimEnd('/')
        return if (clean.startsWith("http://") || clean.startsWith("https://")) {
            clean
        } else {
            "http://$clean"
        }
    }

    suspend fun scanWifi(host: String): Result<List<EspWifiNetwork>> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = requestText("${normalizeBaseUrl(host)}/api/wifi/scan", method = "GET")
            val arr = JSONArray(raw)
            val list = ArrayList<EspWifiNetwork>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val ssid = obj.optString("ssid", "").trim()
                if (ssid.isNotEmpty()) {
                    list.add(
                        EspWifiNetwork(
                            ssid = ssid,
                            rssi = obj.optInt("rssi", -99),
                            encrypted = obj.optBoolean("enc", true)
                        )
                    )
                }
            }
            list.distinctBy { it.ssid }.sortedByDescending { it.rssi }
        }
    }

    suspend fun saveWifi(host: String, ssid: String, password: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("ssid", ssid)
                put("pass", password)
            }.toString()
            val raw = requestText("${normalizeBaseUrl(host)}/api/wifi/save", method = "POST", jsonBody = body)
            val obj = runCatching { JSONObject(raw) }.getOrNull()
            val fallback = KlicLinkContainer.currentStrings().wifiSavedFallback
            obj?.optString("msg", fallback)?.ifBlank { fallback } ?: fallback
        }
    }

    suspend fun getSettings(host: String): Result<EspRemoteSettingsResult> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = requestText("${normalizeBaseUrl(host)}/api/settings", method = "GET")
            val obj = JSONObject(raw)
            val resetCfg = EspResetConfig(
                pin = obj.optInt("resetPin", 9).coerceIn(0, 21),
                promptSec = obj.optInt("resetPromptSec", 3).coerceIn(0, 30),
                holdSec = obj.optInt("resetHoldSec", 5).coerceIn(1, 30)
            )
            val smsCfg = SmsForwardConfig(
                enabled = obj.optBoolean("smsFwdEnabled", false),
                targetNumber = obj.optString("smsFwdNum", "").trim(),
                includeSender = obj.optBoolean("smsIncludeSender", true),
                keywordFilter = obj.optString("smsFilter", "").trim()
            )
            val devCfg = EspDeviceConfig(
                deviceName = obj.optString("deviceName", "KlicLink-ESP32C3"),
                hostname = obj.optString("hostname", "kliclink"),
                tzPosix = obj.optString("tzPosix", "CET-1CEST,M3.5.0,M10.5.0/3"),
                oledMode = obj.optString("oledMode", "72x40"),
                ledPin = obj.optInt("ledPin", 8).coerceIn(-1, 21),
                ledActiveLow = obj.optBoolean("ledActiveLow", true),
                ledHeartbeatSec = obj.optInt("ledHeartbeatSec", 15).coerceIn(1, 120),
                noSleep = obj.optBoolean("noSleep", true)
            )
            val ip = obj.optString("ip", "")
            val wifiSsid = obj.optString("wifiSsid", "")
            val ap = obj.optBoolean("ap", false)
            val statusInfo = EspStatusInfo(
                ip = ip,
                dns = obj.optString("dns", "${devCfg.hostname}.local"),
                apMode = ap,
                wifiConnected = obj.optBoolean("wifiOk", !ap && ip.isNotBlank() && ip != "0.0.0.0"),
                bleConnected = obj.optBoolean("bleOk", false),
                wifiRssi = obj.optInt("rssi", 0),
                ssid = if (ap) "KlicLink-Setup" else wifiSsid,
                uptimeSec = obj.optLong("up", 0L),
                espTime = obj.optString("espTime", ""),
                dstLabel = obj.optString("dstLabel", ""),
                spiffsUsedPct = obj.optInt("spiffsPct", 0),
                smsEnabled = smsCfg.enabled,
                smsTarget = smsCfg.targetNumber,
                pendingCount = obj.optInt("pending", 0),
                doneCount = obj.optInt("done", 0),
                resetPin = resetCfg.pin,
                resetPromptSec = resetCfg.promptSec,
                resetHoldSec = resetCfg.holdSec,
                lastStatusNote = obj.optString("statusNote", ""),
                deviceName = devCfg.deviceName,
                hostname = devCfg.hostname,
                tzPosix = devCfg.tzPosix,
                oledMode = devCfg.oledMode,
                autoDoneEnabled = obj.optBoolean("autoDoneEnabled", true),
                autoDoneSec = obj.optInt("autoDoneSec", 120).coerceIn(1, 300),
                lang = obj.optString("lang", "en").ifBlank { "en" },
                layout = obj.optString("layout", "portrait").ifBlank { "portrait" },
                ringing = obj.optBoolean("ringing", false),
                ringNumber = obj.optString("ringNum", ""),
                ringName = obj.optString("ringName", ""),
                usbConnected = obj.optBoolean("usbOk", false),
                ledPin = devCfg.ledPin,
                ledActiveLow = devCfg.ledActiveLow,
                ledHeartbeatSec = devCfg.ledHeartbeatSec,
                noSleep = devCfg.noSleep
            )
            EspRemoteSettingsResult(
                wifiSsid = wifiSsid,
                ip = ip,
                resetConfig = resetCfg,
                smsConfig = smsCfg,
                deviceConfig = devCfg,
                statusInfo = statusInfo
            )
        }
    }

    suspend fun saveResetSettings(
        host: String,
        pin: Int,
        promptSec: Int,
        holdSec: Int
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("resetPin", pin.coerceIn(0, 21))
                put("resetPromptSec", promptSec.coerceIn(0, 30))
                put("resetHoldSec", holdSec.coerceIn(1, 30))
            }.toString()
            requestText("${normalizeBaseUrl(host)}/api/settings", method = "POST", jsonBody = body)
            Unit
        }
    }

    suspend fun saveDeviceSettings(
        host: String,
        config: EspDeviceConfig
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("deviceName", config.deviceName.trim())
                put("hostname", config.hostname.trim().lowercase().replace(" ", "-"))
                put("tzPosix", config.tzPosix.trim())
                put("oledMode", config.oledMode)
                put("ledPin", config.ledPin.coerceIn(-1, 21))
                put("ledActiveLow", config.ledActiveLow)
                put("ledHeartbeatSec", config.ledHeartbeatSec.coerceIn(1, 120))
                put("noSleep", config.noSleep)
            }.toString()
            requestText("${normalizeBaseUrl(host)}/api/settings", method = "POST", jsonBody = body)
            Unit
        }
    }

    suspend fun saveHardwareSettings(
        host: String,
        ledPin: Int,
        ledActiveLow: Boolean,
        ledHeartbeatSec: Int,
        noSleep: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("ledPin", ledPin.coerceIn(-1, 21))
                put("ledActiveLow", ledActiveLow)
                put("ledHeartbeatSec", ledHeartbeatSec.coerceIn(1, 120))
                put("noSleep", noSleep)
            }.toString()
            requestText("${normalizeBaseUrl(host)}/api/settings", method = "POST", jsonBody = body)
            Unit
        }
    }

    suspend fun saveSmsSettings(
        host: String,
        config: SmsForwardConfig
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("smsFwdEnabled", config.enabled)
                put("smsFwdNum", config.targetNumber.trim())
                put("smsIncludeSender", config.includeSender)
                put("smsFilter", config.keywordFilter.trim())
            }.toString()
            requestText("${normalizeBaseUrl(host)}/api/settings", method = "POST", jsonBody = body)
            Unit
        }
    }

    suspend fun getSmsLogs(host: String): Result<List<SmsForwardLogEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = requestText("${normalizeBaseUrl(host)}/api/sms_logs", method = "GET")
            val arr = JSONArray(raw)
            val list = ArrayList<SmsForwardLogEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    SmsForwardLogEntry(
                        sender = obj.optString("sender", ""),
                        target = obj.optString("target", ""),
                        preview = obj.optString("preview", ""),
                        timestampSec = obj.optLong("ts", 0L),
                        success = obj.optBoolean("ok", true)
                    )
                )
            }
            list
        }
    }

    suspend fun saveAutoDoneSettings(
        host: String,
        enabled: Boolean,
        thresholdSec: Int
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("autoDoneEnabled", enabled)
                put("autoDoneSec", thresholdSec.coerceIn(1, 300))
            }.toString()
            requestText("${normalizeBaseUrl(host)}/api/settings", method = "POST", jsonBody = body)
            Unit
        }
    }

    suspend fun saveUiPreferences(
        host: String,
        lang: String? = null,
        layout: String? = null,
        phoneLang: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                if (lang != null) put("lang", lang.trim().lowercase())
                if (layout != null) put("layout", layout.trim().lowercase())
                if (phoneLang != null) put("phoneLang", phoneLang.trim().lowercase())
            }.toString()
            requestText("${normalizeBaseUrl(host)}/api/settings", method = "POST", jsonBody = body)
            Unit
        }
    }

    suspend fun factoryReset(host: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            requestText("${normalizeBaseUrl(host)}/api/factory_reset", method = "POST", jsonBody = "{}")
            Unit
        }
    }

    private fun requestText(
        urlStr: String,
        method: String,
        jsonBody: String? = null
    ): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 4500
            readTimeout = 7000
            setRequestProperty("Accept", "application/json")
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (jsonBody != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(jsonBody)
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val response = stream?.let { s ->
                BufferedReader(InputStreamReader(s, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code: $response")
            }
            return response
        } finally {
            conn.disconnect()
        }
    }
}
