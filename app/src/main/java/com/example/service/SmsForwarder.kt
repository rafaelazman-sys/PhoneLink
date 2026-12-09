package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.example.KlicLinkContainer
import com.example.model.SmsForwardConfig

data class SmsForwardResult(
    val forwarded: Boolean,
    val message: String,
    val resolvedSender: String = ""
)

object SmsForwarder {

    private val recentLock = Any()
    private val recentForwarded = LinkedHashMap<String, Long>()
    private const val DEDUP_WINDOW_MS = 20_000L

    fun sanitizePhoneNumber(raw: String): String {
        val trimmed = raw.trim()
        val sb = StringBuilder(trimmed.length)
        for (i in trimmed.indices) {
            val c = trimmed[i]
            if (c.isDigit() || (c == '+' && sb.isEmpty())) {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    fun isSamePhoneNumber(a: String, b: String): Boolean {
        val digitsA = a.filter { it.isDigit() }
        val digitsB = b.filter { it.isDigit() }
        if (digitsA.isEmpty() || digitsB.isEmpty()) return false
        return if (digitsA.length >= 8 && digitsB.length >= 8) {
            digitsA.takeLast(8) == digitsB.takeLast(8)
        } else {
            digitsA == digitsB
        }
    }

    fun buildDedupKey(sender: String, body: String): String {
        val rawDigits = sender.filter { it.isDigit() }
        val digits = if (rawDigits.length >= 8) rawDigits.takeLast(8) else rawDigits
        val senderKey = digits.ifEmpty { sender.trim().lowercase() }
        return "$senderKey|${body.trim()}"
    }

    fun tryClaimIncomingSms(sender: String, body: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val key = buildDedupKey(sender, body)
        synchronized(recentLock) {
            val it = recentForwarded.entries.iterator()
            while (it.hasNext()) {
                if (nowMs - it.next().value > DEDUP_WINDOW_MS) {
                    it.remove()
                }
            }
            val prev = recentForwarded[key]
            if (prev != null && nowMs - prev <= DEDUP_WINDOW_MS) {
                return false
            }
            recentForwarded[key] = nowMs
            return true
        }
    }

    fun releaseIncomingSmsClaim(sender: String, body: String) {
        val key = buildDedupKey(sender, body)
        synchronized(recentLock) {
            recentForwarded.remove(key)
        }
    }

    fun shouldForward(sender: String, body: String, config: SmsForwardConfig): Boolean {
        if (!config.enabled) return false
        val cleanTarget = sanitizePhoneNumber(config.targetNumber)
        if (cleanTarget.isBlank()) return false
        if (isSamePhoneNumber(sender, cleanTarget)) return false

        val rawFilter = config.keywordFilter.trim()
        if (rawFilter.isNotEmpty()) {
            val tokens = rawFilter.split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (tokens.isNotEmpty()) {
                val matched = tokens.any { token ->
                    sender.contains(token, ignoreCase = true) ||
                        body.contains(token, ignoreCase = true)
                }
                if (!matched) return false
            }
        }
        return true
    }

    fun buildForwardedText(
        sender: String,
        senderName: String?,
        body: String,
        includeSender: Boolean
    ): String {
        if (!includeSender) return body
        val str = KlicLinkContainer.currentStrings()
        val fromLabel = if (!senderName.isNullOrBlank()) {
            "$senderName (${sender.ifBlank { str.unknownCaller }})"
        } else {
            sender.ifBlank { str.unknownCaller }
        }
        return "${str.smsFromPrefix} $fromLabel:\n$body"
    }

    fun lookupContactName(context: Context, phoneNumber: String): String? {
        if (phoneNumber.isBlank()) return null
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return null

        return runCatching {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(phoneNumber)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    private fun resolveSmsManager(context: Context): SmsManager? {
        val defaultSubId = SubscriptionManager.getDefaultSmsSubscriptionId()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val sysMgr = context.getSystemService(SmsManager::class.java)
            if (sysMgr != null) {
                if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                    return runCatching { sysMgr.createForSubscriptionId(defaultSubId) }.getOrDefault(sysMgr)
                }
                // Dual-SIM fallback: if default SMS sub is unset, pick first active SIM subscription
                val hasPhonePerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_PHONE_STATE
                ) == PackageManager.PERMISSION_GRANTED
                if (hasPhonePerm) {
                    val subMgr = context.getSystemService(SubscriptionManager::class.java)
                    val firstSub = runCatching { subMgr?.activeSubscriptionInfoList?.firstOrNull()?.subscriptionId }.getOrNull()
                    if (firstSub != null && firstSub != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                        return runCatching { sysMgr.createForSubscriptionId(firstSub) }.getOrDefault(sysMgr)
                    }
                }
                return sysMgr
            }
        }
        if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            @Suppress("DEPRECATION")
            return runCatching { SmsManager.getSmsManagerForSubscriptionId(defaultSubId) }
                .getOrElse { @Suppress("DEPRECATION") SmsManager.getDefault() }
        }
        @Suppress("DEPRECATION")
        return SmsManager.getDefault()
    }

    fun forwardSms(
        context: Context,
        sender: String,
        body: String,
        config: SmsForwardConfig,
        senderNameOverride: String? = null
    ): SmsForwardResult {
        val str = KlicLinkContainer.currentStrings()
        val hasSendSms = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasSendSms) {
            return SmsForwardResult(false, str.msgSmsNoSendPerm)
        }

        val cleanTarget = sanitizePhoneNumber(config.targetNumber)
        if (cleanTarget.isBlank()) {
            return SmsForwardResult(false, str.msgSmsNoTarget)
        }
        if (isSamePhoneNumber(sender, cleanTarget)) {
            return SmsForwardResult(false, str.msgSmsLoopBlocked)
        }

        val contactName = senderNameOverride ?: if (config.includeSender) {
            lookupContactName(context, sender)
        } else {
            null
        }
        val resolvedSender = if (!contactName.isNullOrBlank()) {
            "$contactName ($sender)"
        } else {
            sender.ifBlank { str.unknownCaller }
        }
        val payload = buildForwardedText(sender, contactName, body, config.includeSender)

        return runCatching {
            val smsManager = resolveSmsManager(context)
                ?: return SmsForwardResult(false, "${str.msgSmsSendError} SmsManager unavailable.", resolvedSender)

            val parts = smsManager.divideMessage(payload)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(cleanTarget, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(cleanTarget, null, payload, null, null)
            }
            SmsForwardResult(
                forwarded = true,
                message = "${str.msgSmsForwardedTo} $cleanTarget",
                resolvedSender = resolvedSender
            )
        }.getOrElse { err ->
            SmsForwardResult(
                forwarded = false,
                message = "${str.msgSmsSendError} ${err.message ?: "unknown error"}",
                resolvedSender = resolvedSender
            )
        }
    }
}
