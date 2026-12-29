package com.contacts.phone.sms.call.blocker.ui.onboarding

import com.contacts.phone.sms.call.blocker.MainActivity
import com.contacts.phone.sms.call.blocker.ui.uninstall.UninstallFlow
import android.animation.ValueAnimator
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Shader
import android.os.Bundle
import com.contacts.phone.sms.call.blocker.data.local.syncUserSource
import io.lighthouse.push.LightHouse
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.animation.doOnEnd
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.databinding.OnbFragmentSplashBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.ui.common.PermAsker
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Brand splash (design "Splash"), in the reference app's order: Remote Config + consent + Mobile Ads ([Ads.start]) and the
 * splash ad load ([Ads.loadSplash], RC `splash`: rule, flow, wait_ms) while the ~1.7 s loader plays. When both are done:
 * the first onboarding native is prefetched, the `splash` permission step runs (RC perm_placement), the loaded splash ad shows, then Home when onboarded, else the first first-run step.
 * Returning users skip this screen; MainActivity does their start-up work (the reference quietStart).
 */
class SplashFragment : Fragment(R.layout.onb_fragment_splash) {
    private val perm = PermAsker(this)

    override fun onViewCreated(view: View, s: Bundle?) {
        val b = OnbFragmentSplashBinding.bind(view)
        b.root.applySystemBars()
        val activity = requireActivity()
        // From the Uninstall shortcut: a plain spinner, no permissions and no splash ad; the funnel's own `splash_ad` instead.
        val uninstall = (activity as? MainActivity)?.action == MainActivity.UNINSTALL
        if (uninstall) uninstallLook(b.root)
        // Once per launch: a recreated splash keeps waiting on the load already running; after process death it starts again.
        if (s == null || !started) {
            started = true
            SplashOrbit.startedAt = 0L
            Analytics.log(activity, "splash_open")
            Analytics.log(activity, "app_start", "cold" to true, "ms" to (android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()))
            // RC, consent and MobileAds start now; the install source only picks the half (Ads.start).
            Ads.prefetch(activity)
            adsStarted = false
            attributed = kotlinx.coroutines.CompletableDeferred()
            val done = attributed
            LightHouse.resolveAttribution {
                syncUserSource(activity, it)
                done.complete(Unit)
            }
        }
        if (!uninstall) shine(b.name)
        // The bar creeps to 90% while start-up runs (up to ~5 s for the splash ad), then fills before moving on.
        val bar = fill(b.fill, 0.9f, 4000, DecelerateInterpolator())
        viewLifecycleOwner.lifecycleScope.launch {
            val shown = launch { delay(1700) }
            attributed.await()
            // From the live view, not the callback above: the first launch recreates the activity, and a load tied to the old one never ran.
            if (!adsStarted) {
                adsStarted = true
                Ads.start(activity)
                if (!uninstall) Ads.loadSplash(activity)
                Ads.whenReadyOnce { UninstallFlow.syncShortcut(activity) }
            }
            shown.join()
            if (uninstall) return@launch Ads.whenReadyOnce {
                if (this@SplashFragment.view == null || activity.isFinishing || activity.isDestroyed) return@whenReadyOnce
                AdSlots.uninstallPreload(activity, null)
                UninstallFlow.splashAd(activity, ::route)
            }
            Ads.splashLoaded {
                if (this@SplashFragment.view == null || activity.isFinishing || activity.isDestroyed) return@splashLoaded
                AdSlots.prefetchFirstNative(activity)
                bar.cancel()
                // The `splash` permissions of RC perm_placement (allowed or not), then the loaded splash ad.
                fill(b.fill, 1f, 250, null).doOnEnd { if (view != null && !activity.isFinishing) perm.step(Perms.SPLASH) { if (!activity.isFinishing) Ads.splash(activity, ::route) } }
            }
        }
    }

    /** Reference UninstallSplash: no app logo or theme, just a spinner (and "Uninstalling…" on `advance`). */
    private fun uninstallLook(root: android.view.ViewGroup) {
        val c = root.context
        for (i in 0 until root.childCount) root.getChildAt(i).visibility = View.INVISIBLE
        root.setBackgroundColor(androidx.core.content.ContextCompat.getColor(c, R.color.ground))
        root.addView(android.widget.LinearLayout(c).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            val dp = resources.displayMetrics.density
            fun col(id: Int) = androidx.core.content.ContextCompat.getColor(c, id)
            // Both routes: the uninstall icon in a spinning ring, then "Uninstalling…", like the Progress page.
            addView(android.widget.FrameLayout(c).apply {
                addView(com.google.android.material.progressindicator.CircularProgressIndicator(c).apply {
                    isIndeterminate = true; indicatorSize = (120 * dp).toInt(); trackThickness = (8 * dp).toInt(); indicatorInset = 0
                    setIndicatorColor(col(R.color.primary)); trackColor = col(R.color.line); trackCornerRadius = (4 * dp).toInt()
                }, android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER))
                addView(android.widget.ImageView(c).apply {
                    setImageResource(R.drawable.ic_trash); setColorFilter(col(R.color.danger)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    val pad = (21 * dp).toInt(); setPadding(pad, pad, pad, pad)
                    background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 26 * dp; setColor(col(R.color.raised)) }
                }, android.widget.FrameLayout.LayoutParams((76 * dp).toInt(), (76 * dp).toInt(), android.view.Gravity.CENTER))
            }, android.widget.LinearLayout.LayoutParams((120 * dp).toInt(), (120 * dp).toInt()))
            addView(android.widget.TextView(c).apply {
                setText(R.string.set_un_splash); setTextAppearance(R.style.T_I600); textSize = 17f
                setTextColor(androidx.core.content.ContextCompat.getColor(c, R.color.text)); setPadding(0, (20 * resources.displayMetrics.density).toInt(), 0, 0)
            })
        }, android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER))
    }

    /** Animates the fill's width from where it is to [to] of its track. */
    private fun fill(v: View, to: Float, ms: Long, interp: android.animation.TimeInterpolator?): ValueAnimator {
        val track = (v.parent as View).layoutParams.width
        return ValueAnimator.ofInt(v.layoutParams.width, (track * to).toInt()).apply {
            duration = ms
            interp?.let { interpolator = it }
            addUpdateListener { v.layoutParams.width = it.animatedValue as Int; v.requestLayout() }
            start()
        }
    }

    /** A blue glint runs across the name every 4 s. */
    private fun shine(name: android.widget.TextView) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val w = resources.displayMetrics.widthPixels.toFloat(); val text = name.currentTextColor
        val glint = LinearGradient(-w * .12f, 0f, w * .12f, 0f, intArrayOf(text, 0xFF2C8DF5.toInt(), text), null, Shader.TileMode.CLAMP)
        val at = Matrix()
        name.paint.shader = glint
        name.kf(4000) { ease = Ease.easeInOut; custom(0f to -.2f, .3f to -.2f, .6f to 1.2f, 1f to 1.2f) { at.setTranslate(it * w, 0f); glint.setLocalMatrix(at); name.invalidate() } }
    }

    /** After the splash ad closes; waits until this screen is in front again (a view recreated meanwhile routes itself). */
    private fun route() {
        if (view == null) return
        val owner = viewLifecycleOwner
        owner.lifecycleScope.launch {
            owner.withResumed { disclosure() }
        }
    }

    private fun disclosure() {
        if (disclosing) return
        disclosing = true
        val activity = requireActivity()
        LightHouse.ensureDataDisclosureWithAttribution(activity) { attribution ->
            disclosing = false
            syncUserSource(activity, attribution)
            LightHouse.subscribeAsync()
            if (view == null || activity.isFinishing) return@ensureDataDisclosureWithAttribution
            val owner = viewLifecycleOwner
            owner.lifecycleScope.launch { owner.withResumed { next() } }
        }
    }

    private fun next() {
        val main = activity as? MainActivity
        if (main?.action == MainActivity.UNINSTALL) { main.action = null; return UninstallFlow.start(this, reset = true) }
        if (requireContext().container.settings.onboarded) Nav.reset(this, R.id.home, Nav.home())
        else Nav.firstRunNext(this, null)
    }

    private var disclosing = false

    private companion object {
        var started = false
        var adsStarted = false
        var attributed = kotlinx.coroutines.CompletableDeferred<Unit>()
    }
}
