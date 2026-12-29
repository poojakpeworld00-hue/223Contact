package com.contacts.phone.sms.call.blocker.ads

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import androidx.core.net.toUri
import com.contacts.phone.sms.call.blocker.R

/**
 * House ads (`IsCustomADS`, `custom_ads [{icon, title, description, bannerImage, buttonText, link}]`, `custom_link_mode`
 * random / in turn, `DirectLink` for an empty link): shown when Google has nothing for an interstitial, banner or native.
 * The card itself is [AdSlots.houseView].
 */
data class House(val icon: String, val title: String, val description: String, val image: String, val button: String, val link: String)

object HouseAds {
    fun list(c: Context): List<House> {
        val arr = AdConfig.root(c).optJSONArray("custom_ads") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            House(o.optString("icon"), o.optString("title"), o.optString("description"), o.optString("bannerImage"),
                o.optString("buttonText").ifBlank { c.getString(R.string.ads_open) }, o.optString("link")).takeIf { it.title.isNotBlank() }
        }
    }

    /** House ads need no consent (no ad network), but follow `IsAdsON`. */
    fun on(c: Context) = AdConfig.bool(c, "IsAdsON") && AdConfig.bool(c, "IsCustomADS") && list(c).isNotEmpty()

    /** The next house ad to show in [placement] (random with `custom_link_mode: random`, else in turn); picking it counts as its `ad_show`. */
    fun pick(c: Context, placement: String): House? {
        val all = list(c).ifEmpty { return null }
        val h = if (AdConfig.str(c, "custom_link_mode").equals("random", true)) all.random() else {
            val p = c.getSharedPreferences("ad_counters", Context.MODE_PRIVATE)
            val i = p.getInt("house_turn", 0)
            p.edit { putInt("house_turn", i + 1) }
            all[Math.floorMod(i, all.size)]
        }
        Ads.ev(c, "ad_show", "house", placement)
        return h
    }

    fun open(activity: Activity, h: House, placement: String) {
        val url = h.link.ifBlank { AdConfig.str(activity, "DirectLink") }.ifBlank { "https://play.google.com/store/apps/details?id=${activity.packageName}" }
        Ads.skipNextAppOpen = true
        Ads.ev(activity, "ad_click", "house", placement)
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
    }
}
