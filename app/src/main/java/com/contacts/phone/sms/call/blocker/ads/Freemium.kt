package com.contacts.phone.sms.call.blocker.ads

import android.app.Activity
import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject
import java.time.LocalDate

/** Counters that reset at midnight: RC `freemium.reset` "utc_midnight", else the phone's own. */
private class Daily(c: Context, name: String) {
    private val p = c.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
    init {
        val utc = AdConfig.obj(c, "freemium")?.optString("reset").equals("utc_midnight", true)
        val today = (if (utc) LocalDate.now(java.time.ZoneOffset.UTC) else LocalDate.now()).toString()
        if (p.getString("day", null) != today) p.edit { clear(); putString("day", today) }
    }
    fun int(k: String) = p.getInt(k, 0)
    fun add(k: String, by: Int = 1) = p.edit { putInt(k, int(k) + by) }
    fun set(k: String) = p.getStringSet(k, emptySet()).orEmpty()
    fun put(k: String, v: String) = p.edit { putStringSet(k, set(k) + v) }
}

private fun freemium(c: Context): JSONObject? = AdConfig.obj(c, "freemium")?.takeIf { it.optBoolean("enabled", false) }

/**
 * Ad-free time (`freemium.ad_free_sessions {enabled, max_sessions_per_day, progress_keep_minutes, block, tiers
 * [{id, minutes, rewards, badge}], end_warning_seconds}`): watch a tier's rewarded ads, then the formats in `block` stay off for
 * its minutes. `end_warning_seconds` (0 = none): a toast that long before the end, once, while the app is open.
 */
object AdFree {
    data class Tier(val id: String, val minutes: Int, val rewards: Int, val badge: String)

    private const val PREFS = "ad_free"
    private fun p(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun cfg(c: Context) = freemium(c)?.optJSONObject("ad_free_sessions")?.takeIf { it.optBoolean("enabled", false) }

    fun until(c: Context) = p(c).getLong("until", 0L)
    fun active(c: Context) = until(c) > System.currentTimeMillis()

    fun blocks(c: Context, format: String): Boolean {
        if (!active(c)) return false
        val list = cfg(c)?.optJSONArray("block") ?: return true
        return (0 until list.length()).any { list.optString(it).equals(format, true) }
    }

    fun tiers(c: Context): List<Tier> {
        val arr = cfg(c)?.optJSONArray("tiers") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Tier(o.optString("id").ifBlank { "t$i" }, o.optInt("minutes"), o.optInt("rewards", 1).coerceAtLeast(1), o.optString("badge"))
                .takeIf { it.minutes > 0 }
        }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Arms the end-of-session toast on [activity] (on resume, and when a session starts); [disarm] on pause. */
    fun armWarning(activity: Activity) {
        disarm()
        val secs = cfg(activity)?.optInt("end_warning_seconds", 0) ?: 0
        val end = until(activity)
        val now = System.currentTimeMillis()
        if (secs <= 0 || end <= now || p(activity).getLong("warned", 0L) == end) return
        main.postDelayed({
            if (activity.isFinishing || !active(activity)) return@postDelayed
            p(activity).edit { putLong("warned", end) }
            val mins = ((end - System.currentTimeMillis() + 59_999) / 60_000).toInt().coerceAtLeast(1)
            android.widget.Toast.makeText(activity, activity.getString(com.contacts.phone.sms.call.blocker.R.string.set_ad_status, mins), android.widget.Toast.LENGTH_LONG).show()
        }, (end - secs * 1000L - now).coerceAtLeast(0))
    }

    fun disarm() = main.removeCallbacksAndMessages(null)

    /** Settings shows "Ad-free time" when ads run and a tier is set. */
    fun offered(c: Context) = AdConfig.adsOn(c) && tiers(c).isNotEmpty()

    fun sessionsLeft(c: Context): Int {
        val max = cfg(c)?.optInt("max_sessions_per_day", 0) ?: 0
        return if (max <= 0) Int.MAX_VALUE else (max - Daily(c, "ad_free_day").int("sessions")).coerceAtLeast(0)
    }

    /** Ads watched toward [tier]; kept for `progress_keep_minutes` after the last one. */
    fun progress(c: Context, tier: Tier): Int {
        val p = p(c)
        val keepMs = (cfg(c)?.optInt("progress_keep_minutes", 10) ?: 10) * 60_000L
        if (p.getString("tier", null) != tier.id || System.currentTimeMillis() - p.getLong("at", 0) > keepMs) return 0
        return p.getInt("count", 0)
    }

    /** Plays one rewarded ad toward [tier]; the session starts when its count is reached. [done] gets the new count. */
    fun watch(activity: Activity, tier: Tier, done: (Int) -> Unit) {
        if (sessionsLeft(activity) == 0) return done(progress(activity, tier))
        com.contacts.phone.sms.call.blocker.Analytics.action(activity, "ad_free_watch_click", "tier" to tier.id, "progress" to progress(activity, tier))
        Rewarded.show(activity, placement = "freemium") { r ->
            if (r != Rewarded.Result.EARNED) return@show done(progress(activity, tier))
            val n = progress(activity, tier) + 1
            if (n >= tier.rewards) {
                p(activity).edit {
                    putLong("until", maxOf(until(activity), System.currentTimeMillis()) + tier.minutes * 60_000L)
                    remove("tier"); remove("count")
                }
                armWarning(activity)
                Daily(activity, "ad_free_day").add("sessions")
                com.contacts.phone.sms.call.blocker.Analytics.action(activity, "ad_free_unlocked", "tier" to tier.id, "minutes" to tier.minutes, "ads_watched" to n)
            } else {
                p(activity).edit { putString("tier", tier.id); putInt("count", n); putLong("at", System.currentTimeMillis()) }
            }
            done(if (n >= tier.rewards) 0 else n)
        }
    }
}
