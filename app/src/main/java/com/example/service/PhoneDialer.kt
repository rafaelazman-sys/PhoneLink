package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.TelecomManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.KlicLinkContainer
import com.example.R

data class DialAttemptResult(
    val placedDirectly: Boolean,
    val message: String
)

object PhoneDialer {

    private const val DIAL_CHANNEL_ID = "kliclink_remote_dial"
    private const val DIAL_NOTIF_ID = 4099

    fun sanitizePhoneNumber(raw: String): String {
        val trimmed = raw.trim()
        val sb = StringBuilder(trimmed.length)
        for (i in trimmed.indices) {
            val c = trimmed[i]
            if (c.isDigit() || c == '*' || c == '#' || (c == '+' && sb.isEmpty())) {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    @SuppressLint("MissingPermission")
    fun isTelecomInCall(context: Context): Boolean {
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneState) return false
        return runCatching {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            @Suppress("DEPRECATION")
            tm?.isInCall ?: false
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun dialNumber(context: Context, rawNumber: String, callerName: String = ""): DialAttemptResult {
        val str = KlicLinkContainer.currentStrings()
        val number = sanitizePhoneNumber(rawNumber)
        if (number.isEmpty()) {
            return DialAttemptResult(false, str.msgInvalidPhone)
        }

        val label = if (callerName.isNotBlank()) "$callerName ($number)" else number
        val hasCallPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        if (hasCallPermission) {
            val uri = Uri.fromParts("tel", number, null)
            val placedViaTelecom = runCatching {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                if (tm != null) {
                    tm.placeCall(uri, Bundle())
                    true
                } else {
                    false
                }
            }.getOrDefault(false)

            if (placedViaTelecom) {
                return DialAttemptResult(true, "${str.msgDialingPrefix} $label")
            }

            val placedViaIntent = runCatching {
                val callIntent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$number")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(callIntent)
                true
            }.getOrDefault(false)

            if (placedViaIntent) {
                return DialAttemptResult(true, "${str.msgDialingPrefix} $label")
            }
        }

        // Zero-permission fallback: post actionable notification + try ACTION_DIAL
        postDialNotification(context, number, label)
        runCatching {
            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(dialIntent)
        }
        return DialAttemptResult(
            placedDirectly = false,
            message = if (hasCallPermission) {
                "${str.msgDialNotificationPrefix} $label"
            } else {
                "${str.msgDialGrantNeeded} $label"
            }
        )
    }

    @SuppressLint("MissingPermission")
    fun endActiveCall(context: Context): DialAttemptResult {
        val str = KlicLinkContainer.currentStrings()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return DialAttemptResult(false, str.msgHangupRequiresAndroid9)
        }
        val hasAnswerPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ANSWER_PHONE_CALLS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasAnswerPerm) {
            return DialAttemptResult(false, str.msgHangupPermMissing)
        }
        val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        val ended = runCatching {
            @Suppress("DEPRECATION")
            tm?.endCall() ?: false
        }.getOrDefault(false)

        return if (ended) {
            DialAttemptResult(true, str.msgCallEnded)
        } else {
            DialAttemptResult(false, str.msgNoActiveCall)
        }
    }

    private fun postDialNotification(context: Context, number: String, label: String) {
        val str = KlicLinkContainer.currentStrings()
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                DIAL_CHANNEL_ID,
                str.notifDialChannelName,
                NotificationManager.IMPORTANCE_HIGH
            )
            mgr.createNotificationChannel(channel)
        }
        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pending = PendingIntent.getActivity(
            context,
            number.hashCode(),
            dialIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(context, DIAL_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(str.notifDialTitle)
            .setContentText("${str.notifDialTapPrefix} $label")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pending)
            .build()
        mgr.notify(DIAL_NOTIF_ID, notif)
    }
}
