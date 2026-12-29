package com.contacts.phone.sms.call.blocker.ui.common

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdConfig

/**
 * Permission checks, the system pages that grant special access, and where the app asks each permission by itself (the
 * reference app's model), from RC `perm_placement` in the ad config, e.g.
 * `{"notification": "splash,language,onboarding,home", "phone_state": "splash,home", "contacts": "home", ...}`.
 * Places: `splash`, `language`, `onboarding`, `home`, `callerid` (Caller ID turned on), or `off`; a missing key = [DEFAULTS].
 * `overlay` and `fsi` are special access (the access page, which opens their Settings switch), only at `home` and `callerid`.
 * Each place asks a runtime permission at most once, and nothing asks one again after [MAX_ASKS] asks or refusals; the app never
 * sends the user to App info for one. Special access has no such limit: each place asks it once per app open until it is on
 * (RC `perm_special_max` > 0 caps the total). The call-screening role (default Caller ID app) has no limit either.
 */
object Perms {
    val CONTACTS = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
    val CALL_LOG = arrayOf(Manifest.permission.READ_CALL_LOG)
    /** One dialog; the numbers half only lets [Intents.canVideo] read what the SIM supports. */
    val PHONE_STATE: Array<String> = if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS) else arrayOf(Manifest.permission.READ_PHONE_STATE)
    /** Caller ID: ringing number + placing calls. */
    val PHONE = PHONE_STATE + arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.CALL_PHONE)
    val NOTIFICATIONS: Array<String> = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()

    /** SMS sender names and spam alerts: read the inbox, see new texts. */
    val SMS = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)

    /** One ask: its RC key and the runtime permissions of its system dialog ([special] = a Settings switch instead). */
    enum class P(val key: String, val perms: Array<String>, val special: Boolean = false) {
        NOTIFICATION("notification", NOTIFICATIONS),
        PHONE_STATE("phone_state", Perms.PHONE_STATE),
        CONTACTS("contacts", Perms.CONTACTS),
        CALL_LOG("call_log", Perms.CALL_LOG),
        // Messages tab and new-text alerts; one dialog covers both (same SMS group).
        SMS("sms", Perms.SMS),
        CALLS("call_phone", arrayOf(Manifest.permission.CALL_PHONE)),
        OVERLAY("overlay", emptyArray(), true),
        FSI("fsi", emptyArray(), true);

        val runtime get() = perms.isNotEmpty()
    }

    const val SPLASH = "splash"
    const val LANGUAGE = "language"
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val CALLER_ID = "callerid"
    /** The full-screen first-run pages (fsi, overlay, sms); their order comes from RC `onboarding_flow.order`. */
    const val FIRST_RUN = "first_run"
    internal const val MAX_ASKS = 2

    val DEFAULTS = mapOf(
        "notification" to "splash,language,onboarding,home", "phone_state" to "splash,language,onboarding,home",
        "contacts" to "home", "call_log" to "home", "call_phone" to "home",
        // Off by default: SMS is asked when the user opens Messages; RC `"sms": "home"` adds it to Home's asks.
        "sms" to "off", "overlay" to "callerid,home", "fsi" to "callerid,home",
    )

    /** Pure: the places in RC [value] for [key] ([DEFAULTS] when blank; `off` anywhere = nowhere). */
    internal fun places(value: String?, key: String): Set<String> {
        val v = value.orEmpty().ifBlank { DEFAULTS[key].orEmpty() }
        val set = v.lowercase().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        return if ("off" in set) emptySet() else set
    }

    /** Pure: whether [place] may ask a permission that was asked [asks] times and already at [askedAt]. */
    internal fun mayAsk(asks: Int, askedAt: Set<String>, place: String) = asks < MAX_ASKS && place !in askedAt

    /** Pure: the same for special access: once per app open at each place, [max] times in all (0 = no limit). */
    internal fun mayAskSpecial(asks: Int, max: Int, askedThisOpen: Boolean) = !askedThisOpen && (max <= 0 || asks < max)

    private val askedThisOpen = mutableSetOf<String>()

    /** The app was opened anew (MainActivity created, not restored): special access may be asked again. */
    fun newOpen() = askedThisOpen.clear()

    private fun mayAsk(c: Context, p: P, place: String) =
        if (p.special) mayAskSpecial(asks(c, p), AdConfig.int(c, "perm_special_max", 0), "${p.key}@$place" in askedThisOpen)
        else mayAsk(asks(c, p), askedAt(c, p), place) && !deniedTwice(c, p)

    /**
     * RC `perm_allow`: what each tab's Allow button asks, in order, e.g. `{"recents":"call_log,contacts,sms,overlay"}`.
     * A permission left out is not asked; `off` asks nothing; a missing tab uses [ALLOW_DEFAULTS]. `overlay` = the access page, last.
     */
    val ALLOW_DEFAULTS = mapOf(
        "recents" to "call_log,contacts,sms,overlay",
        "contacts" to "contacts,call_log,sms,overlay",
        "sms" to "sms,contacts,call_log,overlay",
    )

    /** Pure: the permissions in RC [value] for [tab] ([ALLOW_DEFAULTS] when blank), unknown names and repeats dropped. */
    internal fun allowOrder(value: String?, tab: String): List<P> {
        val names = value.orEmpty().ifBlank { ALLOW_DEFAULTS[tab].orEmpty() }.lowercase().split(',').map { it.trim() }
        return if ("off" in names) emptyList() else names.mapNotNull { n -> P.entries.firstOrNull { it.key == n } }.distinct()
    }

    fun allowOrder(c: Context, tab: String) = allowOrder(AdConfig.obj(c, "perm_allow")?.optString(tab), tab)

    /** RC `perm_reask`: `{"banner":true,"home":true}`; a missing key = on. */
    fun reaskOn(c: Context, key: String) = AdConfig.obj(c, "perm_reask")?.optBoolean(key, true) ?: true

    fun granted(c: Context, perms: Array<String>) = perms.all { ContextCompat.checkSelfPermission(c, it) == PackageManager.PERMISSION_GRANTED }

    fun granted(c: Context, p: P) = when (p) {
        P.OVERLAY -> overlay(c)
        P.FSI -> fsi(c)
        else -> granted(c, p.perms)
    }

    /** Whether RC `perm_placement` puts [p] at [place] (the asked-limits aside). */
    fun placedAt(c: Context, p: P, place: String) = place in places(AdConfig.obj(c, "perm_placement")?.optString(p.key), p.key)

    /** What the app still lacks of the five it works best with (the banner and the re-asks use this). */
    fun missing(c: Context) = listOf(P.NOTIFICATION, P.PHONE_STATE, P.CONTACTS, P.CALL_LOG, P.OVERLAY).filter { !granted(c, it) }

    /** What the banner may still ask: [missing] minus runtime permissions denied twice. */
    fun pending(c: Context) = missing(c).filter { !deniedTwice(c, it) }

    /** What [place] asks now ([special] access or runtime): placed there by RC, not granted, within the ask limits. */
    fun due(c: Context, place: String, special: Boolean = false): List<P> {
        val block = AdConfig.obj(c, "perm_placement")
        return P.entries.filter { p ->
            p.special == special && (special || p.runtime) && place in places(block?.optString(p.key), p.key) && !granted(c, p) && mayAsk(c, p, place)
        }
    }

    /** Whether the first-run page for [p] should show: not granted, within the ask limits. */
    fun pageDue(c: Context, p: P) = !granted(c, p) && mayAsk(c, p, FIRST_RUN)

    /** What [place] holds that needs no ask: already granted, or not needed on this Android version. */
    fun bypassed(c: Context, place: String): List<Pair<P, String>> {
        val block = AdConfig.obj(c, "perm_placement")
        return P.entries.filter { !it.special && place in places(block?.optString(it.key), it.key) && granted(c, it) }
            .map { it to if (it.perms.isEmpty()) "not_needed" else "already_granted" }
    }

    /** Counts this ask for every permission in [ps], at [place]. */
    fun asked(c: Context, place: String, ps: List<P>) = prefs(c).edit {
        ps.forEach { p -> putInt("n_${p.key}", asks(c, p) + 1); putStringSet("at_${p.key}", askedAt(c, p) + place); askedThisOpen += "${p.key}@$place" }
    }

    /** "Display over other apps" (caller card and after-call screen). */
    fun overlay(c: Context) = Settings.canDrawOverlays(c)

    /** The system switch for display-over-apps, on this app's own row. */
    fun overlaySettings(c: Context) = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}"))

    fun sms(c: Context) = granted(c, SMS)

    /** Full-screen alerts (caller card on the lock screen); Android 14+ lets the user turn it off. */
    fun fsi(c: Context) = Build.VERSION.SDK_INT < 34 || c.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    /** The system switch for full-screen alerts (Android 14+), on this app's own row. */
    fun fsiSettings(c: Context) = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.fromParts("package", c.packageName, null))

    /**
     * Before a tap asks for [ps]: true, with a short message, when one that is still off was refused twice. The caller then
     * neither shows the system dialog nor opens Settings.
     */
    fun blocked(c: Context, place: String, vararg ps: P): Boolean {
        val no = ps.filter { !granted(c, it) && deniedTwice(c, it) }.ifEmpty { return false }
        no.forEach { Analytics.perm(c, "bypassed", it.key, place, "denied_twice") }
        Toast.makeText(c, R.string.home_perm_blocked, Toast.LENGTH_SHORT).show()
        return true
    }

    /** The system dialog for [ps] was answered: logs each and counts the refusals. */
    fun answered(c: Context, place: String, vararg ps: P) = ps.forEach { p ->
        if (granted(c, p)) Analytics.perm(c, "granted", p.key, place) else { denied(c, p); Analytics.perm(c, "denied", p.key, place) }
    }

    /** Counts a refusal of [p]; after two, nothing in the app asks for it again. */
    private fun denied(c: Context, p: P) = prefs(c).edit { putInt("deny_${p.key}", prefs(c).getInt("deny_${p.key}", 0) + 1) }
    fun deniedTwice(c: Context, p: P) = p.runtime && prefs(c).getInt("deny_${p.key}", 0) >= 2

    private fun prefs(c: Context) = c.getSharedPreferences("perm_asks", Context.MODE_PRIVATE)
    private fun asks(c: Context, p: P) = prefs(c).getInt("n_${p.key}", 0)
    private fun askedAt(c: Context, p: P) = prefs(c).getStringSet("at_${p.key}", emptySet()).orEmpty()
}
