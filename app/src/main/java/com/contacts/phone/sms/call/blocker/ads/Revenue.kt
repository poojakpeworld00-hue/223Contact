package com.contacts.phone.sms.call.blocker.ads

import android.content.Context
import android.os.Bundle
import androidx.core.content.edit
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.di.container
import com.google.android.gms.ads.AdValue
import com.google.android.gms.ads.ResponseInfo
import com.google.firebase.analytics.FirebaseAnalytics
import java.util.concurrent.TimeUnit

/**
 * Paid-event logging for every format: AdMob is not linked to Firebase, so `ad_impression` with its paid value is always sent
 * from here. Never link the two: Firebase would then log it too and revenue would double.
 * Every paid event also adds to the revenue totals that drive the marketing thresholds (`ad_rev_d0_002`, `total_ads_revenue_100`, …).
 */
object Revenue {
    private const val PREFS = "revenue"

    // LOCKED: ad_impression and its paid value must never change. checkAdImpression (app/build.gradle.kts) stops every build if it does.
    fun paid(c: Context, value: AdValue, format: String, unit: String?, info: ResponseInfo?, placement: String) = runCatching {
        val usd = value.valueMicros / 1_000_000.0
        val params = Bundle().apply {
            putString(FirebaseAnalytics.Param.AD_PLATFORM, "admob")
            putString(FirebaseAnalytics.Param.AD_SOURCE, info?.loadedAdapterResponseInfo?.adSourceName?.takeIf { it.isNotBlank() } ?: "AdMob Network")
            putString(FirebaseAnalytics.Param.AD_FORMAT, format)
            putString(FirebaseAnalytics.Param.AD_UNIT_NAME, unit.orEmpty())
            putDouble(FirebaseAnalytics.Param.VALUE, usd)
            putString(FirebaseAnalytics.Param.CURRENCY, value.currencyCode.ifBlank { "USD" })
            putString("segment", if (c.container.settings.marketingUser) "paid" else "organic")
            putInt("precision", value.precisionType)
            putString("placement", placement)
        }
        if (Analytics.firebaseOn(c)) FirebaseAnalytics.getInstance(c.applicationContext).logEvent(FirebaseAnalytics.Event.AD_IMPRESSION, params)
        // LOCK END
        // The same value under a custom name, with micros and precision, for the ad funnel.
        Analytics.log(
            c, "ad_paid", "format" to format, "placement" to placement, "ad_unit" to unit.orEmpty(), "value" to usd, "value_micros" to value.valueMicros,
            "currency" to value.currencyCode.ifBlank { "USD" }, "precision" to value.precisionType,
            "ad_source" to (info?.loadedAdapterResponseInfo?.adSourceName?.takeIf { it.isNotBlank() } ?: "AdMob Network"),
        )
        // Totals assume USD; AdMob reports the account currency, so other currencies are counted as-is.
        add(c, usd, System.currentTimeMillis(), Analytics.installedAt(c))
    }

    /** Adds [usd] to the totals and fires each threshold crossed, once per install. Day 0 / D1 / D7 count from [installedAt] (first open), not the first ad. */
    internal fun add(c: Context, usd: Double, now: Long, installedAt: Long) {
        if (usd <= 0) return
        val p = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val first = installedAt
        val total = p.getFloat("total", 0f) + usd.toFloat()
        val d0 = if (now - first <= TimeUnit.HOURS.toMillis(24)) p.getFloat("d0", 0f) + usd.toFloat() else p.getFloat("d0", 0f)
        p.edit { putFloat("total", total); putFloat("d0", d0) }
        fun once(event: String, reached: Boolean) {
            if (!reached || p.getBoolean("fired_$event", false)) return
            p.edit { putBoolean("fired_$event", true) }
            Analytics.log(c, event)
        }
        once("ad_rev_d0_002", d0 >= 0.02f)
        once("ad_rev_d0_010", d0 >= 0.10f)
        once("total_ads_revenue_100", total >= 1.0f)
        val day = TimeUnit.MILLISECONDS.toDays(now - first)
        once("d1_retained_rev_005", day >= 1 && total >= 0.05f)
        once("d7_retained_rev_010", day >= 7 && total >= 0.10f)
        once("d7_retained_rev_050", day >= 7 && total >= 0.50f)
    }
}
