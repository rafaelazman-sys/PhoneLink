package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "kliclink_prefs")

data class AppSettings(
    val lastDeviceAddress: String? = null,
    val lastDeviceName: String? = null,
    val lastSyncedTimestampSec: Long = 0L,
    val syncedCallIds: Set<String> = emptySet(),
    val autoSyncEnabled: Boolean = true,
    val autoReconnectEnabled: Boolean = true,
    val backgroundServiceEnabled: Boolean = true,
    val syncIncoming: Boolean = true,
    val syncMissed: Boolean = true,
    val syncOutgoing: Boolean = true,
    val manualEspIp: String = "",
    val espResetPin: Int = 9,
    val espResetPromptSec: Int = 3,
    val espResetHoldSec: Int = 5,
    val smsForwardEnabled: Boolean = false,
    val smsForwardNumber: String = "",
    val smsIncludeSender: Boolean = true,
    val smsKeywordFilter: String = "",
    val autoDoneEnabled: Boolean = true,
    val autoDoneSec: Int = 120,
    val appLanguage: String = "en",
    val espLanguage: String = "en",
    val viewLayout: String = "portrait",
    val keepAwakeEnabled: Boolean = true
)

class AppPreferencesRepository(private val context: Context) {

    private object Keys {
        val LAST_DEVICE_ADDRESS = stringPreferencesKey("last_device_address")
        val LAST_DEVICE_NAME = stringPreferencesKey("last_device_name")
        val LAST_SYNCED_TS = longPreferencesKey("last_synced_ts")
        val SYNCED_IDS = stringSetPreferencesKey("synced_call_ids")
        val AUTO_SYNC = booleanPreferencesKey("auto_sync")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect")
        val BG_SERVICE = booleanPreferencesKey("bg_service")
        val SYNC_INCOMING = booleanPreferencesKey("sync_incoming")
        val SYNC_MISSED = booleanPreferencesKey("sync_missed")
        val SYNC_OUTGOING = booleanPreferencesKey("sync_outgoing")
        val MANUAL_ESP_IP = stringPreferencesKey("manual_esp_ip")
        val ESP_RESET_PIN = intPreferencesKey("esp_reset_pin")
        val ESP_RESET_PROMPT_SEC = intPreferencesKey("esp_reset_prompt_sec")
        val ESP_RESET_HOLD_SEC = intPreferencesKey("esp_reset_hold_sec")
        val SMS_FWD_ENABLED = booleanPreferencesKey("sms_fwd_enabled")
        val SMS_FWD_NUMBER = stringPreferencesKey("sms_fwd_number")
        val SMS_INCLUDE_SENDER = booleanPreferencesKey("sms_include_sender")
        val SMS_KEYWORD_FILTER = stringPreferencesKey("sms_keyword_filter")
        val AUTO_DONE_ENABLED = booleanPreferencesKey("auto_done_enabled")
        val AUTO_DONE_SEC = intPreferencesKey("auto_done_sec")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val ESP_LANGUAGE = stringPreferencesKey("esp_language")
        val VIEW_LAYOUT = stringPreferencesKey("view_layout")
        val KEEP_AWAKE = booleanPreferencesKey("keep_awake")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            lastDeviceAddress = prefs[Keys.LAST_DEVICE_ADDRESS],
            lastDeviceName = prefs[Keys.LAST_DEVICE_NAME],
            lastSyncedTimestampSec = prefs[Keys.LAST_SYNCED_TS] ?: 0L,
            syncedCallIds = prefs[Keys.SYNCED_IDS] ?: emptySet(),
            autoSyncEnabled = prefs[Keys.AUTO_SYNC] ?: true,
            autoReconnectEnabled = prefs[Keys.AUTO_RECONNECT] ?: true,
            backgroundServiceEnabled = prefs[Keys.BG_SERVICE] ?: true,
            syncIncoming = prefs[Keys.SYNC_INCOMING] ?: true,
            syncMissed = prefs[Keys.SYNC_MISSED] ?: true,
            syncOutgoing = prefs[Keys.SYNC_OUTGOING] ?: true,
            manualEspIp = prefs[Keys.MANUAL_ESP_IP] ?: "",
            espResetPin = (prefs[Keys.ESP_RESET_PIN] ?: 9).coerceIn(0, 21),
            espResetPromptSec = (prefs[Keys.ESP_RESET_PROMPT_SEC] ?: 3).coerceIn(0, 30),
            espResetHoldSec = (prefs[Keys.ESP_RESET_HOLD_SEC] ?: 5).coerceIn(1, 30),
            smsForwardEnabled = prefs[Keys.SMS_FWD_ENABLED] ?: false,
            smsForwardNumber = prefs[Keys.SMS_FWD_NUMBER] ?: "",
            smsIncludeSender = prefs[Keys.SMS_INCLUDE_SENDER] ?: true,
            smsKeywordFilter = prefs[Keys.SMS_KEYWORD_FILTER] ?: "",
            autoDoneEnabled = prefs[Keys.AUTO_DONE_ENABLED] ?: true,
            autoDoneSec = (prefs[Keys.AUTO_DONE_SEC] ?: 120).coerceIn(1, 300),
            appLanguage = prefs[Keys.APP_LANGUAGE] ?: "en",
            espLanguage = prefs[Keys.ESP_LANGUAGE] ?: "en",
            viewLayout = prefs[Keys.VIEW_LAYOUT] ?: "portrait",
            keepAwakeEnabled = prefs[Keys.KEEP_AWAKE] ?: true
        )
    }

    suspend fun saveLastDevice(address: String, name: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_DEVICE_ADDRESS] = address
            prefs[Keys.LAST_DEVICE_NAME] = name
        }
    }

    suspend fun markCallSynced(callId: String, timestampSec: Long) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.SYNCED_IDS]?.toMutableList() ?: mutableListOf()
            if (!current.contains(callId)) {
                current.add(callId)
                if (current.size > 250) {
                    current.removeAt(0)
                }
            }
            prefs[Keys.SYNCED_IDS] = current.toSet()
            val prevTs = prefs[Keys.LAST_SYNCED_TS] ?: 0L
            if (timestampSec > prevTs) {
                prefs[Keys.LAST_SYNCED_TS] = timestampSec
            }
        }
    }

    suspend fun setAutoSync(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SYNC] = enabled }
    }

    suspend fun setAutoReconnect(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_RECONNECT] = enabled }
    }

    suspend fun setBackgroundService(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BG_SERVICE] = enabled }
    }

    suspend fun setDirectionFilters(incoming: Boolean, missed: Boolean, outgoing: Boolean) {
        context.dataStore.edit {
            it[Keys.SYNC_INCOMING] = incoming
            it[Keys.SYNC_MISSED] = missed
            it[Keys.SYNC_OUTGOING] = outgoing
        }
    }

    suspend fun setManualEspIp(ip: String) {
        context.dataStore.edit { it[Keys.MANUAL_ESP_IP] = ip.trim() }
    }

    suspend fun setEspResetConfig(pin: Int, promptSec: Int, holdSec: Int) {
        context.dataStore.edit {
            it[Keys.ESP_RESET_PIN] = pin.coerceIn(0, 21)
            it[Keys.ESP_RESET_PROMPT_SEC] = promptSec.coerceIn(0, 30)
            it[Keys.ESP_RESET_HOLD_SEC] = holdSec.coerceIn(1, 30)
        }
    }

    suspend fun setSmsForwardConfig(
        enabled: Boolean,
        targetNumber: String,
        includeSender: Boolean,
        keywordFilter: String
    ) {
        context.dataStore.edit {
            it[Keys.SMS_FWD_ENABLED] = enabled
            it[Keys.SMS_FWD_NUMBER] = targetNumber.trim()
            it[Keys.SMS_INCLUDE_SENDER] = includeSender
            it[Keys.SMS_KEYWORD_FILTER] = keywordFilter.trim()
        }
    }

    suspend fun setAutoDoneConfig(enabled: Boolean, thresholdSec: Int) {
        context.dataStore.edit {
            it[Keys.AUTO_DONE_ENABLED] = enabled
            it[Keys.AUTO_DONE_SEC] = thresholdSec.coerceIn(1, 300)
        }
    }

    suspend fun setAppLanguage(langCode: String) {
        context.dataStore.edit { it[Keys.APP_LANGUAGE] = langCode.trim().lowercase() }
    }

    suspend fun setEspLanguage(langCode: String) {
        context.dataStore.edit { it[Keys.ESP_LANGUAGE] = langCode.trim().lowercase() }
    }

    suspend fun setViewLayout(layoutCode: String) {
        context.dataStore.edit { it[Keys.VIEW_LAYOUT] = layoutCode.trim().lowercase() }
    }

    suspend fun setKeepAwakeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.KEEP_AWAKE] = enabled }
    }
}
