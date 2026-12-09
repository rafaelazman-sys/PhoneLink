package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.KlicLinkContainer
import com.example.MainActivity
import com.example.R
import com.example.model.BleConnectionState
import com.example.ui.i18n.AppStringsCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class BleCallBridgeService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        KlicLinkContainer.init(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            releaseWakeLock()
            stopSelf()
            return START_NOT_STICKY
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasConnectedDevicePermission(this)) {
            releaseWakeLock()
            stopSelf()
            return START_NOT_STICKY
        }

        val initialStrings = KlicLinkContainer.currentStrings()
        val notif = buildNotification(initialStrings.notifServiceStarting)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                startForeground(
                    NOTIFICATION_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } catch (_: Exception) {
                releaseWakeLock()
                stopSelf()
                return START_NOT_STICKY
            }
        } else {
            try {
                startForeground(NOTIFICATION_ID, notif)
            } catch (_: Exception) {
                releaseWakeLock()
                stopSelf()
                return START_NOT_STICKY
            }
        }

        KlicLinkContainer.syncCoordinator.startDialListener()
        KlicLinkContainer.syncCoordinator.startMonitoring()

        scope.launch {
            combine(
                KlicLinkContainer.bleManager.connectionState,
                KlicLinkContainer.prefsRepo.settingsFlow
            ) { state, settings ->
                Triple(state, settings.appLanguage, settings.keepAwakeEnabled)
            }.collectLatest { (state, langCode, keepAwake) ->
                if (keepAwake) {
                    acquireWakeLock()
                } else {
                    releaseWakeLock()
                }
                KlicLinkContainer.currentLanguageCode = langCode
                val str = AppStringsCatalog.forCode(langCode)
                val text = when (state) {
                    is BleConnectionState.Connected -> str.notifServiceConnected.format(state.deviceName, state.mtu)
                    is BleConnectionState.Connecting -> str.notifServiceConnecting.format(state.deviceName)
                    is BleConnectionState.Scanning -> str.notifServiceScanning
                    is BleConnectionState.Error -> str.notifServiceError.format(state.message)
                    BleConnectionState.Disconnected -> str.notifServiceWaiting
                }
                runCatching {
                    val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    mgr.notify(NOTIFICATION_ID, buildNotification(text))
                }
            }
        }

        return START_STICKY
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "KlicLink::BleBridgeWakeLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire()
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
    }

    override fun onDestroy() {
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.ble_service_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            mgr.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(contentText)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "kliclink_ble_bridge"
        const val NOTIFICATION_ID = 4021
        const val ACTION_STOP = "com.example.action.STOP_BLE_SERVICE"

        fun hasConnectedDevicePermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
            val hasConnect = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
            val hasScan = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
            return hasConnect || hasScan
        }

        fun start(context: Context): Boolean {
            if (!hasConnectedDevicePermission(context)) {
                return false
            }
            return runCatching {
                val intent = Intent(context, BleCallBridgeService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, BleCallBridgeService::class.java))
            }
        }
    }
}
