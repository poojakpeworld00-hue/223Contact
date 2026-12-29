package com.contacts.phone.sms.call.blocker.ui.common

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.contacts.phone.sms.call.blocker.ads.AdConfig

/**
 * Permission checks, the system pages that grant special access, and where the app asks each permission by itself (the
 * reference app's model), from RC `perm_placement` in the ad config, e.g.
 * `{"notification": "splash,language,onboarding,home", "phone_state": "splash,home", "contacts": "home", ...}`.
 * Places: `splash`, `language`, `onboarding`, `home`, `callerid` (Caller ID turned on), or `off`; a missing key = [DEFAULTS].
 * `overlay` and `fsi` are special access (the access page, which opens their Settings switch), only at `home` and `callerid`.
 * Each place asks a permission at most once, and each permission is asked at most [MAX_ASKS] times in all. Runtime asks
 * never open the Settings page by themselves.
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

    /** What [place] asks now ([special] access or runtime): placed there by RC, not granted, not yet asked there, asked fewer than [MAX_ASKS] times. */
    fun due(c: Context, place: String, special: Boolean = false): List<P> {
        val block = AdConfig.obj(c, "perm_placement")
        return P.entries.filter { p ->
            p.special == special && (special || p.runtime) && place in places(block?.optString(p.key), p.key) && !granted(c, p) && mayAsk(asks(c, p), askedAt(c, p), place)
        }
    }

    /** Whether the first-run page for [p] should show: not granted, within the ask limits. */
    fun pageDue(c: Context, p: P) = !granted(c, p) && mayAsk(asks(c, p), askedAt(c, p), FIRST_RUN)

    /** What [place] holds that needs no ask: already granted, or not needed on this Android version. */
    fun bypassed(c: Context, place: String): List<Pair<P, String>> {
        val block = AdConfig.obj(c, "perm_placement")
        return P.entries.filter { !it.special && place in places(block?.optString(it.key), it.key) && granted(c, it) }
            .map { it to if (it.perms.isEmpty()) "not_needed" else "already_granted" }
    }

    /** Counts this ask for every permission in [ps], at [place]. */
    fun asked(c: Context, place: String, ps: List<P>) = prefs(c).edit {
        ps.forEach { p -> putInt("n_${p.key}", asks(c, p) + 1); putStringSet("at_${p.key}", askedAt(c, p) + place) }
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

    /** Counts a refusal of [p]; after two, nothing in the app asks for it again by itself. */
    fun denied(c: Context, p: P) = prefs(c).edit { putInt("deny_${p.key}", prefs(c).getInt("deny_${p.key}", 0) + 1) }
    fun deniedTwice(c: Context, p: P) = p.runtime && prefs(c).getInt("deny_${p.key}", 0) >= 2

    /** App info, where a permission refused for good can still be turned on (only on the user's own tap). */
    fun appSettings(c: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", c.packageName, null))

    private fun prefs(c: Context) = c.getSharedPreferences("perm_asks", Context.MODE_PRIVATE)
    private fun asks(c: Context, p: P) = prefs(c).getInt("n_${p.key}", 0)
    private fun askedAt(c: Context, p: P) = prefs(c).getStringSet("at_${p.key}", emptySet()).orEmpty()
}
