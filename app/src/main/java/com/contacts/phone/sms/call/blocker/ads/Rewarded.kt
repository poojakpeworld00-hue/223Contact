package com.contacts.phone.sms.call.blocker.ads

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import com.contacts.phone.sms.call.blocker.R
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback

/**
 * Rewarded ads (`googleRewarded`, `RewardedAds`, `rewarded {nofill_mode, nofill_cooldown_sec, nofill_backoff,
 * nofill_cooldown_max_sec, max_retries}`), as in GPSFinder: the user is never stuck behind an ad that cannot come.
 * Ads off, offline, or no fill in "free" mode → [Result.EARNED] without an ad; "wait" mode → [Result.UNAVAILABLE] until
 * the cooldown ends. With `adOnly` (Number Lookup's names and details) the reward is given for a watched ad and nothing else:
 * no ad → [Result.UNAVAILABLE]. Each ad unit has its own ready ad, load and cooldown. Ad-free sessions do not block rewarded ads (they are how the user earns them).
 */
object Rewarded {
    enum class Result { EARNED, CANCELLED, UNAVAILABLE }

    private const val LOAD_CAP_MS = 8_000L

    private class Slot {
        var ad: RewardedAd? = null
        var loading = false
        val waiting = mutableListOf<(Boolean) -> Unit>()
        var cooldownUntil = 0L
        var cooldownSec = 0
        fun inCooldown() = SystemClock.elapsedRealtime() < cooldownUntil
        fun flush(ok: Boolean) = waiting.toList().also { waiting.clear() }.forEach { it(ok) }
    }

    private val slots = mutableMapOf<String, Slot>()
    private fun slot(c: Context, id: String) = slots.getOrPut(unit(c, id)) { Slot() }

    private fun cfg(c: Context) = AdConfig.obj(c, "rewarded")
    private fun unit(c: Context, id: String = "") = id.ifBlank { AdConfig.str(c, "googleRewarded") }

    /** Off when ads are off, `RewardedAds` is "false" or there is no unit. */
    fun on(c: Context, id: String = "") = AdConfig.adsOn(c) && AdConfig.str(c, "RewardedAds") != "false" && unit(c, id).isNotBlank()

    fun preload(c: Context, id: String = "") {
        val s = slot(c, id)
        if (!on(c, id) || s.ad != null || s.loading || s.inCooldown()) return
        s.loading = true
        val u = unit(c, id)
        Ads.ev(c, "ad_request", "rewarded", "preload")
        RewardedAd.load(c.applicationContext, u, AdRequest.Builder().build(), object : RewardedAdLoadCallback() {
            override fun onAdLoaded(loaded: RewardedAd) {
                s.loading = false; s.ad = loaded; s.cooldownSec = 0
                Ads.loadResult(c, "rewarded", "preload", null)
                s.flush(true)
            }
            override fun onAdFailedToLoad(e: LoadAdError) {
                s.loading = false
                Ads.loadResult(c, "rewarded", "preload", e)
                if (e.code == AdRequest.ERROR_CODE_NO_FILL) startCooldown(c, s)
                s.flush(false)
            }
        })
    }

    /** No fill: no requests for `nofill_cooldown_sec`, doubled each time with `nofill_backoff` up to `nofill_cooldown_max_sec`. */
    private fun startCooldown(c: Context, s: Slot) {
        val o = cfg(c)
        val base = o?.optInt("nofill_cooldown_sec", 120) ?: 120
        val max = o?.optInt("nofill_cooldown_max_sec", 900) ?: 900
        s.cooldownSec = if (s.cooldownSec == 0 || o?.optBoolean("nofill_backoff", true) == false) base else (s.cooldownSec * 2).coerceAtMost(max)
        s.cooldownUntil = SystemClock.elapsedRealtime() + s.cooldownSec * 1000L
    }

    /** What the user gets when no ad can come: the reward ("free", default) or a "try again" ("wait"); never the reward with [adOnly]. */
    private fun noAd(activity: Activity, s: Slot, adOnly: Boolean): Result {
        if (adOnly) return Result.UNAVAILABLE
        if (cfg(activity)?.optString("nofill_mode")?.trim().equals("wait", true) && s.inCooldown()) {
            val left = ((s.cooldownUntil - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(1)
            Toast.makeText(activity, activity.getString(R.string.ads_no_video, left), Toast.LENGTH_SHORT).show()
            return Result.UNAVAILABLE
        }
        return Result.EARNED
    }

    /** Shows a rewarded ad (waiting up to 8 s for one, `max_retries` loads); [done] says whether the user earned the reward. */
    fun show(activity: Activity, id: String = "", placement: String = "reward", adOnly: Boolean = false, done: (Result) -> Unit) {
        val without = if (adOnly) Result.UNAVAILABLE else Result.EARNED
        if (!on(activity, id)) return done(without)
        val s = slot(activity, id)
        val missed = { reason: String -> Ads.ev(activity, "ad_missed", "rewarded", placement, "reason" to reason); noAd(activity, s, adOnly) }
        if (!Ads.online(activity)) return done(without).also { Ads.ev(activity, "ad_missed", "rewarded", placement, "reason" to "offline") }
        val ready = s.ad
        if (ready != null) return play(activity, s, ready, placement, adOnly, done)
        if (s.inCooldown()) return done(missed("cooldown"))
        val wait = Ads.spinner(activity)
        Ads.waiting++
        var answered = false
        val retries = (cfg(activity)?.optInt("max_retries", 2) ?: 2).coerceIn(0, 5)
        val answer = { r: Result? ->
            if (!answered) {
                answered = true
                Ads.waiting--
                runCatching { wait?.dismiss() }
                val loaded = s.ad
                if (r == null && loaded != null && !activity.isFinishing) play(activity, s, loaded, placement, adOnly, done) else done(r ?: missed("not_ready"))
            }
        }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ answer(null) }, LOAD_CAP_MS)
        fun attempt(left: Int) {
            s.waiting += { ok -> if (ok || left <= 0 || s.inCooldown()) answer(null) else attempt(left - 1) }
            preload(activity, id)
            if (!s.loading && s.ad == null) s.flush(false)
        }
        attempt(retries)
    }

    private fun play(activity: Activity, s: Slot, loaded: RewardedAd, placement: String, adOnly: Boolean, done: (Result) -> Unit) {
        if (!Ads.mayShow(activity)) return done(Result.UNAVAILABLE) // the ad stays ready for the next tap
        s.ad = null
        Ads.showing = true
        loaded.setOnPaidEventListener { Revenue.paid(activity, it, "rewarded", loaded.adUnitId, loaded.responseInfo, placement) }
        var earned = false
        var answered = false
        val answer = { r: Result -> if (!answered) { answered = true; done(r) } }
        loaded.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() { Ads.showing = true; Ads.ev(activity, "ad_show", "rewarded", placement) }
            override fun onAdImpression() { Ads.ev(activity, "ad_imp", "rewarded", placement) }
            override fun onAdClicked() { Ads.skipNextAppOpen = true; Ads.ev(activity, "ad_click", "rewarded", placement) }
            override fun onAdDismissedFullScreenContent() {
                Ads.showing = false
                Ads.lastFullClosedAt = SystemClock.elapsedRealtime()
                Ads.ev(activity, if (earned) "ad_reward_earned" else "ad_reward_cancelled", "rewarded", placement)
                answer(if (earned) Result.EARNED else Result.CANCELLED)
                if (placement == "freemium") preload(activity) // ad-free time takes several in a row
            }
            override fun onAdFailedToShowFullScreenContent(e: AdError) {
                Ads.showing = false; Ads.ev(activity, "ad_show_failed", "rewarded", placement, "error_code" to e.code)
                answer(noAd(activity, s, adOnly))
            }
        }
        loaded.show(activity) { earned = true }
    }
}
