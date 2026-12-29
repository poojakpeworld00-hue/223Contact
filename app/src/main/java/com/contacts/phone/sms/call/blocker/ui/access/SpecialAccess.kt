package com.contacts.phone.sms.call.blocker.ui.access

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import androidx.fragment.app.Fragment
import com.contacts.phone.sms.call.blocker.MainActivity
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav

/** Opening the Settings switch of overlay / full-screen alerts, with the hint page on top, and coming back once it is on. */
object SpecialAccess {
    const val OVERLAY = "overlay"
    const val FSI = "fsi"
    const val POLL_MS = 350L
    const val WATCH_MS = 180_000L // 3 min: the short foreground service limit
    private const val REQ = 4711

    private const val GUIDE_DELAY_MS = 600L

    fun granted(c: Context, kind: String) = if (kind == OVERLAY) Perms.overlay(c) else Perms.fsi(c)

    // No NO_HISTORY: it finished the list when the user opened another app's page, so Back skipped the list. bringBack closes it.
    private fun settings(c: Context, kind: String) =
        (if (kind == OVERLAY) Perms.overlaySettings(c) else Perms.fsiSettings(c)).addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)

    /**
     * Settings page, opened for a result so it sits in our task and [bringBack] can close it; then the guide over it.
     * [AccessWatchService] keeps the app from being frozen while it waits. False: no Settings page to open.
     */
    fun open(a: Activity, kind: String): Boolean {
        runCatching { a.startService(Intent(a, AccessWatchService::class.java)) }
        Ads.skipNextAppOpen = true // our own trip to Settings: no App Open ad on the way back
        @Suppress("DEPRECATION") // the result is unused; it only lets finishActivity(REQ) close the page
        com.contacts.phone.sms.call.blocker.notify.OwnTrip.mark()
        val opened = runCatching { a.startActivityForResult(settings(a, kind), REQ) }.isSuccess
        if (!opened) { stopWatch(a); Ads.skipNextAppOpen = false; return false }
        // Some Settings apps (Infinix/Tecno, Android 14) open a redirect page that starts the real page ~70 ms later, covering a
        // guide started at once; so the guide follows after the page has settled.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (!a.isDestroyed && !granted(a, kind)) runCatching { a.startActivity(Intent(a, AccessGuideActivity::class.java).putExtra("kind", kind)) }
        }, GUIDE_DELAY_MS)
        return true
    }

    /**
     * Back from Settings once the switch is on. Closing the page we opened works from the background; where Settings runs in
     * its own task the task move is tried too. CLEAR_TOP also closes a Settings page the user reached from ours.
     */
    fun bringBack(a: Activity) {
        stopWatch(a)
        @Suppress("DEPRECATION")
        runCatching { a.finishActivity(REQ) }
        runCatching { a.getSystemService(ActivityManager::class.java).moveTaskToFront(a.taskId, 0) }
        runCatching { a.startActivity(Intent(a, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
    }

    /** Ends [AccessWatchService]: we are back, by ourselves or by the user. */
    fun stopWatch(c: Context) { runCatching { c.stopService(Intent(c, AccessWatchService::class.java)) } }

    /** Special access needs phone access and something to show: Caller ID or the after-call screen; full-screen alerts need the after-call screen. */
    private fun useful(c: Context, p: Perms.P): Boolean {
        val id = c.container.settings.callerId
        return Perms.granted(c, Perms.P.PHONE_STATE) && (id.enabled || id.afterCall) && (p != Perms.P.FSI || id.afterCall)
    }

    /**
     * The reference SpecialAccessPrompt: at [place], opens the access page of the RC-placed special access that is due
     * (overlay, then fsi; [overlay] false leaves overlay out), once per place and app open. Call it on resume once the place is ready.
     * Returns whether it opened one.
     */
    fun prompt(f: Fragment, place: String, overlay: Boolean = true): Boolean {
        val c = f.context ?: return false
        val p = Perms.due(c, place, special = true).firstOrNull { useful(c, it) && (overlay || it != Perms.P.OVERLAY) } ?: return false
        Perms.asked(c, place, listOf(p))
        Nav.open(f, R.id.access, Nav.access(p.key, place = place))
        return true
    }
}
