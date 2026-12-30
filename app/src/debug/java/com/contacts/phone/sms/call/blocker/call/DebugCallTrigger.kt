package com.contacts.phone.sms.call.blocker.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager

/**
 * Debug only: replays a call through the real [CallReceiver] (the system's PHONE_STATE broadcast cannot be sent from adb).
 * adb shell am broadcast -n com.contacts.phone.sms.call.blocker/.call.DebugCallTrigger --es number +911234567890 --es type missed|incoming|outgoing [--ez direct true]
 * `--es type sms [--es body …] [--ez spam true] [--es name …]`: the message through the real SmsReceiver; with `direct` only the card (`name` = as a saved contact). `direct` skips the gates and opens the screen itself.
 * `--es type ring` only rings (the caller card stays up); `--es type hangup` ends it as missed.
 */
class DebugCallTrigger : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val number = intent.getStringExtra("number") ?: "+911234567890"
        val type = intent.getStringExtra("type") ?: CallReceiver.TYPE_MISSED
        if (type == "sms") {
            val body = intent.getStringExtra("body") ?: "Reached the office. Call me when you are free"
            // Through the real receiver, as a 3GPP SMS-DELIVER message (UCS-2).
            if (!intent.getBooleanExtra("direct", false)) return com.contacts.phone.sms.call.blocker.sms.SmsReceiver().onReceive(
                ctx, Intent(android.provider.Telephony.Sms.Intents.SMS_RECEIVED_ACTION).putExtra("pdus", arrayOf(pdu(number, body))).putExtra("format", "3gpp"),
            )
            ctx.startActivity(com.contacts.phone.sms.call.blocker.sms.SmsAlertActivity.intent(ctx, number, body, intent.getBooleanExtra("spam", false), intent.getStringExtra("name")?.let { com.contacts.phone.sms.call.blocker.domain.model.ContactRef(0, it) }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        if (intent.getBooleanExtra("direct", false)) {
            ctx.startActivity(AfterCallActivity.intent(ctx, number, type, if (type == CallReceiver.TYPE_MISSED) 0 else 42))
            return
        }
        val r = CallReceiver()
        fun send(state: String, n: String? = null) = r.onReceive(
            ctx, Intent(TelephonyManager.ACTION_PHONE_STATE_CHANGED).putExtra(TelephonyManager.EXTRA_STATE, state).apply { n?.let { putExtra(TelephonyManager.EXTRA_INCOMING_NUMBER, it) } },
        )
        if (type == "ring") return send(TelephonyManager.EXTRA_STATE_RINGING, number)
        if (type == "hangup") return send(TelephonyManager.EXTRA_STATE_IDLE)
        when (type) {
            CallReceiver.TYPE_OUTGOING -> send(TelephonyManager.EXTRA_STATE_OFFHOOK, number)
            else -> send(TelephonyManager.EXTRA_STATE_RINGING, number)
        }
        if (type != CallReceiver.TYPE_MISSED) send(TelephonyManager.EXTRA_STATE_OFFHOOK, number)
        send(TelephonyManager.EXTRA_STATE_IDLE)
    }

    private fun pdu(number: String, body: String): ByteArray {
        val digits = number.filter { it.isDigit() }
        val swapped = digits.let { if (it.length % 2 == 0) it else it + "F" }.chunked(2) { "${it[1]}${it[0]}" }.joinToString("")
        val text = body.take(70).toByteArray(Charsets.UTF_16BE)
        val hex = "0004" + "%02X".format(digits.length) + "91" + swapped + "0008" + "62210351000022" + "%02X".format(text.size)
        return hex.chunked(2) { it.toString().toInt(16).toByte() }.toByteArray() + text
    }
}
