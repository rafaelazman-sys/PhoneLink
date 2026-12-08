package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.KlicLinkContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                KlicLinkContainer.init(context.applicationContext)
                val settings = KlicLinkContainer.prefsRepo.settingsFlow.first()
                if (settings.backgroundServiceEnabled &&
                    BleCallBridgeService.hasConnectedDevicePermission(context.applicationContext)
                ) {
                    runCatching { BleCallBridgeService.start(context.applicationContext) }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
