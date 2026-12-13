package com.example.finpa.data.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.example.finpa.worker.FinanceSyncWorker

/**
 * Triggers a lightweight local SMS sync shortly after a transactional bank SMS arrives.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val looksLikeBankSms = messages.any { sms ->
            val sender = sms.originatingAddress.orEmpty()
            val body = sms.messageBody.orEmpty().lowercase()
            sender.any { it.isLetter() } &&
                (body.contains("rs") || body.contains("inr") || body.contains("₹")) &&
                (body.contains("debited") || body.contains("credited") || body.contains("spent") ||
                    body.contains("sent") || body.contains("paid") ||
                    body.contains("received") || body.contains("payment"))
        }
        if (looksLikeBankSms) {
            FinanceSyncWorker.enqueueImmediateSmsSync(context.applicationContext)
        }
    }
}
