package com.contacts.phone.sms.call.blocker.ui.access

import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.ui.onboarding.stepControls
import com.contacts.phone.sms.call.blocker.ui.navigation.FirstRunSteps
import android.os.Bundle
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.databinding.AccFragmentBinding
import com.contacts.phone.sms.call.blocker.databinding.AccGuideBinding
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.onboarding.OnbAnim
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Special access page: args `kind` "overlay" | "fsi", `onboarding` = a first-run step. "fsi" is the AccessFsi page;
 * "overlay" is the AccessOverlay bottom sheet (the AccessGuide layout over a dimmed ground).
 * Turn on opens the system switch with the guide on top, polls while the user is there and comes back once it is on.
 */
class AccessFragment : Fragment() {
    private val kind get() = arguments?.getString("kind") ?: SpecialAccess.FSI
    private val onboarding get() = arguments?.getBoolean("onboarding") == true
    /** Where it was asked from (Analytics.perm). */
    private val place get() = arguments?.getString("place") ?: if (onboarding) Perms.FIRST_RUN else Perms.HOME

    private var finished = false
    private val request by lazy { AccessRequest(this, kind, place, onReturnedDenied = { if (onboarding) done() }) { done() } }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View =
        if (kind == SpecialAccess.OVERLAY) AccGuideBinding.inflate(i, c, false).root else AccFragmentBinding.inflate(i, c, false).root

    override fun onViewCreated(view: View, s: Bundle?) {
        if (s == null) {
            // A first-run page counts toward its ask limits (Perms.pageDue); other places counted when they opened it.
            if (onboarding) Perms.asked(requireContext(), Perms.FIRST_RUN, listOf(if (kind == SpecialAccess.OVERLAY) Perms.P.OVERLAY else Perms.P.FSI))
            Analytics.perm(requireContext(), "shown", kind, place)
        }
        if (kind == SpecialAccess.OVERLAY) sheet(AccGuideBinding.bind(view), s == null) else page(AccFragmentBinding.bind(view))
    }

    /** AccessOverlay: scrim over the ground, the highlighted Contacts row (tap hand) and the sheet with Not now / Turn on. */
    private fun sheet(b: AccGuideBinding, animate: Boolean) {
        val ctx = requireContext()
        b.root.background = LayerDrawable(arrayOf(ColorDrawable(ctx.getColor(R.color.ground)), ColorDrawable(ctx.getColor(R.color.scrim))))
        b.accGuideSheetTitle.setText(R.string.acc_head_overlay)
        b.accGuideSheetText.setText(R.string.acc_text_overlay)
        b.accGuideHint.setText(R.string.acc_guide_hint_overlay)
        b.accGuideEnable.setText(R.string.acc_turn_on)
        b.accSwContacts.setChecked(true, false)
        b.accSwContacts.isClickable = false
        b.accGuideSheet.applySystemBars(top = false, bottom = true)
        // tapHand, as in AccessGuideActivity.
        b.accGuideHand.kf(1800) {
            ease = Ease.easeInOut
            tx(0f to 6f, .4f to 0f, .6f to 0f, 1f to 6f); ty(0f to 10f, .4f to 0f, .6f to 0f, 1f to 10f)
            scale(0f to 1f, .4f to 1f, .5f to .88f, .6f to 1f, 1f to 1f)
        }
        if (animate) b.accGuideBottom.post {
            b.accGuideBottom.translationY = b.accGuideBottom.height.toFloat()
            b.accGuideBottom.animate().translationY(0f).setDuration(700).setInterpolator(PathInterpolator(.2f, .8f, .2f, 1f))
        }
        b.accGuideNotNow.setOnClickListener { if (onboarding) done() else Nav.back(this) }
        b.accGuideEnable.setOnClickListener { request() }
    }

    /** AccessFsi page. */
    private fun page(b: AccFragmentBinding) {
        b.accChip.setText(R.string.acc_chip_fsi)
        b.accHead.setText(R.string.acc_head_fsi)
        b.accText.setText(R.string.acc_text_fsi)
        b.accPhoneOverlay.root.isVisible = false
        b.accPhoneFsi.accFsiCaller.root.setPadding(0, 0, 0, 0)
        b.accPhoneFsi.accFsiCaller.accCallerSub.setText(R.string.acc_m_ended)
        b.root.applySystemBars()
        OnbAnim.loops(b.accPhoneFsi.root)
        OnbAnim.loops(b.accGlow)
        if (onboarding) {
            AdSlots.onboardingPreload(requireContext(), "fsi")
            AdSlots.onboardingSlot(viewLifecycleOwner, b.adTop, "fsi", "top_slot")
            AdSlots.onboardingSlot(viewLifecycleOwner, b.adBottom, "fsi", "bottom_slot")
            b.accNotNow.isVisible = FirstRunSteps.skip(requireContext(), "fsi")
            stepControls("fsi", R.id.access, ::skip)
        }
        b.accBack.setOnClickListener { if (onboarding) requireActivity().onBackPressedDispatcher.onBackPressed() else Nav.back(this) }
        b.accNotNow.setOnClickListener { if (onboarding) skip() else Nav.back(this) }
        b.accTurnOn.setOnClickListener { request() }
    }

    /** First run without the switch: RC `on_continue` first; granting moves on without it, as on the overlay page. */
    private fun skip() = Ads.flow(requireActivity(), AdSlots.onboardingContinue(requireContext(), "fsi"), "fsi", "onboarding") { done() }

    override fun onCreate(s: Bundle?) { super.onCreate(s); request } // registers its launcher before STARTED

    private fun request() = request.start()

    // Opened (or come back to) with the switch already on: nothing to ask.
    override fun onResume() { super.onResume(); if (SpecialAccess.granted(requireContext(), kind)) done() }

    /** Granted or skipped: the next first-run step, else back where we came from. */
    private fun done() {
        if (finished || view == null) return
        finished = true
        if (onboarding) Nav.firstRunNext(this, R.id.access) else Nav.back(this)
    }
}
