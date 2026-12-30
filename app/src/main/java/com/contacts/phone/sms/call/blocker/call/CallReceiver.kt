package com.contacts.phone.sms.call.blocker.call

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.telephony.TelephonyManager
import com.contacts.phone.sms.call.blocker.di.container
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Ringing → caller card over the call screen (Caller ID on); call ended → call-back screen (its own switch, even with Caller ID off).
 * RINGING → IDLE = missed, RINGING → OFFHOOK → IDLE = incoming, OFFHOOK → IDLE = outgoing.
 * Both need "Display over other apps" or the system's caller ID role (granting the role also allows the overlay; the user
 * can take that back). With the overlay the card / screen opens by itself, also over the lock screen; with the role alone
 * it comes through [CallAlert]; with neither → nothing.
 * Android sends each state twice (with and without the number); the call session's inCall keeps it to one action.
 */
class CallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val c = ctx.container
        // No early return on the Caller ID switch: the call-back screen always comes (no user switch); the popup needs Caller ID and its own.
        val cfg = c.settings.callerId
        val session = c.callSession
        val app = ctx.applicationContext
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        @Suppress("DEPRECATION") // still the only way to get the ringing number without being the default dialer
        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
        val overlay = Settings.canDrawOverlays(app)
        val allowed = overlay || com.contacts.phone.sms.call.blocker.ui.block.CallBlocking.active(app)
        when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                session.rang = true
                session.answeredAt = 0L
                if (number.isNullOrBlank()) return
                session.inCall = true
                session.lastNumber = number
                // The repeated RINGING broadcasts of one call pass the gap check once: the card is marked shown at the first.
                if (!(cfg.enabled && cfg.popup && allowed) || !AfterCallConfig.popupDue(app)) return
                if (!CallerOverlay.locked(app)) return CallerOverlay.show(app, number)
                // Locked: the phone's own call screen opens a moment after this broadcast; once it covers the lock screen the
                // card's window shows above it, so the card waits for it (goAsync keeps the app awake; shown once per call).
                if (lockedWait) return
                lockedWait = true
                val pending: PendingResult? = goAsync()
                scope.launch {
                    try {
                        delay(1000)
                        if (session.inCall && session.answeredAt == 0L) CallerOverlay.show(app, number, overKeyguard = true)
                    } finally { lockedWait = false; pending?.finish() }
                }
            }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                session.inCall = true
                if (session.answeredAt == 0L) session.answeredAt = System.currentTimeMillis()
                if (!number.isNullOrBlank()) session.lastNumber = number
                CallerOverlay.hide(app)
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                CallerOverlay.hide(app)
                if (!session.inCall) return
                session.inCall = false
                val start = session.answeredAt
                val type = when {
                    session.rang && start == 0L -> TYPE_MISSED
                    session.rang -> TYPE_INCOMING
                    else -> TYPE_OUTGOING
                }
                val seconds = if (start > 0) ((System.currentTimeMillis() - start) / 1000).toInt() else 0
                com.contacts.phone.sms.call.blocker.Analytics.log(app, "call_end", "source" to type, "ms" to seconds * 1000L)
                session.rang = false
                session.answeredAt = 0L
                val locked = app.getSystemService(KeyguardManager::class.java).isKeyguardLocked
                // Gates, in order: RC `after_call.show`, the gap since the last screen, not already open.
                val gate = when {
                    !AfterCallConfig.show(app) -> "RC after_call.show off"
                    !AfterCallConfig.due(app) -> "inside the after_hours gap"
                    AfterCallActivity.isActive -> "screen already open"
                    else -> null
                }
                dbg("call end type=$type locked=$locked overlay=$overlay gate=${gate ?: "open"}")
                if (gate != null) return
                if (!allowed) return dbg("skip: no overlay permission and no caller ID role")
                AfterCallActivity.expect()
                val pending: PendingResult? = goAsync() // null when a debug trigger calls us directly
                scope.launch {
                    var handedOff = false
                    try {
                        // The call log row lands a moment after IDLE; it also gives the number of outgoing calls.
                        delay(1200)
                        val n = c.callLogRepo.latestNumber() ?: session.lastNumber
                        if (n.isNullOrBlank()) return@launch dbg("skip: no number")
                        val target = AfterCallActivity.intent(app, n, type, seconds)
                        if (!overlay) {
                            dbg("-> full-screen notification")
                            CallAlert.show(app, CallAlert.ENDED, target, AfterCallActivity.label(app, type, seconds), n)
                            return@launch
                        }
                        dbg(if (locked) "-> over the lock screen" else "-> opening the screen")
                        handedOff = pending != null
                        OverlayStart.start(app, target) { pending?.finish() }
                    } finally {
                        if (!handedOff) pending?.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val TYPE_MISSED = "missed"
        const val TYPE_INCOMING = "incoming"
        const val TYPE_OUTGOING = "outgoing"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private var lockedWait = false
        /** Debug only: `adb logcat -s CallDbg` shows which gate stopped the call-back screen. */
        internal fun dbg(m: String) { if (com.contacts.phone.sms.call.blocker.BuildConfig.DEBUG) android.util.Log.i("CallDbg", m) }
    }
}
