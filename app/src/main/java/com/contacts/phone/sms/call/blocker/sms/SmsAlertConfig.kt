package com.contacts.phone.sms.call.blocker.sms

import android.content.Context
import androidx.core.content.edit
import com.contacts.phone.sms.call.blocker.ads.AdConfig
import com.contacts.phone.sms.call.blocker.call.AfterCallConfig

/**
 * RC `sms_alert` of the ad config: `{ "show": true, "unlocked": true, "after_hours": 0, "lookup": true, "ad": true, "ad_locked": false }`.
 * `unlocked` = the card over apps while the phone is in use (locked phones always get the full-screen notification);
 * `after_hours` = hours after install before the first card, then every message (0 = from the start).
 * `show` off = no alert at all; `lookup` = ask the caller-ID server for an unsaved number's name / spam verdict;
 * `ad` = the ad (placement "SmsAlert", picked by `inapp_flow.SmsAlert.bottom_ad`, ids from its `native` / `banner`) on the card while the phone is unlocked;
 * `ad_locked` = also on the locked display (off by default: Play's lock-screen policy does not allow ads there).
 */
object SmsAlertConfig {
    const val SCREEN = "SmsAlert"
    private fun o(c: Context) = AdConfig.obj(c, "sms_alert")

    private fun prefs(c: Context) = c.getSharedPreferences("sms_alert", Context.MODE_PRIVATE)

    fun show(c: Context) = o(c)?.optBoolean("show", true) != false
    fun unlocked(c: Context) = o(c)?.optBoolean("unlocked", true) != false
    private fun afterHours(c: Context) = (o(c)?.optInt("after_hours", 0) ?: 0).coerceAtLeast(0)
    fun due(c: Context, now: Long = System.currentTimeMillis()) = AfterCallConfig.due(now, AfterCallConfig.installedAt(c), afterHours(c))
    fun markShown(c: Context) = prefs(c).edit { putLong("last_shown", System.currentTimeMillis()) }
    fun lookup(c: Context) = o(c)?.optBoolean("lookup", true) != false
    fun ad(c: Context, locked: Boolean) = if (locked) o(c)?.optBoolean("ad_locked", false) == true else o(c)?.optBoolean("ad", true) != false
}
