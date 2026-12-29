package com.contacts.phone.sms.call.blocker

import android.content.Context
import android.os.Bundle
import androidx.core.content.edit
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * The one place events are logged: snake_case, `first_` while the first session lasts (until Home opens), 40 characters max.
 * Generic ad funnel, marketing events and SDK events are never prefixed ([plain]). Only fixed identifiers go in params, never personal data.
 */
object Analytics {
    private const val PREFS = "analytics"
    private const val FIRST_DONE = "first_session_done"
    private val bad = Regex("[^a-z0-9_]")
    private val plain = setOf(
        "ad_request", "ad_load_success", "ad_load_failed", "ad_show", "ad_show_failed", "ad_no_show", "ad_click", "ad_impression",
        "ad_imp", "ad_missed", "ad_close", "ad_reward_earned", "ad_reward_cancelled",
    )

    @Volatile private var firstSession: Boolean? = null
    @Volatile private var appCtx: Context? = null

    /** Fires [event] once per install (marketing events never repeat). */
    fun once(c: Context, event: String) {
        val p = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getBoolean("once_$event", false)) return
        p.edit { putBoolean("once_$event", true) }
        log(c, event)
    }

    /** Every cold start: `retained_d7` / `retained_d30` on the 7th / 30th calendar day after the first open. */
    fun launch(c: Context) {
        appCtx = c.applicationContext
        val p = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = java.time.LocalDate.now().toEpochDay()
        val first = p.getLong("first_day", 0L).takeIf { it > 0 } ?: today.also { p.edit { putLong("first_day", it); putLong("first_at", System.currentTimeMillis()) } }
        when (today - first) { 7L -> once(c, "retained_d7"); 30L -> once(c, "retained_d30") }
    }

    /** First-open time in ms, the start of the revenue day windows. Installs from before `first_at` kept only the day: its local midnight. */
    fun installedAt(c: Context): Long {
        val p = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.getLong("first_at", 0L).takeIf { it > 0 }?.let { return it }
        val day = p.getLong("first_day", 0L).takeIf { it > 0 } ?: return System.currentTimeMillis()
        return java.time.LocalDate.ofEpochDay(day).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    /** Hours since first open, for "within 24 h" marketing events. */
    fun withinFirstDay(c: Context): Boolean =
        java.time.LocalDate.now().toEpochDay() - c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("first_day", 0L) <= 1

    private fun inFirst(c: Context): Boolean =
        firstSession ?: !c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(FIRST_DONE, false).also { firstSession = !it }

    /** Call when Home is created: the first session is over. */
    fun endFirstSession(c: Context) {
        if (!inFirst(c)) return
        firstSession = false
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(FIRST_DONE, true) }
    }

    /** Firebase caps names at 40: over that, "interstitial" becomes "inter" before cutting, so "_show" / "_close" survive. */
    /** Names the dashboard needs exactly as written (capitals, no `first_`): never lowercased or prefixed. */
    private val exact = setOf("CBS_Activated", "CBS_Deactivated")

    internal fun name(raw: String, first: Boolean, prefix: Boolean = true): String = if (raw in exact) raw else
        ((if (first && prefix) "first_" else "") + raw.lowercase().replace(bad, "_"))
            .let { if (it.length > 40) it.replace("interstitial", "inter") else it }.take(40)

    /** The last screen that logged `<screen>_open`; [action] events carry it as `screen`. */
    @Volatile var screen = ""
        private set

    /** A user action, tagged with the screen it came from. */
    fun action(c: Context, event: String, vararg params: Pair<String, Any?>) = log(c, event, "screen" to screen, *params)

    fun log(c: Context, event: String, vararg params: Pair<String, Any?>) = runCatching {
        val ctx = c.applicationContext
        val b = Bundle()
        params.forEach { (k, v) ->
            when (v) {
                is Int -> b.putLong(k, v.toLong()); is Long -> b.putLong(k, v); is Double -> b.putDouble(k, v)
                is Boolean -> b.putString(k, v.toString()); null -> Unit
                else -> b.putString(k, v.toString().take(100))
            }
        }
        if (event.endsWith("_open") && event != "notification_open") {
            screen = event.removeSuffix("_open")
            if (firebaseOn(ctx)) FirebaseCrashlytics.getInstance().setCustomKey("screen", screen)
        }
        if (!firebaseOn(ctx)) return@runCatching
        FirebaseAnalytics.getInstance(ctx).logEvent(name(event, inFirst(ctx), prefix = event !in plain && !marketing(event)), b)
    }

    private fun marketing(e: String) = e.startsWith("ad_rev_") || e == "ad_paid" || e.startsWith("d1_") || e.startsWith("d7_") || e.startsWith("retained_") ||
        e == "total_ads_revenue_100" || e == "perm_all_granted" || e == "core_user_d0" || e == "default_app_set" || e.startsWith("app_") ||
        e.startsWith("rc_") || e.startsWith("migration_") || e.startsWith("notification_") || e.startsWith("fsi_") || e.startsWith("onboarding_") || e.startsWith("aftercall_") || e.startsWith("call_") || e == "splash_rc_wait_timeout" || e == "consent_result" || e.startsWith("review_") || e.startsWith("update_") || e == "onboarding_fallback"

    private val abbr = mapOf("notification" to "notif", "phone_state" to "phone", "call_phone" to "call")
    private val specPhase = mapOf("shown" to "show", "granted" to "allow", "denied" to "deny", "bypassed" to "bypass",
        "settings_opened" to "settings_open", "returned_denied" to "deny", "hint_shown" to "hint_show")

    /** Approved screen values for a permission asked at [place]. */
    fun permScreen(place: String) = when (place) {
        "splash" -> "splash"; "home" -> "home"; "callerid" -> "settings"; else -> "permission_screen"
    }

    /**
     * Permission step: the rulebook event `permission_<phase>` (permission, screen, bypass_reason) plus the dashboard's
     * `<screen>_<perm>_perm_<phase>`. Phases: shown, granted, denied, bypassed, hint_shown, settings_opened, returned_denied.
     */
    fun perm(c: Context, phase: String, permission: String, place: String, bypassReason: String? = null) {
        val screen = permScreen(place)
        log(c, "permission_$phase", "permission" to permission, "screen" to screen, "bypass_reason" to bypassReason)
        log(c, "${place.removeSuffix("_screen")}_${abbr[permission] ?: permission}_perm_${specPhase.getValue(phase)}")
    }

    /** A caught error in a critical flow (ad loading, RC parsing) as a non-fatal. */
    fun nonFatal(where: String, t: Throwable? = null) = runCatching {
        if (!firebaseOn(appCtx ?: return@runCatching)) return@runCatching
        // `where` is a fixed code like "ad_load_failed:inter:3"; no user data.
        FirebaseAnalytics.getInstance(appCtx ?: return@runCatching).logEvent("app_error", Bundle().apply { putString("where", where.take(100)); putString("error_type", t?.javaClass?.simpleName ?: "handled") })
        FirebaseCrashlytics.getInstance().apply { log(where); recordException(t ?: IllegalStateException(where)) }
    }

    /** Firebase runs only when app/google-services.json for this package was in the build. */
    fun firebaseOn(c: Context) = com.google.firebase.FirebaseApp.getApps(c).isNotEmpty()

    fun setSegment(c: Context, paid: Boolean) = runCatching {
        if (!firebaseOn(c)) return@runCatching
        FirebaseAnalytics.getInstance(c.applicationContext).setUserProperty("segment", if (paid) "paid" else "organic")
        FirebaseCrashlytics.getInstance().setCustomKey("segment", if (paid) "paid" else "organic")
    }
}
