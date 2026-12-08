package com.example.ble

import com.example.model.EspResetConfig
import com.example.model.EspWifiNetwork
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
    val resetConfig: EspResetConfig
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
            obj?.optString("msg", "WiFi shranjen na ESP32-C3.") ?: "WiFi shranjen na ESP32-C3."
        }
    }

    suspend fun getSettings(host: String): Result<EspRemoteSettingsResult> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = requestText("${normalizeBaseUrl(host)}/api/settings", method = "GET")
            val obj = JSONObject(raw)
            EspRemoteSettingsResult(
                wifiSsid = obj.optString("wifiSsid", ""),
                ip = obj.optString("ip", ""),
                resetConfig = EspResetConfig(
                    pin = obj.optInt("resetPin", 9).coerceIn(0, 21),
                    promptSec = obj.optInt("resetPromptSec", 3).coerceIn(0, 30),
                    holdSec = obj.optInt("resetHoldSec", 5).coerceIn(1, 30)
                )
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
