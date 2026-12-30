package com.contacts.phone.sms.call.blocker.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnAttach
import androidx.core.view.doOnDetach
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import coil.load
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.ui.navigation.FirstRunSteps
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import com.google.ads.mediation.admob.AdMobAdapter
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.nativead.MediaView
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import com.google.android.gms.ads.nativead.NativeAdView
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * View-based ad slots, one per reference composable (ScreenBanner → [screenBanner], ScreenNative → [screenNative], …).
 * Each fills [container] (cleared first; GONE while there is nothing to show) once [Ads.ready], and destroys its ad when
 * [owner] is destroyed. From a Fragment pass `viewLifecycleOwner`.
 */
object AdSlots {

    // ---------------- Public slots ----------------

    /** The banner of `inapp_flow.<screen>.banner` (shown unless it says `show: false`); nothing while ads are off. */
    fun screenBanner(owner: LifecycleOwner, container: ViewGroup, screen: String, top: Boolean = false) = slot(owner, container, refresh = true) { c ->
        if (!AdConfig.allows(c, "banner") || !AdConfig.bool(c, "BannerAds")) return@slot
        val b = AdConfig.screenPiece(c, screen, "banner")
        if (b?.optBoolean("show", true) == false) return@slot
        bannerAd(owner, container, b?.optString("id").orEmpty().ifBlank { AdConfig.str(c, "googleBanner") }, b?.optString("type").orEmpty(), screen, top = top)
    }

    /** The native of `inapp_flow.<screen>.native` (type big / mid / mid2 / nb, else [defaultType]; [type] when the screen fixes it). */
    fun screenNative(owner: LifecycleOwner, container: ViewGroup, screen: String, type: String? = null, defaultType: String = "mid") =
        slot(owner, container, refresh = true) { c -> fillScreenNative(owner, container, c, screen, type, defaultType) }

    /**
     * The ad pinned at [screen]'s bottom: `inapp_flow.<screen>.bottom_ad` picks its `banner` or its `bottom_native` {type, id}
     * (nb by default), each with its own id. The native inside the page stays [screenNative]'s.
     */
    fun screenBottom(owner: LifecycleOwner, container: ViewGroup, screen: String) = slot(owner, container, refresh = true) { c ->
        val kind = AdConfig.bottomAd(c, screen) ?: return@slot
        val native = kind == "native"
        if (!AdConfig.allows(c, kind) || !AdConfig.bool(c, if (native) "NativeAd" else "BannerAds")) return@slot
        val o = AdConfig.screenPiece(c, screen, if (native) "bottom_native" else "banner")
        val unit = o?.optString("id").orEmpty().ifBlank { AdConfig.str(c, if (native) "googleNative" else "googleBanner") }
        val type = o?.optString("type").orEmpty()
        val side = if (native) c.dp(16) else 0 // a banner spans the screen
        container.layoutParams = (container.layoutParams as ViewGroup.MarginLayoutParams).apply { setMargins(side, side / 2, side, side / 2) }
        if (native) nativeAd(owner, container, unit, type.ifBlank { "nb" }, screen) else bannerAd(owner, container, unit, type, screen)
    }

    private fun fillScreenNative(owner: LifecycleOwner, container: ViewGroup, c: Context, screen: String, type: String? = null, defaultType: String = "mid") {
        if (!nativeSlotOn(c, screen)) return
        val n = AdConfig.screenPiece(c, screen, "native")
        nativeAd(owner, container, n?.optString("id").orEmpty().ifBlank { AdConfig.str(c, "googleNative") }, type ?: n?.optString("type").orEmpty().ifBlank { defaultType }, screen)
    }

    /**
     * The call-back screen's one ad: the big native ([kind] "n") or an inline adaptive banner no taller than [maxH] dp ("b").
     * [nativeId] / [bannerId] win over the screen's `inapp_flow` ids; the usual ad switches still apply.
     */
    fun afterCallAd(owner: LifecycleOwner, container: ViewGroup, kind: String, nativeId: String, bannerId: String, maxH: Int) = slot(owner, container) { c ->
        val screen = "AfterCallActivity"
        if (kind == "n") {
            if (!nativeSlotOn(c, screen)) return@slot
            nativeAd(owner, container, nativeId.ifBlank { AdConfig.screenPiece(c, screen, "native")?.optString("id").orEmpty().ifBlank { AdConfig.str(c, "googleNative") } }, "big", screen)
        } else {
            if (!AdConfig.allows(c, "banner") || !AdConfig.bool(c, "BannerAds")) return@slot
            val b = AdConfig.screenPiece(c, screen, "banner")
            if (b?.optBoolean("show", true) == false) return@slot
            bannerAd(owner, container, bannerId.ifBlank { b?.optString("id").orEmpty().ifBlank { AdConfig.str(c, "googleBanner") } }, "inline", screen, maxH)
        }
    }

    /**
     * The new-message card's one ad: with `inapp_flow.SmsAlert.bottom_ad` "banner" its `banner` (inline, no taller than `max_height`
     * dp, 250 by default), else the screen's native.
     */
    fun smsAlertAd(owner: LifecycleOwner, container: ViewGroup) = slot(owner, container, refresh = true) { c ->
        val screen = com.contacts.phone.sms.call.blocker.sms.SmsAlertConfig.SCREEN
        val banner = AdConfig.bottomAd(c, screen) == "banner"
        smsEdge(container, banner)
        if (!banner) return@slot fillScreenNative(owner, container, c, screen, defaultType = "nb")
        if (!AdConfig.allows(c, "banner") || !AdConfig.bool(c, "BannerAds")) return@slot
        val b = AdConfig.screenPiece(c, screen, "banner")
        bannerAd(owner, container, b?.optString("id").orEmpty().trim().ifBlank { AdConfig.str(c, "googleBanner") }, b?.optString("type").orEmpty().ifBlank { "inline" },
            screen, (b?.optInt("max_height", 250) ?: 250).coerceIn(50, 300))
    }

    /** On the message card a banner has no margin at all; a native keeps the card's own. */
    private fun smsEdge(container: ViewGroup, banner: Boolean) {
        val side = if (banner) 0 else container.context.dp(15)
        container.layoutParams = (container.layoutParams as ViewGroup.MarginLayoutParams).apply { setMargins(side, 0, side, if (banner) 0 else container.context.dp(16)) }
    }

    /**
     * An onboarding slot (`top_slot` / `bottom_slot` of `onboarding_ads.onboarding.<page>`): a banner or a native type
     * (`big_native`, `mid_native`, `mid2_native`, `native_banner`). Placement `onboarding`.
     */
    fun onboardingSlot(owner: LifecycleOwner, container: ViewGroup, page: String, slot: String) = slot(owner, container) { c ->
        if (!AdConfig.placementOn(c, "onboarding")) return@slot
        val o = AdConfig.obj(c, "onboarding_ads", "onboarding", page, slot) ?: return@slot
        if (!o.optBoolean("enabled", false)) return@slot
        val id = o.optString("ad_unit_id").trim()
        if (!AdConfig.allows(c, if (o.optString("type").trim().equals("banner", true)) "banner" else "native")) return@slot
        when (val type = o.optString("type").trim().lowercase()) {
            "banner" -> bannerAd(owner, container, id.ifBlank { AdConfig.str(c, "googleBanner") }, o.optString("banner_type"), "onboarding_$page")
            "big_native", "mid_native", "mid2_native", "native_banner" ->
                nativeAd(owner, container, id.ifBlank { AdConfig.str(c, "googleNative") }, type.removeSuffix("_native").replace("native_banner", "nb"), "onboarding_$page")
        }
    }

    /** `on_continue` of an onboarding page, for `Ads.flow(activity, onboardingContinue(c, page), "onb_$page", "onboarding") { … }`. */
    fun onboardingContinue(c: Context, page: String): AdFlow? = AdFlow.parse(AdConfig.obj(c, "onboarding_ads", "onboarding", page, "on_continue"))

    /**
     * Smart preload, one screen ahead, on every onboarding page, also with `is_preload_ads` off: this page's `on_continue`
     * interstitial, and the next page's native. Both are taken from the cache later. Call once when the page opens.
     */
    fun onboardingPreload(c: Context, page: String) {
        val app = c.applicationContext
        Ads.whenReadyOnce {
            Ads.preloadContinueInter(app, page)
            pageAfter(app, page)?.let { prefetchPageNative(app, it) }
        }
    }

    /** Splash: loads the native of the first onboarding screen now, so it shows at once when that screen opens. */
    fun prefetchFirstNative(c: Context) {
        if (c.container.settings.onboarded) return
        prefetchPageNative(c, onboardingPages(c).firstOrNull() ?: return)
    }

    /** The native of an uninstall page when `uninstall_flow.pages.<page>.native` is on (placement `uninstall`). */
    fun uninstallNative(owner: LifecycleOwner, container: ViewGroup, page: String) = slot(owner, container) { c ->
        uninstallPreload(c, page)
        if (uninstallPage(c, page, "native")) fillScreenNative(owner, container, c, "UninstallActivity")
    }

    /**
     * Like the reference app, an uninstall page loads ahead what comes next: the interstitial shown on leaving it, and
     * the next page's native. Both are taken from the cache when the time comes, so neither waits on the network.
     */
    fun uninstallPreload(c: Context, page: String?) {
        if (page != null && uninstallPage(c, page, "inter")) Ads.preloadInter(c)
        val next = uninstallPageAfter(c, page) ?: return
        if (!uninstallPage(c, next, "native") || !AdConfig.bool(c, "NativeAd")) return
        val unit = AdConfig.screenPiece(c, "UninstallActivity", "native")?.optString("id").orEmpty().ifBlank { AdConfig.str(c, "googleNative") }
        Ads.preloadNative(c, unit, force = true)
    }

    /** Leaving uninstall [page] forward: an interstitial first when `uninstall_flow.pages.<page>.inter` is on. */
    fun uninstallNext(activity: Activity, page: String, then: () -> Unit) {
        val on = AdConfig.obj(activity, "uninstall_flow", "pages", page)?.optBoolean("inter") == true
        Ads.flow(activity, if (on) AdFlow.of("inter") else null, "uninstall_$page", "uninstall", then)
    }

    /** The uninstall page after [page] (null = the first): RC `uninstall_flow.type` "advance" adds progress. */
    fun uninstallPageAfter(c: Context, page: String?): String? {
        val advanced = AdConfig.obj(c, "uninstall_flow")?.optString("type").equals("advance", ignoreCase = true)
        return when (page) {
            null -> "sorry"
            "sorry" -> "reason"
            "reason" -> if (advanced) "progress" else "thanks"
            "progress" -> "thanks"
            else -> null
        }
    }

    /**
     * The incoming caller popup's one ad: RC `caller_popup.ad` picks "native" or "banner" (anything else: none), set up in the
     * object of that name (`type`, `id`). Without `ad` (older RC) `native.show` decides. The popup is a bare window, so the ad
     * lives as long as [container] is attached.
     */
    fun callerCard(container: ViewGroup) {
        val c = container.context
        val rc = AdConfig.obj(c, "caller_popup") ?: return
        val kind = if (rc.has("ad")) rc.optString("ad").trim().lowercase() else if (rc.optJSONObject("native")?.optBoolean("show") == true) "native" else ""
        val banner = kind == "banner"
        if (!banner && kind != "native") return
        // Consent first: [AdConfig.allows] says no without it, and a process that a call started has not read it yet.
        if (!Ads.useStoredConsent(c) || !AdConfig.allows(c, kind) || !AdConfig.bool(c, if (banner) "BannerAds" else "NativeAd")) return
        val o = rc.optJSONObject(kind)
        val type = o?.optString("type").orEmpty()
        val inline = banner && type.trim().equals("inline", true)
        val unit = o?.optString("id").orEmpty().trim().ifBlank { AdConfig.str(c, if (banner) "googleBanner" else "googleNative") }
        val owner = object : LifecycleOwner { override val lifecycle = LifecycleRegistry(this) }
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        container.doOnAttach { it.doOnDetach { owner.lifecycle.currentState = Lifecycle.State.DESTROYED } }
        if (banner) callerEdge(container, true)
        // The outline from the first frame: the card is centred, so an ad arriving later would push it up.
        if (Ads.online(c)) show(container, if (banner) FrameLayout(c).apply { addView(SkeletonBlock(c, 0f), FrameLayout.LayoutParams(MATCH_PARENT, c.dp(if (inline) CALLER_INLINE_DP else BANNER_DP))) } else nativeShimmer(c, callerType(type)))
        Ads.startBackground(c) {
            if (owner.lifecycle.currentState == Lifecycle.State.DESTROYED) return@startBackground
            if (!banner) return@startBackground nativeAd(owner, container, unit, callerType(type), "CallerCard")
            bannerAd(owner, container, unit, type, "CallerCard", if (inline) CALLER_INLINE_DP else null, fallback = "caller_nb")
        }
    }

    /** The popup's ad slot: a banner runs to the card's edges with no curve ([CallerOverlay] squares the corners there), a native card keeps 8dp around it. */
    private fun callerEdge(container: ViewGroup, banner: Boolean) {
        val c = container.context
        val m = if (banner) 0 else c.dp(8)
        container.layoutParams = (container.layoutParams as ViewGroup.MarginLayoutParams).apply { marginStart = m; marginEnd = m; bottomMargin = m }
        if (banner) container.setBackgroundColor(ContextCompat.getColor(c, R.color.surface)) else container.background = null
    }

    /** The popup has its own ad looks (ad_caller_*): RC `type` nb / big, anything else mid. */
    private fun callerType(rc: String) = when (val t = rc.trim().lowercase()) { "nb", "big" -> "caller_$t"; else -> "caller_mid" }

    /** Whether [screen]'s native slot is switched on (it may still find no ad). */
    fun nativeSlotOn(c: Context, screen: String): Boolean = Ads.ready.value && AdConfig.allows(c, "native") && AdConfig.bool(c, "NativeAd") &&
        AdConfig.screenPiece(c, screen, "native")?.optBoolean("show", true) != false

    /**
     * For bottom-pinned ads: while the keyboard is open [view] gives up its space (height 0) instead of riding up above the
     * keyboard. It stays attached at full size otherwise, so its ad is not reloaded when the keyboard closes.
     */
    fun hideWithKeyboard(view: View) {
        var saved: Int? = null
        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            val keyboard = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            val lp = view.layoutParams ?: return@OnGlobalLayoutListener
            if (keyboard && saved == null) { saved = lp.height; lp.height = 0; view.layoutParams = lp }
            else if (!keyboard && saved != null) { lp.height = saved!!; saved = null; view.layoutParams = lp }
        }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = v.viewTreeObserver.addOnGlobalLayoutListener(listener)
            override fun onViewDetachedFromWindow(v: View) = v.viewTreeObserver.removeOnGlobalLayoutListener(listener)
        })
        if (view.isAttachedToWindow) view.viewTreeObserver.addOnGlobalLayoutListener(listener)
    }

    // ---------------- Onboarding pages ----------------

    /** onboarding_ads page keys in this app's first-run order (language → intro 1..4 → display over apps → default caller ID). */
    private val PAGES = listOf("language", "onb_1", "onb_2", "onb_3", "onb_4", "overlay", "default_caller")

    private fun onboardingPages(c: Context) = PAGES.filter {
        when (it) {
            "overlay" -> FirstRunSteps.due(c, R.id.permission)
            "default_caller" -> FirstRunSteps.due(c, R.id.defaultCaller)
            else -> true
        }
    }

    private fun pageAfter(c: Context, page: String): String? = onboardingPages(c).let { it.getOrNull(it.indexOf(page).takeIf { i -> i >= 0 }?.plus(1) ?: return null) }

    /** The native of onboarding [page]'s `bottom_slot`, else its `top_slot`, into the cache (a banner slot loads in its own view). */
    private fun prefetchPageNative(c: Context, page: String) {
        if (!AdConfig.placementOn(c, "onboarding") || !AdConfig.allows(c, "native")) return
        val o = listOf("bottom_slot", "top_slot").map { AdConfig.obj(c, "onboarding_ads", "onboarding", page, it) }.firstOrNull { o ->
            o != null && o.optBoolean("enabled", false) && o.optString("type").trim().lowercase() in setOf("big_native", "mid_native", "mid2_native", "native_banner")
        } ?: return
        Ads.dbg("smart preload: $page native")
        Ads.preloadNative(c, o.optString("ad_unit_id").trim().ifBlank { AdConfig.str(c, "googleNative") }, force = true)
    }

    private fun uninstallPage(c: Context, page: String, key: String) =
        AdConfig.placementOn(c, "uninstall") && AdConfig.obj(c, "uninstall_flow", "pages", page)?.optBoolean(key) == true

    // ---------------- Slot plumbing ----------------

    /**
     * Clears [container] (and the ad it held), then runs [fill] once ads are ready, while [owner] lives.
     * [refresh]: a new ad each time the screen comes back after being hidden (another screen or activity on top, a full-screen
     * ad, Home and back), as the reference app's refreshKey.
     */
    private fun slot(owner: LifecycleOwner, container: ViewGroup, refresh: Boolean = false, fill: (Context) -> Unit) {
        clear(container)
        val job = owner.lifecycleScope.launch {
            Ads.ready.first { it }
            fill(container.context)
        }
        cleanup(container) { job.cancel() }
        if (!refresh) return
        var hidden = false
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> hidden = true
                androidx.lifecycle.Lifecycle.Event.ON_START -> if (hidden) container.post { slot(owner, container, true, fill) }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(obs)
        cleanup(container) { owner.lifecycle.removeObserver(obs) }
    }

    /** Adds [block] to what [clear] runs for [container]; it also runs when [owner]'s lifecycle ends. */
    private fun cleanup(container: ViewGroup, block: () -> Unit) {
        @Suppress("UNCHECKED_CAST")
        val list = (container.getTag(R.id.ad_slot_cleanup) as? MutableList<() -> Unit>) ?: mutableListOf<() -> Unit>().also { container.setTag(R.id.ad_slot_cleanup, it) }
        list += block
    }

    internal fun clear(container: ViewGroup) {
        @Suppress("UNCHECKED_CAST")
        (container.getTag(R.id.ad_slot_cleanup) as? MutableList<() -> Unit>)?.let { l -> l.toList().also { l.clear() }.forEach { it() } }
        container.removeAllViews()
        container.isVisible = false
    }

    private fun onDestroy(owner: LifecycleOwner, block: () -> Unit): () -> Unit {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_DESTROY) block() }
        owner.lifecycle.addObserver(obs)
        return { owner.lifecycle.removeObserver(obs); block() }
    }

    private fun show(container: ViewGroup, v: View) {
        container.removeAllViews()
        container.addView(v, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        container.isVisible = true
    }

    private fun hide(container: ViewGroup) { container.removeAllViews(); container.isVisible = false }

    /** A house card when house ads are on, else nothing (a window with no activity cannot open one). */
    private fun houseOrHide(container: ViewGroup, big: Boolean, placement: String) {
        val c = container.context
        val h = if (c.activity() != null && HouseAds.on(c)) HouseAds.pick(c, placement) else null
        if (h == null) hide(container) else show(container, houseView(c, h, big) { c.activity()?.let { HouseAds.open(it, h, placement) } })
    }

    // ---------------- Banner ----------------

    /** Banner sized by [type]: adaptive (default), inline, normal (320×50) or collapsible (adaptive, collapses to the edge it sits at: [top] or bottom). */
    internal fun bannerAd(owner: LifecycleOwner, container: ViewGroup, unit: String, type: String, placement: String, maxHeightDp: Int? = null, fallback: String = "nb", top: Boolean = false) {
        val ctx = container.context
        if (unit.isBlank()) return bannerFailed(owner, container, placement, fallback)
        val t = type.trim().lowercase()
        val frame = FrameLayout(ctx)
        val skeleton = if (Ads.online(ctx)) SkeletonBlock(ctx, if (fallback.startsWith("caller_") || placement == com.contacts.phone.sms.call.blocker.sms.SmsAlertConfig.SCREEN) 0f else ctx.dp(8).toFloat()).also {
            frame.addView(it, FrameLayout.LayoutParams(MATCH_PARENT, ctx.dp(if (t == "inline") maxHeightDp ?: 250 else BANNER_DP), Gravity.CENTER))
        } else null
        show(container, frame)
        var view: AdView? = null
        var alive = true
        cleanup(container, onDestroy(owner) { alive = false; view?.destroy(); view = null })
        container.doOnLayout {
            if (!alive) return@doOnLayout
            val width = ((container.width - container.paddingLeft - container.paddingRight) / ctx.resources.displayMetrics.density).toInt()
                .takeIf { it > 0 } ?: (ctx.resources.configuration.screenWidthDp)
            view = AdView(ctx).apply {
                setAdSize(when (t) {
                    "normal" -> AdSize.BANNER
                    "inline" -> maxHeightDp?.let { AdSize.getInlineAdaptiveBannerAdSize(width, it) } ?: AdSize.getCurrentOrientationInlineAdaptiveBannerAdSize(ctx, width)
                    else -> AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(ctx, width)
                })
                adUnitId = unit
                adListener = object : AdListener() {
                    override fun onAdLoaded() { skeleton?.let(frame::removeView); Ads.ev(ctx, "ad_load_success", "banner", placement) }
                    override fun onAdFailedToLoad(e: LoadAdError) {
                        Ads.ev(ctx, "ad_load_failed", "banner", placement, "error_code" to e.code)
                        if (alive) bannerFailed(owner, container, placement, fallback)
                    }
                    override fun onAdClicked() { Ads.skipNextAppOpen = true; Ads.ev(ctx, "ad_click", "banner", placement) }
                    override fun onAdImpression() { Ads.ev(ctx, "ad_show", "banner", placement); Ads.ev(ctx, "ad_imp", "banner", placement) }
                }
                Ads.ev(ctx, "ad_request", "banner", placement)
                setOnPaidEventListener { Revenue.paid(ctx, it, "banner", unit, responseInfo, placement) }
                val request = AdRequest.Builder()
                if (t == "collapsible") request.addNetworkExtrasBundle(AdMobAdapter::class.java, Bundle().apply { putString("collapsible", if (top) "top" else "bottom") })
                loadAd(request.build())
            }
            frame.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
        }
    }

    /** Banner failed: a native banner ([type]) in its place (RC `banner_fallback_native`, default on); its own failure shows the custom ad. */
    private fun bannerFailed(owner: LifecycleOwner, container: ViewGroup, placement: String, type: String) {
        val c = container.context
        if (type.startsWith("caller_")) callerEdge(container, false)
        if (placement == com.contacts.phone.sms.call.blocker.sms.SmsAlertConfig.SCREEN) smsEdge(container, false)
        if (AdConfig.root(c).optBoolean("banner_fallback_native", true) && AdConfig.allows(c, "native") && AdConfig.bool(c, "NativeAd"))
            nativeAd(owner, container, AdConfig.str(c, "googleNative"), type, placement)
        else houseOrHide(container, big = false, placement)
    }

    // ---------------- Native ----------------

    /** A native ad card in the app's colours. [type]: big (large media), mid (small media), mid2 (no media), nb (one row). */
    internal fun nativeAd(owner: LifecycleOwner, container: ViewGroup, unit: String, type: String, placement: String) {
        val ctx = container.context
        val t = type.trim().lowercase()
        if (unit.isBlank()) return houseOrHide(container, big = t in setOf("big", "mid"), placement)
        var alive = true
        var ad: NativeAd? = null
        cleanup(container, onDestroy(owner) { alive = false; ad?.destroy(); ad = null })
        val put = { loaded: NativeAd ->
            loaded.setOnPaidEventListener { v -> Revenue.paid(ctx, v, "native", unit, loaded.responseInfo, placement) }
            ad = loaded
            show(container, nativeView(ctx, loaded, t))
            if (unit == AdConfig.str(ctx, "googleNative")) Ads.preloadNative(ctx, unit) // a unit of one screen only would wait there unseen
        }
        val ready = Ads.takeNative(unit, placement)
        if (ready != null) return put(ready)
        if (Ads.online(ctx)) show(container, nativeShimmer(ctx, t)) else hide(container)
        Ads.ev(ctx, "ad_request", "native", placement)
        AdLoader.Builder(ctx, unit)
            .forNativeAd {
                Ads.ev(ctx, "ad_load_success", "native", placement)
                if (!alive) return@forNativeAd it.destroy()
                put(it)
            }
            .withAdListener(object : AdListener() {
                override fun onAdFailedToLoad(e: LoadAdError) {
                    Ads.ev(ctx, "ad_load_failed", "native", placement, "error_code" to e.code)
                    if (alive) houseOrHide(container, big = t in setOf("big", "mid"), placement)
                }
                override fun onAdClicked() { Ads.skipNextAppOpen = true; Ads.ev(ctx, "ad_click", "native", placement) }
                override fun onAdImpression() { Ads.ev(ctx, "ad_show", "native", placement); Ads.ev(ctx, "ad_imp", "native", placement) }
            })
            .withNativeAdOptions(NativeAdOptions.Builder().build())
            .build().loadAd(AdRequest.Builder().build())
    }

    private fun layoutOf(type: String) = when (type) {
        "big" -> R.layout.ad_native_big
        "mid" -> R.layout.ad_native_mid
        "nb" -> R.layout.ad_native_banner
        "caller_nb" -> R.layout.ad_caller_nb
        "caller_mid" -> R.layout.ad_caller_mid
        "caller_big" -> R.layout.ad_caller_big
        else -> R.layout.ad_native_mid2
    }

    /** A loaded native in the shared ad_native_* layout of [type], with RC `native_style` colours, registered on a NativeAdView. */
    internal fun nativeView(c: Context, ad: NativeAd, type: String): NativeAdView {
        val view = NativeAdView(c)
        val card = LayoutInflater.from(c).inflate(layoutOf(type), view, false)
        view.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val headline = card.findViewById<TextView>(R.id.adHeadline)
        val body = card.findViewById<TextView>(R.id.adBody)
        val cta = card.findViewById<TextView>(R.id.adCta)
        val icon = card.findViewById<ImageView>(R.id.adIcon)
        card.findViewById<ViewGroup?>(R.id.adMedia)?.let { slot ->
            // mid: FIT_CENTER, most creatives are ~1.91:1 and CENTER_CROP in the 150×120 box cut off their sides.
            val media = MediaView(c).apply { if (type == "mid" || type.startsWith("caller_")) setImageScaleType(ImageView.ScaleType.FIT_CENTER) }
            slot.addView(media, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            view.mediaView = media
        }
        style(c, card, headline, body, cta)
        headline.text = ad.headline
        body.text = ad.body
        body.isVisible = !ad.body.isNullOrBlank()
        cta.text = ad.callToAction ?: c.getString(R.string.ads_open)
        val d = ad.icon?.drawable
        icon.setImageDrawable(d)
        icon.isVisible = d != null
        view.headlineView = headline; view.bodyView = body; view.callToActionView = cta; view.iconView = icon
        view.setNativeAd(ad)
        return view
    }

    /**
     * RC `native_style` of this user's half (organic / paid): `light` and `dark` objects of hex colours (card, title, body,
     * cta, cta_text, border), picked by the app's theme; flat keys work for both themes. A missing key keeps the layout's colour.
     */
    private fun style(c: Context, card: View, title: TextView, body: TextView, cta: TextView) {
        val all = AdConfig.obj(c, "native_style") ?: return
        val s = all.optJSONObject(if (isDark(c)) "dark" else "light") ?: all
        fun hex(key: String) = s.optString(key).trim().takeIf { it.isNotEmpty() }?.let { runCatching { android.graphics.Color.parseColor(it) }.getOrNull() }
        hex("card")?.let { card.painter()?.fill = it }
        hex("border")?.let { card.painter()?.stroke = it }
        hex("title")?.let(title::setTextColor)
        hex("body")?.let(body::setTextColor)
        hex("cta")?.let { cta.painter()?.fill = it }
        hex("cta_text")?.let(cta::setTextColor)
    }

    /** A house ad in a slot: the one-row card ([big] false, banners) or the big card with the banner image (natives). */
    internal fun houseView(c: Context, h: House, big: Boolean, onOpen: () -> Unit): View {
        val card = LayoutInflater.from(c).inflate(if (big) R.layout.ad_native_big else R.layout.ad_native_banner, FrameLayout(c), false)
        card.findViewById<TextView>(R.id.adHeadline).text = h.title
        card.findViewById<TextView>(R.id.adBody).apply { text = h.description; isVisible = h.description.isNotBlank() }
        card.findViewById<TextView>(R.id.adCta).apply { text = h.button; setOnClickListener { onOpen() } }
        // No or broken `icon` link in RC: the app's own icon.
        card.findViewById<ImageView>(R.id.adIcon).load(h.icon.ifBlank { null }) {
            placeholder(R.mipmap.ic_launcher); error(R.mipmap.ic_launcher); fallback(R.mipmap.ic_launcher)
        }
        card.findViewById<ViewGroup?>(R.id.adMedia)?.let { slot ->
            slot.isVisible = h.image.isNotBlank()
            if (h.image.isNotBlank()) slot.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; load(h.image) }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        card.setOnClickListener { onOpen() }
        return card
    }

    /** A native ad's outline in the card's own colours (media, icon, two text lines, button), sized like the real ad. */
    private fun nativeShimmer(c: Context, t: String): View {
        if (t.startsWith("caller_")) return callerShimmer(c, t)
        fun block(w: Int, h: Int, r: Int = 8, weight: Float = 0f) = SkeletonBlock(c, c.dp(r).toFloat()) to
            LinearLayout.LayoutParams(if (w < 0) w else c.dp(w), c.dp(h), weight)
        fun LinearLayout.add(p: Pair<View, LinearLayout.LayoutParams>, top: Int = 0, start: Int = 0) =
            addView(p.first, p.second.apply { topMargin = c.dp(top); marginStart = c.dp(start) })
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(12), c.dp(12), c.dp(12), c.dp(12))
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(c, R.color.surface)); cornerRadius = c.dp(18).toFloat()
                setStroke(c.dp(1), ContextCompat.getColor(c, R.color.line))
            }
        }
        if (t == "big") card.add(block(MATCH_PARENT, 170, 12))
        val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        if (t == "mid") row.add(block(150, 120, 12)) else row.add(block(40, 40, 20))
        val texts = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        if (t == "mid") texts.add(block(40, 40, 12))
        val tw = { f: Float -> SkeletonBlock(c, c.dp(8).toFloat(), f) }
        texts.addView(tw(0.6f), LinearLayout.LayoutParams(MATCH_PARENT, c.dp(13)).apply { if (t == "mid") topMargin = c.dp(8) })
        texts.addView(tw(0.85f), LinearLayout.LayoutParams(MATCH_PARENT, c.dp(10)).apply { topMargin = c.dp(8) })
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = c.dp(10) })
        if (t == "nb") row.add(block(76, 34, 17), start = 10)
        card.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { if (t == "big") topMargin = c.dp(10) })
        if (t != "nb") card.add(block(MATCH_PARENT, 44, 22), top = 10)
        return card
    }

    /** One placeholder block with the sweep that runs over it while an ad loads (1.3 s, linear); [fraction] of the width is drawn. */
    /** The popup ad's own layout of type [t] with its parts as shimmer blocks, so it is exactly as tall as the ad that replaces it. */
    private fun callerShimmer(c: Context, t: String): View {
        val card = LayoutInflater.from(c).inflate(layoutOf(t), FrameLayout(c), false)
        style(c, card, card.findViewById(R.id.adHeadline), card.findViewById(R.id.adBody), card.findViewById(R.id.adCta)) // RC card colours from the first frame
        fun swap(id: Int, radius: Int, fraction: Float = 1f) {
            val v = card.findViewById<View?>(id) ?: return
            val p = v.parent as ViewGroup
            val at = p.indexOfChild(v)
            v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val lp = v.layoutParams as LinearLayout.LayoutParams
            if (lp.height == WRAP_CONTENT) lp.height = v.measuredHeight
            if (lp.width == WRAP_CONTENT) lp.width = if (id == R.id.adHeadline) MATCH_PARENT else v.measuredWidth
            p.removeViewAt(at)
            p.addView(SkeletonBlock(c, c.dp(radius).toFloat(), fraction), at, lp)
        }
        swap(R.id.adIcon, 8); swap(R.id.adHeadline, 5, .6f); swap(R.id.adBody, 5, .85f); swap(R.id.adMedia, 8); swap(R.id.adCta, 8)
        return card
    }

    /** A banner's outline while it loads. */
    private const val BANNER_DP = 56
    /** The tallest inline banner in the caller popup; a shorter ad makes the popup shorter. */
    private const val CALLER_INLINE_DP = 300

    private class SkeletonBlock(c: Context, private val radius: Float = c.dp(8).toFloat(), private val fraction: Float = 1f) : View(c) {
        private val base = ContextCompat.getColor(c, R.color.line)
        private val light = (base and 0x00FFFFFF) or (((base ushr 24) * 3 / 10) shl 24)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        override fun onDraw(canvas: Canvas) {
            val w = width * fraction
            val x = -0.4f + 1.8f * ((SystemClock.uptimeMillis() % 1300) / 1300f)
            val stops = floatArrayOf(0f, (x - 0.25f).coerceIn(0f, 1f), x.coerceIn(0f, 1f), (x + 0.25f).coerceIn(0f, 1f), 1f)
            paint.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(base, base, light, base, base), stops, Shader.TileMode.CLAMP)
            rect.set(0f, 0f, w, height.toFloat())
            canvas.drawRoundRect(rect, radius, radius, paint)
            postInvalidateOnAnimation()
        }
    }

    // ---------------- Helpers ----------------

    private fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    internal fun isDark(c: Context) = (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    internal fun Context.activity(): Activity? {
        var x: Context? = this
        while (x is ContextWrapper) { if (x is Activity) return x; x = x.baseContext }
        return null
    }
}
