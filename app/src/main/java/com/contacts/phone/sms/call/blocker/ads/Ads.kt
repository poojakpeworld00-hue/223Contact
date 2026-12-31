package com.contacts.phone.sms.call.blocker.ads

import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.DecelerateInterpolator
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.view.Gravity
import android.graphics.drawable.GradientDrawable
import com.contacts.phone.sms.call.blocker.R
import androidx.core.view.WindowCompat
import android.view.WindowManager
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.contacts.phone.sms.call.blocker.BuildConfig
import com.contacts.phone.sms.call.blocker.call.AfterCallActivity
import com.contacts.phone.sms.call.blocker.notify.OwnTrip
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.appopen.AppOpenAd
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.google.firebase.remoteconfig.ConfigUpdate
import com.google.firebase.remoteconfig.ConfigUpdateListener
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.contacts.phone.sms.call.blocker.Analytics
import com.google.firebase.remoteconfig.FirebaseRemoteConfigException
import com.google.firebase.remoteconfig.remoteConfigSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The app's ads, driven by [AdConfig]. [start] runs from the splash (and from MainActivity when the splash is skipped):
 * Remote Config → this install's half → consent → MobileAds → preload. Nothing loads or shows before it.
 * Steps: `inter` (house ad when Google has none), `app_open`, `rewarded`, `fullscreen_native`, `link`.
 */
object Ads : Application.ActivityLifecycleCallbacks, DefaultLifecycleObserver {
    private const val PREFS = "ad_counters"
    private const val KEY_NOT_REQUIRED = "consent_not_required"
    
    private const val NATIVE_MAX_AGE_MS = 30 * 60_000L
    /** Longest a tap waits for an ad that was not preloaded: RC `ad_wait_sec` (default 5, 1..15). */
    internal fun waitMs(c: Context) = AdConfig.int(c, "ad_wait_sec", 5).coerceIn(1, 15) * 1000L
    /** How long a loaded App Open stays good: RC `app_open_max_age_min` (default 240, 10..240; Google drops them after 4 hours). */
    private fun appOpenMaxMs(c: Context) = AdConfig.int(c, "app_open_max_age_min", 240).coerceIn(10, 240) * 60_000L
    private val main = Handler(Looper.getMainLooper())

    /** Debug only: one line per ad decision, so `adb logcat -s AdsDbg` tells the whole story. */
    internal fun dbg(msg: String) { if (BuildConfig.DEBUG) android.util.Log.d("AdsDbg", msg) }

    @Volatile var canRequestAds = false
        private set
    private val _ready = MutableStateFlow(false)
    /** True once consent is settled and MobileAds is up: slots may load. */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val started = AtomicBoolean(false)
    private val waiters = mutableListOf<() -> Unit>()
    private var resumed: WeakReference<Activity>? = null
    private var processStarts = 0

    private var inter: InterstitialAd? = null
    private var interLoading = false
    private var backInter: InterstitialAd? = null
    private var backLoading = false
    // A tap waiting for the load already running.
    private var interWaiter: (() -> Unit)? = null
    private var backWaiter: (() -> Unit)? = null
    private var appOpen: AppOpenAd? = null
    private var appOpenAt = 0L
    private var appOpenLoading = false
    /** [where] starts as "preload"; the slot that takes the ad sets its own placement there for the impression and click. */
    private class Cached(val ad: NativeAd, val at: Long, val where: Array<String>)
    private val natives = HashMap<String, Cached>()
    private val nativeLoading = HashSet<String>()
    @Volatile var showing = false
        internal set
    internal var lastFullClosedAt = 0L
    /** Full-screen ads being loaded for a tap or a return right now: nothing else full-screen may start meanwhile. */
    internal var waiting = 0
    /** Set when an ad was clicked or a link opened: the return from there is not a return to the app. */
    internal var skipNextAppOpen = false

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
        canRequestAds = runCatching { UserMessagingPlatform.getConsentInformation(app).canRequestAds() }.getOrDefault(false)
    }

    /** Counts cold starts of the main screen; the splash rule reads it. */
    fun onColdStart(c: Context) = AdConfig.countLaunch(c)

    private val prefetched = AtomicBoolean(false)
    // Start-up joins on the main thread: install source known, RC fetch over (or timed out), consent settled and MobileAds up.
    private var attributed = false
    private var fetchSettled = false
    private var adsUp = false
    private var startDone = false

    /**
     * App open (splash / quiet start): the RC fetch, consent and MobileAds init start at once, while LightHouse is still
     * resolving the install source; none of them needs it. [start] picks the half once the source is known and joins them.
     */
    fun prefetch(activity: Activity) {
        if (!prefetched.compareAndSet(false, true)) return
        consent(activity) {
            if (!canRequestAds) { adsUp = true; finishStart(activity) }
            else {
                val app = activity.applicationContext
                Thread { runCatching { MobileAds.initialize(app) {} }; main.post { adsUp = true; finishStart(activity) } }.start()
            }
        }
        // No Firebase in this build: the stored half only (debug: AdConfig.ingest falls back to res/raw/debug_ad_config).
        if (!Analytics.firebaseOn(activity)) { fetchSettled = true; return }
        val rc = FirebaseRemoteConfig.getInstance()
        // A network fetch at most once a day, like the reference app; changes in between arrive through the realtime listener.
        if (!BuildConfig.DEBUG) rc.setConfigSettingsAsync(remoteConfigSettings { minimumFetchIntervalInSeconds = 24 * 60 * 60 })
        if (BuildConfig.DEBUG) {
            rc.setConfigSettingsAsync(remoteConfigSettings { minimumFetchIntervalInSeconds = 0 })
            AdConfig.bundled(activity).takeIf { it.isNotBlank() }?.let { rc.setDefaultsAsync(mapOf(AdConfig.blobKey to it)) }
        }
        listenForConfig(activity.applicationContext)
        val t0 = SystemClock.elapsedRealtime()
        val settle = { if (!fetchSettled) { fetchSettled = true; finishStart(activity) } }
        // A slow network must not hold the splash: the stored half is used after 4 s.
        main.postDelayed({ if (!fetchSettled) Analytics.log(activity, "splash_rc_wait_timeout"); settle() }, 4_000)
        rc.fetchAndActivate().addOnCompleteListener {
            val ok = it.isSuccessful
            Analytics.log(activity, "rc_fetch_ms", "src" to "network", "ms" to (SystemClock.elapsedRealtime() - t0), "ok" to ok)
            if (!ok) Analytics.log(activity, "rc_fetch_failed", "reason" to (it.exception?.javaClass?.simpleName ?: "unknown"))
            main.post(settle)
        }
    }

    /** Call inside `resolveAttribution` after `syncUserSource`. Re-reads the half every time (the audience may have settled). */
    fun start(activity: Activity) {
        AdConfig.ingest(activity)
        prefetch(activity)
        if (!started.compareAndSet(false, true)) return
        attributed = true
        finishStart(activity)
    }

    /** Once all four are in: the half from the fetched config, then ready. Nothing is loaded here: the splash loads its own ad only. */
    private fun finishStart(activity: Activity) {
        if (startDone || !attributed || !fetchSettled || !adsUp) return
        startDone = true
        AdConfig.ingest(activity)
        markReady()
    }

    /**
     * For a card with no app screen behind it (the caller popup, often in a process that a call just started): MobileAds on the
     * stored RC half, then [done]. No fetch and no consent form, so nothing runs unless the last check said consent is not
     * required. Leaves [ready] alone: the app's own [start] still runs in full.
     */
    fun startBackground(c: Context, done: () -> Unit) {
        if (_ready.value) return done()
        if (!useStoredConsent(c)) return dbg("caller popup: no stored consent")
        val app = c.applicationContext
        Thread { runCatching { MobileAds.initialize(app) {} }; main.post(done) }.start()
    }

    /** UMP answers false until it is asked again in this process, which needs an Activity: its last "not required" counts instead. */
    fun useStoredConsent(c: Context): Boolean {
        if (!canRequestAds) canRequestAds = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_NOT_REQUIRED, false)
        return canRequestAds
    }

    private fun listenForConfig(app: Context) = runCatching {
        FirebaseRemoteConfig.getInstance().addOnConfigUpdateListener(object : ConfigUpdateListener {
            override fun onUpdate(update: ConfigUpdate) {
                if (AdConfig.blobKey in update.updatedKeys) FirebaseRemoteConfig.getInstance().activate().addOnCompleteListener { AdConfig.ingest(app) }
            }
            override fun onError(error: FirebaseRemoteConfigException) = Unit
        })
    }

    private fun consent(activity: Activity, done: () -> Unit) {
        val info = UserMessagingPlatform.getConsentInformation(activity)
        var finished = false
        val finish = {
            if (!finished) {
                finished = true; canRequestAds = info.canRequestAds()
                // An offline check ends UNKNOWN: the last real answer stays for [startBackground].
                if (info.consentStatus != ConsentInformation.ConsentStatus.UNKNOWN) activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit { putBoolean(KEY_NOT_REQUIRED, info.consentStatus == ConsentInformation.ConsentStatus.NOT_REQUIRED) }
                Analytics.log(activity, "consent_result", "status" to when {
                    info.canRequestAds() -> if (info.consentStatus == ConsentInformation.ConsentStatus.NOT_REQUIRED) "not_required" else "obtained"
                    else -> "denied"
                })
                done()
            }
        }
        runCatching {
            info.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { finish() }
            }, { finish() })
        }.onFailure { finish() }
        // Consent obtained before: requests may start while the update runs.
        if (info.canRequestAds()) finish()
    }

    /** Settings shows "Privacy options" when the consent form says the user must be able to change their choice. */
    fun privacyOptionsRequired(c: Context) = runCatching {
        UserMessagingPlatform.getConsentInformation(c).privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }.getOrDefault(false)

    fun showPrivacyOptions(activity: Activity) = UserMessagingPlatform.showPrivacyOptionsForm(activity) {
        canRequestAds = UserMessagingPlatform.getConsentInformation(activity).canRequestAds()
    }

    private fun markReady() {
        _ready.value = true
        waiters.toList().also { waiters.clear() }.forEach { it() }
    }

    /** Runs [block] once the config is in and consent settled (at once if it already is). */
    fun whenReadyOnce(block: () -> Unit) = whenReady(10_000, block)

    /** Runs [block] once ads are ready, or after [timeoutMs] with whatever is there. */
    private fun whenReady(timeoutMs: Long, block: () -> Unit) {
        if (_ready.value) return block()
        var done = false
        val once = { if (!done) { done = true; block() } }
        waiters += once
        main.postDelayed(once, timeoutMs)
    }

    /**
     * Only what will be shown next is loaded ahead (RC `is_preload_ads`): the interstitial when the next tap on one of [screens],
     * or the next Back, is due by its counter; and the App Open for the return to the app. Call when a screen opens.
     */
    fun ahead(activity: Activity, vararg screens: String) = whenReadyOnce {
        if (activity.isFinishing || activity.isDestroyed || !preloadOn(activity) || !AdConfig.adsOn(activity)) return@whenReadyOnce
        if (!excluded(activity)) loadAppOpen(activity)
        screens.firstNotNullOfOrNull { nextInter(activity, it, back = false) }?.let { loadInter(activity, unit = it) }
        screens.firstNotNullOfOrNull { nextInter(activity, it, back = true) }?.let { loadBackInter(activity, it) }
    }

    /** The step id ("" = the app's unit) of the interstitial the next click on / Back from [screen] shows; null when it shows none. */
    private fun nextInter(c: Context, screen: String, back: Boolean): String? {
        val plan = plan(c, screen, back) ?: return null
        if (!AdConfig.placementOn(c, if (back) "back" else "inapp")) return null
        val step = plan.flow.steps.let { s -> if (plan.flow.showAll) s.firstOrNull { it.type == "inter" } else s.first().takeIf { it.type == "inter" } } ?: return null
        return step.id.takeIf { AdFlow.next(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(plan.counter, 0), plan.flow.every).first }
    }

    /** `is_preload_ads`: full-screen ads are loaded ahead and every reload keeps going; off = each ad loads when it is needed. */
    internal fun preloadOn(c: Context) = AdConfig.bool(c, "is_preload_ads")

    /** A native for [unit] loaded ahead (RC `preload_native`) and under 30 minutes old; the caller owns it from here. */
    internal fun takeNative(unit: String, placement: String): NativeAd? {
        val hit = natives.remove(unit) ?: return null.also { dbg("native cache: miss") }
        dbg("native cache: hit")
        if (SystemClock.elapsedRealtime() - hit.at < NATIVE_MAX_AGE_MS) return hit.ad.also { hit.where[0] = placement }
        hit.ad.destroy(); return null
    }

    /** With `preload_native` on (or [force], for the first screen), keeps a native for [unit] ready for the next screen that uses it. */
    internal fun preloadNative(c: Context, unit: String, force: Boolean = false) {
        if (unit.isBlank() || !(force || AdConfig.bool(c, "preload_native")) || !AdConfig.adsOn(c) || !AdConfig.allows(c, "native") || !online(c)) return
        if (natives[unit]?.let { SystemClock.elapsedRealtime() - it.at < NATIVE_MAX_AGE_MS } == true || !nativeLoading.add(unit)) return
        val app = c.applicationContext
        ev(app, "ad_request", "native", "preload")
        val where = arrayOf("preload")
        AdLoader.Builder(app, unit).forNativeAd { ad ->
            nativeLoading.remove(unit)
            loadResult(app, "native", "preload", null)
            natives.put(unit, Cached(ad, SystemClock.elapsedRealtime(), where))?.ad?.destroy()
        }.withAdListener(object : AdListener() {
            override fun onAdFailedToLoad(e: LoadAdError) { nativeLoading.remove(unit); loadResult(app, "native", "preload", e) }
            // The cached native is shown later by a slot; its impression and click arrive here.
            override fun onAdImpression() { ev(app, "ad_show", "native", where[0]); ev(app, "ad_imp", "native", where[0]) }
            override fun onAdClicked() { skipNextAppOpen = true; ev(app, "ad_click", "native", where[0]) }
        }).build().loadAd(AdRequest.Builder().build())
    }

    internal fun online(c: Context): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return false
        // Some Android 11 phones throw SecurityException here.
        return runCatching { cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true }.getOrDefault(false)
    }

    // ---------------- Loading ----------------

    /**
     * The ad funnel, every event with `format` (interstitial, app_open, native, banner, rewarded) and `placement`:
     * `ad_request` → `ad_load_success` | `ad_load_failed` (error_code) → `ad_show` → `ad_imp` (Google counted it) → `ad_click`;
     * `ad_missed` (reason) when a placement wanted an ad and showed none; `ad_paid` (value) from [Revenue].
     * Show rate = ad_show / (ad_show + ad_missed).
     */
    internal fun ev(c: Context, event: String, format: String, placement: String, vararg extra: Pair<String, Any?>) {
        dbg("$event $format $placement")
        Analytics.log(c, event, "format" to format, "placement" to placement, *extra)
    }

    internal fun loadResult(c: Context, format: String, placement: String, e: LoadAdError?) =
        if (e == null) ev(c, "ad_load_success", format, placement) else ev(c, "ad_load_failed", format, placement, "error_code" to e.code)

    private fun fmtOf(type: String) = if (type == "inter") "interstitial" else type

    /** Loads the in-app interstitial ahead even in on-load mode (the uninstall funnel, like the reference app). */
    internal fun preloadInter(c: Context) = loadInter(c, force = true)

    /**
     * Smart preload, also with `is_preload_ads` off: the interstitial onboarding [page]'s `on_continue` will show, loaded while
     * the page is open, when that flow starts with `inter` and its `every` counter makes it due on this continue.
     */
    internal fun preloadContinueInter(c: Context, page: String) {
        val flow = AdSlots.onboardingContinue(c, page) ?: return
        val step = flow.steps.first()
        if (step.type != "inter" || !AdConfig.placementOn(c, "onboarding")) return
        if (!AdFlow.next(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(page, 0), flow.every).first) return
        dbg("smart preload: $page on_continue inter")
        loadInter(c, force = true, unit = step.id)
    }

    private fun loadInter(c: Context, force: Boolean = false, unit: String = "") {
        val unit = unit.ifBlank { AdConfig.str(c, "googleInter") }
        if (!(force || preloadOn(c)) || !AdConfig.adsOn(c) || !online(c) || inter != null || interLoading || unit.isBlank() || !AdConfig.allows(c, "interstitial") || !AdConfig.bool(c, "InterAds")) return
        interLoading = true
        ev(c, "ad_request", "interstitial", "preload")
        InterstitialAd.load(c.applicationContext, unit, AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
            override fun onAdLoaded(ad: InterstitialAd) { interLoading = false; inter = ad; loadResult(c, "interstitial", "preload", null); interWaiter?.invoke() }
            override fun onAdFailedToLoad(e: LoadAdError) { interLoading = false; loadResult(c, "interstitial", "preload", e); interWaiter?.invoke() }
        })
    }

    private fun loadBackInter(c: Context, stepUnit: String) {
        val unit = stepUnit.ifBlank { AdConfig.str(c, "googleBackInter") }.ifBlank { AdConfig.str(c, "googleInter") }
        if (!preloadOn(c) || backInter != null || backLoading || unit.isBlank() || !AdConfig.allows(c, "interstitial")) return
        backLoading = true
        ev(c, "ad_request", "interstitial", "preload_back")
        InterstitialAd.load(c.applicationContext, unit, AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
            override fun onAdLoaded(ad: InterstitialAd) { backLoading = false; backInter = ad; loadResult(c, "interstitial", "preload_back", null); backWaiter?.invoke() }
            override fun onAdFailedToLoad(e: LoadAdError) { backLoading = false; loadResult(c, "interstitial", "preload_back", e); backWaiter?.invoke() }
        })
    }

    private fun loadAppOpen(c: Context) {
        val unit = AdConfig.str(c, "googleAppopen")
        if (!preloadOn(c) || appOpenLoading || unit.isBlank() || !AdConfig.allows(c, "app_open") || !AdConfig.bool(c, "AppopenAds") || !AdConfig.placementOn(c, "appOpen")) return
        if (appOpen != null && SystemClock.elapsedRealtime() - appOpenAt < appOpenMaxMs(c)) return
        appOpenLoading = true
        ev(c, "ad_request", "app_open", "preload")
        AppOpenAd.load(c.applicationContext, unit, AdRequest.Builder().build(), object : AppOpenAd.AppOpenAdLoadCallback() {
            override fun onAdLoaded(ad: AppOpenAd) { appOpenLoading = false; appOpen = ad; appOpenAt = SystemClock.elapsedRealtime(); resumed?.get()?.let(::hideSnapshot); loadResult(c, "app_open", "preload", null) }
            override fun onAdFailedToLoad(e: LoadAdError) { appOpenLoading = false; loadResult(c, "app_open", "preload", e) }
        })
    }

    /** Loads one ad of [type] (inter, app_open, native) from [unit] now, giving up after [capMs]. */
    private fun loadNow(c: Context, type: String, unit: String, capMs: Long, done: (Any?) -> Unit) {
        if (unit.isBlank() || capMs <= 0) return done(null)
        var answered = false
        waiting++
        val t0 = SystemClock.elapsedRealtime()
        dbg("load $type now: start (wait up to ${capMs}ms)")
        val answer = { ad: Any? ->
            if (!answered || ad != null) dbg("load $type now: ${if (ad == null) "timeout or failed" else if (answered) "arrived late" else "loaded"} after ${SystemClock.elapsedRealtime() - t0}ms")
            if (!answered) { answered = true; waiting--; if (ad != null) loadResult(c, fmtOf(type), "on_demand", null); done(ad) }
            // Too late for the tap: a native is dropped; in preload mode a full-screen ad is kept for the next time.
            else when {
                ad is NativeAd -> ad.destroy()
                ad is InterstitialAd && preloadOn(c) && inter == null -> inter = ad
                ad is AppOpenAd && preloadOn(c) && appOpen == null -> { appOpen = ad; appOpenAt = SystemClock.elapsedRealtime() }
            }
        }
        main.postDelayed({ answer(null) }, capMs)
        val app = c.applicationContext
        ev(app, "ad_request", fmtOf(type), "on_demand")
        val failed = { e: LoadAdError -> Analytics.nonFatal("ad_load_failed:$type:${e.code}"); loadResult(app, fmtOf(type), "on_demand", e); answer(null) }
        when (type) {
            "app_open" -> AppOpenAd.load(app, unit, AdRequest.Builder().build(), object : AppOpenAd.AppOpenAdLoadCallback() {
                override fun onAdLoaded(ad: AppOpenAd) = answer(ad)
                override fun onAdFailedToLoad(e: LoadAdError) { failed(e) }
            })
            "inter" -> InterstitialAd.load(app, unit, AdRequest.Builder().build(), object : InterstitialAdLoadCallback() {
                override fun onAdLoaded(ad: InterstitialAd) = answer(ad)
                override fun onAdFailedToLoad(e: LoadAdError) { failed(e) }
            })
            "native" -> AdLoader.Builder(app, unit).forNativeAd { answer(it) }
                .withAdListener(object : AdListener() {
                    override fun onAdFailedToLoad(e: LoadAdError) { failed(e) }
                    // The full-screen native is shown by AdScreenActivity; its impression and click arrive here.
                    override fun onAdImpression() { ev(app, "ad_show", "native", "fullscreen"); ev(app, "ad_imp", "native", "fullscreen") }
                    override fun onAdClicked() { skipNextAppOpen = true; ev(app, "ad_click", "native", "fullscreen") }
                }).build().loadAd(AdRequest.Builder().build())
            else -> answer(null)
        }
    }

    /** Scope of the ad on the Uninstall shortcut's splash. */
    const val UNINSTALL_SPLASH = "uninstall_splash"

    /** The loader while a tap waits for an ad: the whole screen, a round loader, "Loading, please wait…". No timer, no ad wording. RC `ad_loader` (default on) turns it off. */
    internal fun spinner(activity: Activity, scope: String = ""): Dialog? = runCatching {
        // The uninstall splash already shows its own "Uninstalling…" ring.
        if (scope == UNINSTALL_SPLASH) return@runCatching null
        if (!AdConfig.root(activity).optBoolean("ad_loader", true)) return@runCatching null.also { dbg("loader: off by ad_loader") }
        dbg("loader: shown")
        // The app's own full-screen theme: with the system's "Fullscreen" one the camera strip at the top still showed the page behind.
        Dialog(activity, R.style.Theme_Contacts).apply {
            setContentView(R.layout.ads_loader)
            setCancelable(false)
            window?.let { w ->
                WindowCompat.setDecorFitsSystemWindows(w, false)
                w.setWindowAnimations(0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) w.attributes = w.attributes.apply {
                    layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            show()
        }
    }.getOrNull()

    /** The app sets its theme through AppCompat night mode, so the activity's configuration already follows it. */
    private fun isDark(a: Activity) = (a.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    // ---------------- Showing ----------------

    /**
     * Whether a full-screen ad may open over [activity] now: never over another one, nor while the user is away (the SDK would
     * open it on the return, together with the App Open).
     */
    internal fun mayShow(activity: Activity, state: Lifecycle.State = Lifecycle.State.STARTED) = !showing && !activity.isFinishing && !activity.isDestroyed &&
        (activity as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(state) != false

    /** Shows a Google full-screen [ad]; [done] gets true once it was shown and closed. */
    private fun showFull(activity: Activity, ad: Any, unit: String, placement: String, done: (Boolean) -> Unit) {
        var answered = false
        val answer = { shown: Boolean -> if (!answered) { answered = true; done(shown) } }
        val fmt = if (ad is AppOpenAd) "app_open" else "interstitial"
        val callback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() { showing = true; ev(activity, "ad_show", fmt, placement) }
            override fun onAdImpression() { ev(activity, "ad_imp", fmt, placement) }
            override fun onAdClicked() { skipNextAppOpen = true; ev(activity, "ad_click", fmt, placement) }
            override fun onAdDismissedFullScreenContent() { showing = false; lastFullClosedAt = SystemClock.elapsedRealtime(); answer(true) }
            override fun onAdFailedToShowFullScreenContent(e: AdError) { showing = false; ev(activity, "ad_show_failed", fmt, placement, "error_code" to e.code); answer(false) }
        }
        if (!mayShow(activity)) return answer(false)
        if (ad is InterstitialAd || ad is AppOpenAd) showing = true // from here, not from the SDK's callback a moment later
        when (ad) {
            is InterstitialAd -> {
                ad.fullScreenContentCallback = callback
                ad.setOnPaidEventListener { Revenue.paid(activity, it, "interstitial", unit.ifBlank { ad.adUnitId }, ad.responseInfo, placement) }
                ad.show(activity)
            }
            is AppOpenAd -> {
                ad.fullScreenContentCallback = callback
                ad.setOnPaidEventListener { Revenue.paid(activity, it, "app_open", unit.ifBlank { ad.adUnitId }, ad.responseInfo, placement) }
                ad.show(activity)
            }
            else -> answer(false)
        }
    }

    /** A Google interstitial: the preloaded one, else loaded now ([step] id or the global unit); a house ad when there is none. */
    private fun interStep(activity: Activity, step: Step, back: Boolean, scope: String, done: (Boolean) -> Unit) {
        if (!AdConfig.allows(activity, "interstitial")) return done(false)
        val house = { if (HouseAds.on(activity) && mayShow(activity)) AdScreenActivity.house(activity, done) else done(false) }
        val preloaded = if (back) backInter else inter
        dbg("inter ${if (back) "back " else ""}tap: ${if (preloaded != null) "preloaded ad ready" else "none ready, loading on demand"}")
        if (preloaded != null) {
            if (back) backInter = null else inter = null
            return showFull(activity, preloaded, "", scope, done)
        }
        // Already on its way: wait for that one instead of asking for a second.
        if (if (back) backLoading else interLoading) {
            val wait = spinner(activity, scope)
            waiting++
            var answered = false
            val answer = {
                if (!answered) {
                    answered = true; waiting--
                    if (back) backWaiter = null else interWaiter = null
                    runCatching { wait?.dismiss() }
                    val ad = if (back) backInter else inter
                    if (ad == null) house() else {
                        if (back) backInter = null else inter = null
                        showFull(activity, ad, "", scope, done)
                    }
                }
            }
            if (back) backWaiter = answer else interWaiter = answer
            main.postDelayed(answer, waitMs(activity))
            return
        }
        val unit = step.id.ifBlank { AdConfig.str(activity, if (back) "googleBackInter" else "googleInter").ifBlank { AdConfig.str(activity, "googleInter") } }
        if (!online(activity) || unit.isBlank()) return house()
        val wait = spinner(activity, scope)
        loadNow(activity, "inter", unit, waitMs(activity)) { ad ->
            runCatching { wait?.dismiss() }
            if (ad == null) house() else showFull(activity, ad, unit, scope, done)
        }
    }

    private fun appOpenStep(activity: Activity, step: Step, scope: String, done: (Boolean) -> Unit) {
        if (excluded(activity) || !AdConfig.allows(activity, "app_open") || !AdConfig.bool(activity, "AppopenAds")) return done(false)
        val ad = appOpen?.takeIf { SystemClock.elapsedRealtime() - appOpenAt < appOpenMaxMs(activity) }
        if (ad != null) {
            appOpen = null
            return showFull(activity, ad, "", scope) { shown -> loadAppOpen(activity); done(shown) }
        }
        val unit = step.id.ifBlank { AdConfig.str(activity, "googleAppopen") }
        if (!online(activity) || unit.isBlank()) return done(false)
        val wait = spinner(activity, scope)
        loadNow(activity, "app_open", unit, waitMs(activity)) { loaded ->
            runCatching { wait?.dismiss() }
            if (loaded == null) done(false) else showFull(activity, loaded, unit, scope, done)
        }
    }

    private fun nativeStep(activity: Activity, step: Step, scope: String, done: (Boolean) -> Unit) {
        if (!AdConfig.allows(activity, "native")) return done(false)
        val unit = step.id.ifBlank { AdConfig.str(activity, "googleNative") }
        if (!online(activity) || unit.isBlank()) return done(false)
        val wait = spinner(activity)
        loadNow(activity, "native", unit, waitMs(activity)) { ad ->
            runCatching { wait?.dismiss() }
            if (ad is NativeAd && mayShow(activity)) AdScreenActivity.native(activity, ad, unit, scope, done)
            else { (ad as? NativeAd)?.destroy(); done(false) }
        }
    }

    /** One step of a flow; [done] says whether something was shown. Unknown step types count as not shown. */
    private fun tryStep(activity: Activity, step: Step, back: Boolean, scope: String, done: (Boolean) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return done(false)
        val fmt = when (step.type) { "inter" -> "interstitial"; "app_open" -> "app_open"; "fullscreen_native" -> "native"; "rewarded" -> "rewarded"; else -> null }
        if (fmt != null) {
            Analytics.log(activity, "${scope}_ad_${fmt}_req")
            // Full-screen ads answer once closed, so show and close are logged together.
            return tryStep(activity, step, back, scope, fmt) { shown ->
                if (shown) { Analytics.log(activity, "${scope}_ad_${fmt}_show"); Analytics.log(activity, "${scope}_ad_${fmt}_close") }
                else {
                    val reason = if (AdConfig.allows(activity, fmt)) "not_ready" else "ads_off"
                    Analytics.log(activity, "${scope}_ad_${fmt}_no_show", "reason" to reason)
                    ev(activity, "ad_missed", fmt, scope, "reason" to reason)
                }
                done(shown)
            }
        }
        tryStep(activity, step, back, scope, null, done)
    }

    private fun tryStep(activity: Activity, step: Step, back: Boolean, scope: String, @Suppress("UNUSED_PARAMETER") fmt: String?, done: (Boolean) -> Unit) {
        when (step.type) {
            "inter" -> interStep(activity, step, back, scope, done)
            "app_open" -> appOpenStep(activity, step, scope, done)
            "fullscreen_native" -> nativeStep(activity, step, scope, done)
            "rewarded" -> Rewarded.show(activity, step.id, scope) { done(it == Rewarded.Result.EARNED || it == Rewarded.Result.CANCELLED) }
            "link" -> openLinks(activity, step, scope, done)
            else -> done(false)
        }
    }

    /** `link` step: opens the next link in turn (or each, `link_mode: all`) and answers once the user is back. */
    private fun openLinks(activity: Activity, step: Step, scope: String, done: (Boolean) -> Unit) {
        if (step.links.isEmpty()) return done(false)
        val p = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val list = if (step.linkAll) step.links else {
            val i = p.getInt("link_$scope", 0)
            p.edit { putInt("link_$scope", i + 1) }
            listOf(step.links[Math.floorMod(i, step.links.size)])
        }
        fun from(i: Int, any: Boolean) {
            if (i >= list.size) return done(any)
            openOne(activity, list[i], step.inBrowser) { opened -> main.postDelayed({ from(i + 1, any || opened) }, 400) }
        }
        from(0, false)
    }

    private fun openOne(activity: Activity, url: String, inBrowser: Boolean, back: (Boolean) -> Unit) {
        val lifecycle = (activity as? LifecycleOwner)?.lifecycle ?: return back(false)
        var stopped = false
        var settled = false
        val observer = object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                when (event) {
                    Lifecycle.Event.ON_STOP -> stopped = true
                    Lifecycle.Event.ON_RESUME -> if (stopped && !settled) { settled = true; lifecycle.removeObserver(this); back(true) }
                    Lifecycle.Event.ON_DESTROY -> lifecycle.removeObserver(this)
                    else -> Unit
                }
            }
        }
        lifecycle.addObserver(observer)
        skipNextAppOpen = true
        val opened = runCatching {
            if (inBrowser || url.startsWith("market://")) activity.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
            else CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(activity, url.toUri())
        }.isSuccess
        if (!opened) { settled = true; lifecycle.removeObserver(observer); skipNextAppOpen = false; back(false) }
    }

    /** Runs [flow] when due (counted under [counter]); [then] runs exactly once afterwards. */
    private fun run(activity: Activity, flow: AdFlow, scope: String, placement: String, back: Boolean, counter: String = scope, then: () -> Unit) {
        if (showing || waiting > 0 || !AdConfig.placementOn(activity, placement)) return then()
        val p = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val (due, stored) = AdFlow.next(p.getInt(counter, 0), flow.every)
        p.edit { putInt(counter, stored) }
        if (!due) return then()
        var finished = false
        val finish = { if (!finished) { finished = true; then() } }
        fun from(i: Int) {
            if (i >= flow.steps.size) return finish()
            tryStep(activity, flow.steps[i], back, scope) { shown ->
                if (shown && !flow.showAll) finish() else main.post { from(i + 1) }
            }
        }
        from(0)
    }

    private class Plan(val flow: AdFlow, val counter: String)

    /** What a click on / Back from [screen] does: RC `inapp_flow` on_click / on_back, else the old InterCounter / IsBack + InterBackCounter. null = no ad. */
    private fun plan(c: Context, screen: String, back: Boolean): Plan? {
        // The bottom tabs show no ad until RC turns them on by name; `default` and InterCounter don't reach them.
        if (screen == "HomeTab" && AdConfig.obj(c, "inapp_flow", screen, "on_click")?.optBoolean("enabled") != true) return null
        if (back && !AdConfig.root(c).optBoolean("IsBack", true)) return null // the switch of every Back ad, before any screen's own flow
        val all = if (back) "back_counter" else "click_counter"
        AdConfig.screenFlow(c, screen, if (back) "on_back" else "on_click")?.let { (o, own) ->
            return AdFlow.parse(o)?.let { Plan(it, if (own == null) all else "${if (back) "back" else "click"}_$own") }
        }
        if (!AdConfig.bool(c, if (back) "IsBack" else "InterAds")) return null
        val every = AdConfig.int(c, if (back) "InterBackCounter" else "InterCounter", 0).coerceAtLeast(0) + 1
        return Plan(AdFlow(listOf(Step("inter")), false, every), all)
    }

    /** An in-app action from [screen] (opening another screen). */
    fun click(activity: Activity, screen: String, then: () -> Unit) = act(activity, screen, false, then)

    /** Leaving [screen] with Back. */
    fun back(activity: Activity, screen: String, then: () -> Unit) = act(activity, screen, true, then)

    private fun act(activity: Activity, screen: String, back: Boolean, then: () -> Unit) {
        val plan = if (AdConfig.adsOn(activity)) plan(activity, screen, back) else null
        if (plan == null) return then()
        run(activity, plan.flow, "${if (back) "back" else "click"}_$screen", if (back) "back" else "inapp", back, plan.counter, then)
    }

    /** A step flow of its own (onboarding `on_continue`, uninstall pages) under [placement]. */
    fun flow(activity: Activity, flow: AdFlow?, scope: String, placement: String, then: () -> Unit) {
        if (flow == null || !AdConfig.adsOn(activity)) return then()
        run(activity, flow, scope, placement, back = false, then = then)
    }

    // ---------------- Splash ----------------

        /** The splash ad of this launch: loaded during the splash work, shown after the permissions. */
    private class SplashLoad {
        var done = false
        var ad: Any? = null
        var unit = ""
        var format = "interstitial"
        val waiters = mutableListOf<() -> Unit>()
        fun complete(ad: Any?, unit: String = "") {
            if (done) return
            this.ad = ad; this.unit = unit; done = true
            waiters.toList().also { waiters.clear() }.forEach { it() }
        }
        fun await(block: () -> Unit) { if (done) block() else waiters += block }
    }

    private var splashLoad = SplashLoad()

    /**
     * Starts loading the splash ad (RC `splash`: enabled, wait_ms, rule, flow): the first enabled step and no other, so an
     * App Open splash never asks for an interstitial.
     * Call inside `resolveAttribution` after [start]. Always completes within `wait_ms` (no ad when off or not loaded).
     */
    fun loadSplash(activity: Activity) {
        val job = SplashLoad().also { splashLoad = it }
        val waitMs = (AdConfig.obj(activity, "splash")?.optInt("wait_ms", 5_000) ?: 5_000).coerceIn(1_000, 10_000).toLong()
        val deadline = SystemClock.elapsedRealtime() + waitMs
        whenReady(waitMs) {
            val block = AdConfig.obj(activity, "splash")
            val rule = block?.optJSONObject("rule")
            val flow = AdFlow.parse(block?.optJSONObject("flow"), enabledByDefault = true)
            if (block == null || !block.optBoolean("enabled", true) || flow == null || !AdConfig.placementOn(activity, "splash") ||
                !splashAllowed(rule?.optInt("skip_launches", 0) ?: 0, rule?.optInt("max_shows", 0) ?: 0, rule?.optInt("every", 1) ?: 1,
                    AdConfig.launchCount(activity), activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("splash_shown", 0))
            ) return@whenReady job.complete(null).also {
                val fmt = flow?.steps?.firstOrNull()?.type.let { if (it == "app_open") "app_open" else "interstitial" }
                val reason = if (AdConfig.placementOn(activity, "splash")) "capped" else "ads_off"
                Analytics.log(activity, "splash_ad_${fmt}_no_show", "reason" to reason)
                // Capped by the splash rule is by design, not a miss.
                if (reason == "ads_off") ev(activity, "ad_missed", fmt, "splash", "reason" to reason)
            }
            val none = {
                val reason = if (SystemClock.elapsedRealtime() >= deadline) "timeout" else "failed"
                Analytics.log(activity, "splash_ad_${job.format}_no_show", "reason" to reason)
                ev(activity, "ad_missed", job.format, "splash", "reason" to reason)
                job.complete(null)
            }
            val step = flow.steps.first()
            job.format = if (step.type == "app_open") "app_open" else "interstitial"
            val unit = step.id.ifBlank {
                if (step.type == "app_open") AdConfig.str(activity, "googleAppopen")
                else AdConfig.str(activity, "googleS_Inter").ifBlank { AdConfig.str(activity, "googleInter") }
            }
            if (activity.isFinishing || !AdConfig.allows(activity, job.format)) return@whenReady none()
            Analytics.log(activity, "splash_ad_${job.format}_req")
            loadNow(activity, step.type, unit, deadline - SystemClock.elapsedRealtime()) { ad -> if (ad == null) none() else job.complete(ad, unit) }
        }
    }

    /** Runs [block] once this launch's splash ad load is over (loaded or not). */
    fun splashLoaded(block: () -> Unit) = splashLoad.await(block)

    /** Shows the loaded splash ad, if any, then [next]. */
    fun splash(activity: Activity, next: () -> Unit) = splashLoad.await {
        val then = { loadAppOpen(activity); next() } // the App Open of the next return: only after the splash's own ad
        val job = splashLoad
        val ad = job.ad ?: return@await then()
        job.ad = null
        if (activity.isFinishing || activity.isDestroyed) return@await then()
        // Like the return App Open: the splash stays blurred and dimmed behind the ad.
        val undo = if (job.format == "app_open") cover(activity) else ({})
        showFull(activity, ad, job.unit, "splash") { shown ->
            undo()
            if (shown) {
                Analytics.log(activity, "splash_ad_${job.format}_show"); Analytics.log(activity, "splash_ad_${job.format}_close")
                activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).let { p -> p.edit { putInt("splash_shown", p.getInt("splash_shown", 0) + 1) } }
            }
            then()
        }
    }

    // ---------------- App Open on return ----------------

    /** Screens that never get an App Open over them: the call-back screen, the hint over Settings, call and SMS cards, ad screens. */
    private fun excluded(a: Activity) = a is AfterCallActivity || a is AdScreenActivity || a is com.contacts.phone.sms.call.blocker.ui.access.AccessGuideActivity || a is com.contacts.phone.sms.call.blocker.call.LockedCallerActivity ||
        a is com.contacts.phone.sms.call.blocker.sms.SmsAlertActivity ||
        a.javaClass.name.startsWith("com.google.android.gms.ads")

    override fun onStart(owner: LifecycleOwner) {
        // The first start is the cold start: the splash has its own ad.
        if (processStarts++ == 0) return
        val activity = coming?.get() ?: return dbg("app_open return: skip (no activity)")
        // Before the trip is used up: the hint over Settings or a call card in between is not the return.
        if (excluded(activity)) return dbg("app_open return: skip (excluded screen ${activity.javaClass.simpleName})")
        // A trip we started (system settings, app info, dialer, share, gallery, an ad or link) is not a return to the app.
        val trip = OwnTrip.consume() || skipNextAppOpen
        skipNextAppOpen = false
        val why = when {
            trip -> "own trip or ad click"
            !_ready.value -> "ads not ready"
            showing || waiting > 0 -> "an ad is showing or loading"
            activity.isFinishing -> "activity finishing"
            AfterCallActivity.coming -> "after-call showing or coming"
            (activity as? com.contacts.phone.sms.call.blocker.MainActivity)?.onSplash == true -> "the splash has its own ad"
            io.lighthouse.push.extended.LightHouseRichPush.shouldDeferOverlay(activity) -> "push SDK overlay"
            !AdConfig.placementOn(activity, "appOpen") || !AdConfig.bool(activity, "AppopenAds") || !AdConfig.allows(activity, "app_open") -> "app open off in config"
            else -> null
        }
        if (why != null) return dbg("app_open return: skip ($why)")
        // At least 3 s: coming back by the app icon closes an ad that was still open, and that must not bring the next one.
        val cooldownMs = (AdConfig.int(activity, "AppopenCooldownSec", 30) * 1000L).coerceAtLeast(3_000L)
        if (lastFullClosedAt > 0 && SystemClock.elapsedRealtime() - lastFullClosedAt < cooldownMs) return dbg("app_open return: skip (cooldown ${cooldownMs / 1000}s)")
        val ad = appOpen?.takeIf { SystemClock.elapsedRealtime() - appOpenAt < appOpenMaxMs(activity) }
        if (ad == null) {
            dbg("app_open return: none ready, ${if (preloadOn(activity)) "preload mode: loading for next time" else "on-load mode: loading now"}")
            if (preloadOn(activity)) return loadAppOpen(activity).also { ev(activity, "ad_missed", "app_open", "app_open_return", "reason" to "not_ready") }
            return appOpenOnDemand(activity)
        }
        dbg("app_open return: showing preloaded ad")
        // Resumed comes right after start: show once the screen is in front. The app stays blurred behind the ad.
        val undo = cover(activity)
        main.postDelayed({
            if (waiting > 0 || resumed?.get() !== activity || !mayShow(activity, Lifecycle.State.RESUMED)) return@postDelayed undo()
            appOpen = null
            showFull(activity, ad, "", "app_open_return") { undo(); loadAppOpen(activity) }
        }, 300)
    }

    private var onDemandOpen = false

    /** On-load mode: nothing was loaded ahead, so load now behind the loader (up to [waitMs]) and show if it arrives. */
    private fun appOpenOnDemand(activity: Activity) {
        val unit = AdConfig.str(activity, "googleAppopen")
        if (onDemandOpen || unit.isBlank() || !online(activity)) return
        onDemandOpen = true
        val undo = cover(activity)
        val wait = spinner(activity)
        loadNow(activity, "app_open", unit, waitMs(activity)) { loaded ->
            runCatching { wait?.dismiss() }
            onDemandOpen = false
            if (loaded == null || resumed?.get() !== activity || !mayShow(activity, Lifecycle.State.RESUMED)) {
                undo(); ev(activity, "ad_missed", "app_open", "app_open_return", "reason" to if (loaded == null) "not_ready" else "left")
            } else showFull(activity, loaded, unit, "app_open_return") { undo() }
        }
    }

    /** Blurs (Android 12+) and dims the screen's content, or hides it under a plain cover below 12; returns the undo. */
    private fun cover(activity: Activity): () -> Unit {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return {}
        val view = content.getChildAt(0)
        val blur = Build.VERSION.SDK_INT >= 31 && view != null
        if (blur) view.setRenderEffect(RenderEffect.createBlurEffect(60f, 60f, Shader.TileMode.CLAMP))
        val dark = isDark(activity)
        val scrim = View(activity).apply {
            setBackgroundColor(if (dark) (if (blur) 0x99000000.toInt() else 0xFF0E1116.toInt()) else (if (blur) 0x99FFFFFF.toInt() else 0xFFF6F7FB.toInt()))
            isClickable = true
        }
        content.addView(scrim, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return {
            content.removeView(scrim)
            if (blur) view.setRenderEffect(null)
        }
    }

    /** The screen coming to the front; until it resumes, [resumed] still names the one that was left. */
    private var coming: WeakReference<Activity>? = null

    override fun onActivityResumed(activity: Activity) {
        resumed = WeakReference(activity); hideSnapshot(activity)
        // Back from a trip that never hid the app (a dialog, a quick look): the next real return is not that trip.
        if (!excluded(activity)) OwnTrip.consume()
    }

    /**
     * Android 13+: while an App Open is ready, the screen leaves no recents snapshot, so coming back shows the plain
     * starting window instead of the app's content in the moment before the ad.
     */
    private fun hideSnapshot(a: Activity) {
        if (Build.VERSION.SDK_INT < 33 || excluded(a)) return
        a.setRecentsScreenshotEnabled(appOpen == null || !AdConfig.bool(a, "AppopenAds") || !AdConfig.allows(a, "app_open"))
    }
    override fun onActivityDestroyed(activity: Activity) { if (resumed?.get() === activity) resumed = null }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) { coming = WeakReference(activity) }
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}
