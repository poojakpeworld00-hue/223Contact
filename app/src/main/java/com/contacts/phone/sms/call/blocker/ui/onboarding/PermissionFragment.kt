package com.contacts.phone.sms.call.blocker.ui.onboarding

import androidx.core.view.isVisible
import com.contacts.phone.sms.call.blocker.ui.navigation.FirstRunSteps
import com.contacts.phone.sms.call.blocker.ui.access.SpecialAccess
import com.contacts.phone.sms.call.blocker.ui.access.AccessRequest
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.databinding.OnbFragmentPermissionBinding
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav

/** First-run "Caller card" step (design "Permission"): asks for display-over-other-apps, then moves on. */
class PermissionFragment : Fragment(R.layout.onb_fragment_permission) {
    /** Settings switch with the guide and auto-back; on return, continue granted or not (the reference's first-run access page). */
    private val request = AccessRequest(this, SpecialAccess.OVERLAY, Perms.FIRST_RUN, onReturnedDenied = ::next, onGranted = ::next)

    override fun onViewCreated(view: View, s: Bundle?) {
        val b = OnbFragmentPermissionBinding.bind(view)
        // Counts toward the first-run page's ask limits (Perms.pageDue), like the reference's AccessPage.
        if (s == null) { Perms.asked(requireContext(), Perms.FIRST_RUN, listOf(Perms.P.OVERLAY)); Analytics.perm(requireContext(), "shown", "overlay", Perms.FIRST_RUN) }
        onbScreen(b.hero, b.root, b.scroll) // the root takes the nav bar inset: the ad is pinned under the scroll
        view.findViewById<View>(R.id.permHeader)?.onbRoundBottom(24f, top = true)
        b.dots.onbDots(0, 2)
        b.dots.contentDescription = getString(R.string.onb_step_of, 1, 2)
        AdSlots.onboardingPreload(requireContext(), PAGE)
        AdSlots.onboardingSlot(viewLifecycleOwner, b.adTop, PAGE, "top_slot")
        AdSlots.onboardingSlot(viewLifecycleOwner, b.adBottom, PAGE, "bottom_slot")
        FirstRunSteps.skip(requireContext(), PAGE).let { b.skip.isVisible = it; b.notNow.isVisible = it }
        stepControls(PAGE, R.id.permission, ::skip)
        b.skip.setOnClickListener { skip() }
        b.notNow.setOnClickListener { skip() }
        b.cta.setOnClickListener { request.start() }
    }

    override fun onResume() {
        super.onResume()
        onbLightIcons(true)
    }

    override fun onPause() { onbLightIcons(false); super.onPause() }

    private fun next() { if (view != null) Nav.firstRunNext(this, R.id.permission) }

    /** Skip / Not now: RC `on_continue` first, like the reference; granting moves on without it. */
    private fun skip() = Ads.flow(requireActivity(), AdSlots.onboardingContinue(requireContext(), PAGE), PAGE, "onboarding") { if (view != null) next() }

    private companion object { const val PAGE = "overlay" }
}

/** Blue-hero first-run screens: hero under the status bar, content above the nav bar, the design's animations. */
internal fun onbScreen(hero: View, content: View, root: View) {
    hero.onbRoundBottom(36f)
    hero.applySystemBars(top = true, bottom = false)
    content.applySystemBars(top = false, bottom = true)
    OnbAnim.loops(root)
    OnbAnim.hide(root)
    OnbAnim.entrances(root)
    fitHero(hero, root)
}

/**
 * The design's 460dp hero assumes an 844dp screen with no system bars; on a shorter phone the page overflowed and scrolled
 * (CTA cut off, or Skip under the status bar). Shrinks the hero's picture by the overflow (to 70% at most) and scales its
 * illustration with it, so the page fits.
 */
private fun fitHero(hero: View, root: View) {
    val inner = (hero as? ViewGroup)?.getChildAt(0) as? ViewGroup ?: return
    val decor = inner.getChildAt(0) ?: return
    val page = (root as? ViewGroup)?.getChildAt(0) ?: return
    val base = inner.layoutParams.height.takeIf { it > 0 } ?: return
    root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        val others = page.height - inner.height
        val target = (root.height - others).coerceIn((base * .7f).toInt(), base)
        if (root.height == 0 || target == inner.layoutParams.height) return@addOnLayoutChangeListener
        inner.post {
            inner.updateLayoutParams { height = target }
            decor.updateLayoutParams { height = base } // keeps its design height; the scale below makes it fit
            decor.pivotX = decor.width / 2f
            decor.pivotY = 0f
            decor.scaleX = target / base.toFloat()
            decor.scaleY = target / base.toFloat()
            root.scrollTo(0, 0)
        }
    }
}
