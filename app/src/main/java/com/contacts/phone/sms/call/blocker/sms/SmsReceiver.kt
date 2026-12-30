package com.contacts.phone.sms.call.blocker.sms

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import android.provider.Telephony
import android.util.Log
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.call.OverlayStart
import com.contacts.phone.sms.call.blocker.data.source.SmsCat
import com.contacts.phone.sms.call.blocker.data.source.SmsSource
import com.contacts.phone.sms.call.blocker.data.source.classify
import com.contacts.phone.sms.call.blocker.di.container
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Every new SMS (saved contacts, unsaved numbers, business senders, OTPs) → the SmsAlert card ([SmsAlertActivity]), as the reference app:
 * locked phone → the card opened directly over the lock screen (needs Display over apps; no notification is posted);
 * unlocked → the card over apps when RC `sms_alert.unlocked` is on and "Display over other apps" is allowed.
 * RC `sms_alert.show` and the Messages tab's alert switch turn it off; `sms_alert.after_hours` spaces the cards.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        Ads.dbg("sms: received")
        val app = ctx.applicationContext
        val pending: PendingResult? = goAsync()
        // The contact, block-list and spam checks read storage; the screen may be in use meanwhile.
        CoroutineScope(Dispatchers.IO).launch {
            try { check(app, intent) } catch (e: Exception) { Log.w("SmsReceiver", "sms check failed", e) } finally { pending?.finish() }
        }
    }

    private suspend fun check(app: Context, intent: Intent) {
        val c = app.container
        if (!SmsAlertConfig.show(app) ||
            !app.getSharedPreferences(com.contacts.phone.sms.call.blocker.ui.messages.MessagesTabFragment.ALERT_PREFS, android.content.Context.MODE_PRIVATE)
                .getBoolean(com.contacts.phone.sms.call.blocker.ui.messages.MessagesTabFragment.ALERT_KEY, true)) return
        val parts = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull()?.filterNotNull().orEmpty()
        val address = parts.firstOrNull()?.displayOriginatingAddress ?: return
        if (address.isBlank()) return
        val saved = SmsSource.contactFor(app, address)
        val body = parts.joinToString("") { it.displayMessageBody.orEmpty() }
        val spam = classify(address, body, c.blocks.isBlocked(address), saved = saved != null) == SmsCat.Spam && !SmsNotSpam.has(app, address)
        if (!SmsAlertConfig.due(app)) return
        val locked = app.getSystemService(KeyguardManager::class.java).isKeyguardLocked || !app.getSystemService(PowerManager::class.java).isInteractive
        Ads.dbg("sms: locked=$locked overlay=${Settings.canDrawOverlays(app)} unlockedOn=${SmsAlertConfig.unlocked(app)}")
        withContext(Dispatchers.Main) {
        if (!locked) {
            if (!SmsAlertConfig.unlocked(app) || !Settings.canDrawOverlays(app)) return@withContext
            OverlayStart.start(app, SmsAlertActivity.intent(app, address, body, spam, saved))
            Analytics.log(app, "sms_popup_show", "spam" to spam)
        } else {
            // Locked: the card opens straight over the lock screen (no notification); like the unlocked card it needs Display over apps.
            if (!Settings.canDrawOverlays(app)) return@withContext
            OverlayStart.start(app, SmsAlertActivity.intent(app, address, body, spam, saved))
            Analytics.log(app, "sms_alert_shown", "spam" to spam)
        }
        SmsAlertConfig.markShown(app)
        }
    }
}
