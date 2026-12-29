package com.contacts.phone.sms.call.blocker.call

import android.content.Context
import androidx.core.content.edit
import com.contacts.phone.sms.call.blocker.ads.AdConfig

/**
 * The call-back screen's remote switches (reference AfterCallConfig). `after_call` of the ad config:
 * `show` (on unless false), `type` (n / b / nb / bn; else `inapp_flow.AfterCallActivity.bottom_ad`: banner / native / nb / bn),
 * `after_hours` (hours after install before the first screen, then every call; default 0 = from the start), locked phone: the screen opens
 * over the lock screen (no notification). Ad ids come from `inapp_flow.AfterCallActivity.native.id` / `.banner.id`.
 */
object AfterCallConfig {
    private const val PREFS = "after_call"
    private fun o(c: Context) = AdConfig.obj(c, "after_call")

    fun show(c: Context) = o(c)?.optBoolean("show", true) != false
    fun type(c: Context): String {
        val own = o(c)?.optString("type")?.trim()?.lowercase().orEmpty()
        val flow = AdConfig.obj(c, "inapp_flow", "AfterCallActivity")?.optString("bottom_ad")?.trim()?.lowercase().orEmpty()
        return when (own.ifEmpty { flow }) { "banner", "b" -> "b"; "native", "n" -> "n"; "bn" -> "bn"; else -> "nb" }
    }
    /** The call-back banner is always an inline adaptive banner up to 300 dp tall. */
    @Suppress("UNUSED_PARAMETER") fun bannerMaxH(c: Context) = 300
    fun afterHours(c: Context) = (o(c)?.optInt("after_hours", 0) ?: 0).coerceAtLeast(0)

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** False until [afterHours] have passed since install. */
    fun due(c: Context, now: Long = System.currentTimeMillis()) = due(now, installedAt(c), afterHours(c))
    fun markShown(c: Context) = prefs(c).edit { putLong("last_shown", System.currentTimeMillis()) }

    /** RC `caller_popup.after_hours`: hours after install before incoming-call cards start (default 0 = from the start). */
    fun popupDue(c: Context, now: Long = System.currentTimeMillis()) =
        due(now, installedAt(c), (com.contacts.phone.sms.call.blocker.ads.AdConfig.obj(c, "caller_popup")?.optInt("after_hours", 0) ?: 0).coerceAtLeast(0))
    fun markPopupShown(c: Context) = prefs(c).edit { putLong("popup_last_shown", System.currentTimeMillis()) }

    /** The ad for this screen: "n" or "b". An alternating type flips from the one shown last. */
    fun nextAd(c: Context): String = pick(type(c), prefs(c).getString("last_ad", "").orEmpty())
    fun markAd(c: Context, kind: String) = prefs(c).edit { putString("last_ad", kind) }

    /** `after_hours` counts from install: nothing in the first N hours, then every time with no gap. */
    fun installedAt(c: Context) = runCatching { c.packageManager.getPackageInfo(c.packageName, 0).firstInstallTime }.getOrDefault(0L)

    internal fun due(now: Long, since: Long, hours: Int) = hours <= 0 || since <= 0 || now - since >= hours * 3_600_000L
    internal fun pick(type: String, last: String) = when (type) {
        "n" -> "n"
        "b" -> "b"
        "bn" -> if (last == "b") "n" else "b"
        else -> if (last == "n") "b" else "n" // nb, and anything unknown
    }
}
