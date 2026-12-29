package com.contacts.phone.sms.call.blocker.ui.common

import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.contacts.phone.sms.call.blocker.Analytics

/**
 * The View-world `rememberPermStep` / ask queue of the reference app. Create it as a Fragment property (it registers its
 * launcher in onCreate). Runs one system dialog at a time, only while the fragment is resumed (held while the app is away,
 * carried on at the next resume), records every answer (a refusal counts toward denied twice) and logs Analytics.perm.
 * One run at a time: a request while one is running finishes at once (its continuation runs).
 */
class PermAsker(private val f: Fragment) : DefaultLifecycleObserver {
    private val queue = ArrayDeque<Perms.P>()
    private var place = ""
    private var asking: Perms.P? = null
    private var waiting = false
    private var onResult: () -> Unit = {}
    private var onDone: (() -> Unit)? = null
    private val launcher = f.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answered() }

    init { f.lifecycle.addObserver(this) }

    private val busy get() = onDone != null

    /**
     * The `perm_placement` step of [place]: asks what is due there, in [ORDER], then runs [then], allowed or not.
     * Nothing due: runs it at once.
     */
    fun step(place: String, then: () -> Unit) {
        val c = f.context ?: return
        Perms.bypassed(c, place).forEach { (p, why) -> Analytics.perm(c, "bypassed", p.key, place, why) }
        val ps = Perms.due(c, place).sortedBy { ORDER.indexOf(it).let { i -> if (i < 0) ORDER.size else i } }
        if (ps.isEmpty() || busy) return then()
        Perms.asked(c, place, ps)
        run(place, ps, {}, then)
    }

    /**
     * The retry after a first "no" or a skip: [place] asks what of [kinds] is still off, once ever, in [REASK_ORDER];
     * skips anything denied twice (logged as bypassed). Ignores `perm_placement`. Returns whether it ran (then [done] follows).
     */
    fun reask(place: String, kinds: Set<Perms.P>, onResult: () -> Unit, done: () -> Unit): Boolean {
        val c = f.context ?: return false
        val prefs = c.getSharedPreferences("perm_reask", android.content.Context.MODE_PRIVATE)
        if (busy || !Perms.reaskOn(c, place) || prefs.getBoolean(place, false)) return false
        prefs.edit().putBoolean(place, true).apply()
        val wanted = REASK_ORDER.filter { it in kinds && !Perms.granted(c, it) }
        wanted.filter { Perms.deniedTwice(c, it) }.forEach { Analytics.perm(c, "bypassed", it.key, place, "denied_twice") }
        run(place, wanted, onResult, done)
        return true
    }

    /**
     * An Allow button (the user's own tap, so no once-ever marks): asks what is still off of [order], in that order, then [done].
     * When all of it was refused twice there is nothing to ask: a short message, and [done] does not run.
     */
    fun allow(place: String, order: List<Perms.P>, onResult: () -> Unit, done: () -> Unit) {
        val c = f.context ?: return
        val off = order.filter { it.runtime && !Perms.granted(c, it) }
        if (off.isNotEmpty() && off.all { Perms.deniedTwice(c, it) }) { Perms.blocked(c, place, *off.toTypedArray()); return }
        run(place, off, onResult, done)
    }

    /** Asks [ps] one dialog at a time, then [done]. */
    fun ask(place: String, ps: List<Perms.P>, onResult: () -> Unit, done: () -> Unit) = run(place, ps.filter { it.runtime }, onResult, done)

    /** Every ask goes through here: what was refused twice is left out. */
    private fun run(place: String, ps: List<Perms.P>, onResult: () -> Unit, done: () -> Unit) {
        val c = f.context
        if (busy || c == null) return done()
        this.place = place
        this.onResult = onResult
        onDone = done
        queue.clear(); queue.addAll(ps.filter { !Perms.deniedTwice(c, it) })
        next()
    }

    private fun next() {
        val c = f.context
        val p = queue.removeFirstOrNull()
        if (p == null || c == null) {
            queue.clear(); asking = null
            onDone?.also { onDone = null }?.invoke()
            return
        }
        asking = p
        // System dialogs only over our own screen, never while the app is in the background.
        if (!f.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) { queue.addFirst(p); asking = null; waiting = true; return }
        Analytics.perm(c, "shown", p.key, place)
        launcher.launch(p.perms)
    }

    private fun answered() {
        val c = f.context ?: return
        val p = asking ?: return
        Perms.answered(c, place, p)
        onResult()
        next()
    }

    // Held while the app was away (Settings, another app, an ad): carry on once our screen is back in front.
    override fun onResume(owner: LifecycleOwner) { if (waiting) { waiting = false; next() } }

    private companion object {
        val ORDER = listOf(Perms.P.NOTIFICATION, Perms.P.PHONE_STATE, Perms.P.CONTACTS, Perms.P.SMS, Perms.P.CALL_LOG, Perms.P.CALLS)
        val REASK_ORDER = listOf(Perms.P.NOTIFICATION, Perms.P.PHONE_STATE, Perms.P.CONTACTS, Perms.P.SMS, Perms.P.CALL_LOG)
    }
}
