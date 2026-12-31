package com.contacts.phone.sms.call.blocker.ui.messages

import com.contacts.phone.sms.call.blocker.ui.onboarding.stepControls
import androidx.core.view.isVisible
import com.contacts.phone.sms.call.blocker.ui.navigation.FirstRunSteps
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.databinding.MsgSmsPermissionBinding
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.onboarding.onbDots
import com.contacts.phone.sms.call.blocker.ui.onboarding.onbLightIcons
import com.contacts.phone.sms.call.blocker.ui.onboarding.onbScreen

/**
 * "SMS sender names" (design "SmsPermission"): the last first-run step, or a page opened from the Messages tab.
 * "Show sender names" asks for SMS (only a short message after two refusals); then first run moves on, otherwise the page closes.
 */
class SmsPermissionFragment : Fragment(R.layout.msg_sms_permission) {
    private val onboarding get() = arguments?.getBoolean("onboarding") == true
    private val place get() = if (onboarding) "onboarding_sms" else "messages"
    private var left = false

    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val c = context ?: return@registerForActivityResult
        Perms.answered(c, place, Perms.P.SMS)
        if (onboarding || Perms.sms(c)) done()
    }

    override fun onViewCreated(view: View, s: Bundle?) {
        val b = MsgSmsPermissionBinding.bind(view)
        onbScreen(b.hero, b.content, b.root)
        b.dots.onbDots(1, 2)
        b.dots.contentDescription = getString(R.string.onb_step_of, 2, 2)
        if (onboarding) {
            b.notNow.isVisible = FirstRunSteps.skip(requireContext(), "sms")
            stepControls("sms", R.id.smsPermission, ::done)
        }
        b.notNow.setOnClickListener { done() }
        b.cta.setOnClickListener {
            val c = requireContext()
            when {
                Perms.sms(c) -> done()
                Perms.blocked(c, place, Perms.P.SMS) -> done()
                else -> {
                    // First run: counts toward the page's ask limits (Perms.pageDue), as the reference's SMS page.
                    if (onboarding) Perms.asked(c, Perms.FIRST_RUN, listOf(Perms.P.SMS))
                    Analytics.perm(c, "shown", "sms", place)
                    ask.launch(Perms.SMS)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        onbLightIcons(true)
    }

    override fun onPause() { onbLightIcons(false); super.onPause() }

    private fun done() {
        if (left || view == null) return
        left = true
        if (onboarding) Nav.firstRunNext(this, R.id.smsPermission) else Nav.back(this)
    }
}
