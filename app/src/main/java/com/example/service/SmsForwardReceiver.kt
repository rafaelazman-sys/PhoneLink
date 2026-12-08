package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.example.KlicLinkContainer
import com.example.model.SmsForwardConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class SmsForwardReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        // Group multipart PDUs by sender while preserving chronological order
        val grouped = LinkedHashMap<String, StringBuilder>()
        for (msg in messages) {
            val sender = msg.displayOriginatingAddress ?: msg.originatingAddress ?: ""
            val body = msg.messageBody ?: ""
            grouped.getOrPut(sender) { StringBuilder() }.append(body)
        }
        if (grouped.isEmpty()) return

        val appCtx = context.applicationContext
        KlicLinkContainer.init(appCtx)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(9000L) {
                    val settings = KlicLinkContainer.prefsRepo.settingsFlow.first()
                    val config = SmsForwardConfig(
                        enabled = settings.smsForwardEnabled,
                        targetNumber = settings.smsForwardNumber,
                        includeSender = settings.smsIncludeSender,
                        keywordFilter = settings.smsKeywordFilter
                    )
                    for ((sender, bodyBuilder) in grouped) {
                        val fullBody = bodyBuilder.toString()
                        if (SmsForwarder.shouldForward(sender, fullBody, config) &&
                            SmsForwarder.tryClaimIncomingSms(sender, fullBody)
                        ) {
                            val res = SmsForwarder.forwardSms(appCtx, sender, fullBody, config)
                            if (!res.forwarded) {
                                SmsForwarder.releaseIncomingSmsClaim(sender, fullBody)
                            }
                            KlicLinkContainer.syncCoordinator.recordSmsForward(
                                sender = res.resolvedSender.ifBlank { sender },
                                target = SmsForwarder.sanitizePhoneNumber(config.targetNumber),
                                preview = fullBody,
                                success = res.forwarded,
                                detailMessage = res.message
                            )
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
