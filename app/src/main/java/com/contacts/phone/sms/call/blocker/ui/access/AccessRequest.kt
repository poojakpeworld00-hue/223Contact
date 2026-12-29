package com.contacts.phone.sms.call.blocker.ui.access

import android.Manifest
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.ads.AdConfig
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The reference `rememberAccessRequest`, for a Fragment (create it as a property). [start] opens the Settings switch of [kind]
 * (overlay / fsi) with the guide over it (full-screen alerts ask Notifications first only when RC
 * `onboarding_flow.fsi.ask_notification` is true), polls up to 3 min and comes back by itself once it is on, then runs
 * [onGranted]. A manual return with it on is caught on resume too; a return without it runs [onReturnedDenied].
 * Already on: [onGranted] at once, never Settings.
 */
class AccessRequest(
    private val f: Fragment,
    private val kind: String,
    private val place: String,
    private val onReturnedDenied: () -> Unit = {},
    private val onGranted: () -> Unit,
) : DefaultLifecycleObserver {
    /** Sent to Settings and not settled yet; [left] = paused since (a return without the switch on). */
    private var waiting = false
    private var left = false
    private var job: Job? = null
    private val notify = f.registerForActivityResult(ActivityResultContracts.RequestPermission()) { f.context?.let { Perms.answered(it, place, Perms.P.NOTIFICATION) }; open() }

    init { f.lifecycle.addObserver(this) }

    fun start() {
        val c = f.context ?: return
        val askNotify = kind == SpecialAccess.FSI && Build.VERSION.SDK_INT >= 33 && !Perms.granted(c, Perms.NOTIFICATIONS) && !Perms.deniedTwice(c, Perms.P.NOTIFICATION) &&
            AdConfig.obj(c, "onboarding_flow", "fsi")?.optBoolean("ask_notification", false) == true
        if (askNotify) notify.launch(Manifest.permission.POST_NOTIFICATIONS) else open()
    }

    private fun open() {
        val a = f.activity as? AppCompatActivity ?: return
        if (SpecialAccess.granted(a, kind)) return fire(a)
        // A fresh trip: a pause before it (a permission dialog) must not read as "came back without it" on the next resume.
        left = false
        if (!SpecialAccess.open(a, kind)) return onReturnedDenied()
        Analytics.perm(a, "settings_opened", kind, place); Analytics.perm(a, "hint_shown", kind, place)
        waiting = true
        job?.cancel()
        // On the activity's scope: this screen is stopped while Settings is in front.
        job = a.lifecycleScope.launch {
            val t0 = System.currentTimeMillis()
            while (waiting && System.currentTimeMillis() - t0 < SpecialAccess.WATCH_MS) {
                // Only brings us back: onResume runs onGranted (navigating while stopped would be after the state was saved).
                if (SpecialAccess.granted(a, kind)) { SpecialAccess.bringBack(a); break }
                delay(SpecialAccess.POLL_MS)
            }
        }
    }

    private fun fire(c: android.content.Context) {
        val was = waiting
        settle(c)
        if (was) Analytics.perm(c, "granted", kind, place)
        onGranted()
    }

    private fun settle(c: android.content.Context) { waiting = false; left = false; job?.cancel(); SpecialAccess.stopWatch(c) }

    override fun onResume(owner: LifecycleOwner) {
        val c = f.context ?: return
        if (!waiting) return
        if (SpecialAccess.granted(c, kind)) fire(c)
        else if (left) { settle(c); Analytics.perm(c, "returned_denied", kind, place); onReturnedDenied() }
    }

    override fun onPause(owner: LifecycleOwner) { if (waiting) left = true }

    override fun onDestroy(owner: LifecycleOwner) { if (waiting) f.context?.let(::settle) else job?.cancel() }
}
