package com.example

import android.content.Context
import com.example.ble.EspBleManager
import com.example.data.AppPreferencesRepository
import com.example.data.CallLogRepository
import com.example.service.CallSyncCoordinator
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.AppStringsCatalog

object KlicLinkContainer {
    @Volatile
    private var initialized = false

    @Volatile
    var currentLanguageCode: String = "en"

    fun currentStrings(): AppStrings = AppStringsCatalog.forCode(currentLanguageCode)

    lateinit var prefsRepo: AppPreferencesRepository
        private set
    lateinit var callLogRepo: CallLogRepository
        private set
    lateinit var bleManager: EspBleManager
        private set
    lateinit var syncCoordinator: CallSyncCoordinator
        private set

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            prefsRepo = AppPreferencesRepository(appCtx)
            callLogRepo = CallLogRepository(appCtx)
            bleManager = EspBleManager(appCtx)
            syncCoordinator = CallSyncCoordinator(appCtx, prefsRepo, callLogRepo, bleManager)
            syncCoordinator.startDialListener()
            initialized = true
        }
    }
}
