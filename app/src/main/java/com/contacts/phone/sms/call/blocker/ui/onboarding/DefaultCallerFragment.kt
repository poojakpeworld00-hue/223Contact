package com.contacts.phone.sms.call.blocker.ui.onboarding

import androidx.core.view.isVisible
import com.contacts.phone.sms.call.blocker.ui.navigation.FirstRunSteps
import android.app.role.RoleManager
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.databinding.OnbFragmentDefaultCallerBinding
import com.contacts.phone.sms.call.blocker.ui.block.CallBlocking
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav

/** First-run "Spam blocking" step (design "DefaultCaller"): asks to be the caller ID & spam app, then moves on either way. */
class DefaultCallerFragment : Fragment(R.layout.onb_fragment_default_caller) {
    private val role = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { next() }

    override fun onViewCreated(view: View, s: Bundle?) {
        val b = OnbFragmentDefaultCallerBinding.bind(view)
        onbScreen(b.hero, b.root, b.scroll) // the root takes the nav bar inset: the ad is pinned under the scroll
        b.dots.onbDots(1, 2)
        b.dots.contentDescription = getString(R.string.onb_step_of, 2, 2)
        AdSlots.onboardingPreload(requireContext(), PAGE)
        AdSlots.onboardingSlot(viewLifecycleOwner, b.adTop, PAGE, "top_slot")
        AdSlots.onboardingSlot(viewLifecycleOwner, b.adBottom, PAGE, "bottom_slot")
        FirstRunSteps.skip(requireContext(), PAGE).let { b.skip.isVisible = it; b.notNow.isVisible = it }
        stepControls(PAGE, R.id.defaultCaller, ::next)
        b.skip.setOnClickListener { next() }
        b.notNow.setOnClickListener { next() }
        b.cta.setOnClickListener {
            val c = requireContext()
            if (Build.VERSION.SDK_INT < 29 || !CallBlocking.supported(c) || CallBlocking.active(c)) return@setOnClickListener next()
            val intent = c.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
            runCatching { role.launch(intent) }.onFailure { next() }
        }
    }

    override fun onResume() { super.onResume(); onbLightIcons(true) }
    override fun onPause() { onbLightIcons(false); super.onPause() }

    private var left = false

    /** Every way off the page runs RC `on_continue` first, like the reference. */
    private fun next() {
        if (left || !isAdded || view == null) return
        left = true
        Ads.flow(requireActivity(), AdSlots.onboardingContinue(requireContext(), PAGE), PAGE, "onboarding") { if (view != null) Nav.firstRunNext(this, R.id.defaultCaller) }
    }

    private companion object { const val PAGE = "default_caller" }
}
