package com.contacts.phone.sms.call.blocker.ui.callerid

import com.contacts.phone.sms.call.blocker.ui.settings.titles
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.call.CallerOverlay
import com.contacts.phone.sms.call.blocker.databinding.SetFragmentCallerIdBinding
import com.contacts.phone.sms.call.blocker.ui.access.SpecialAccess
import com.contacts.phone.sms.call.blocker.ui.block.BlockUi
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.settings.bind
import com.contacts.phone.sms.call.blocker.ui.settings.col
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.launch

/** Caller ID artboard: master switch in the hero, option switches, caller-card preview. */
class CallerIdFragment : Fragment() {
    private var _b: SetFragmentCallerIdBinding? = null
    private val b get() = _b!!
    private val vm by appViewModel { CallerIdViewModel(settings, lookupNumber) }
    private val gate = CallerIdGate(this) { vm }
    private var heroOn: Boolean? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) =
        SetFragmentCallerIdBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.scroll.applySystemBars(bottom = false)
        b.adBar.applySystemBars(top = false)
        Nav.backAd(this, "CallerId", b.top.back)
        AdSlots.screenNative(viewLifecycleOwner, b.adNative, "CallerId")
        AdSlots.screenBottom(viewLifecycleOwner, b.adBottom, "CallerId")
        b.top.titles(R.string.set_cid_eyebrow, R.string.set_cid_title)
        b.heroSwitch.setOnClickListener { gate.setEnabled(!vm.state.value.settings.enabled) }

        b.rowWarn.bind(R.drawable.ic_alert, R.color.danger_soft, R.color.on_danger_soft, R.string.set_cid_warn, R.string.set_cid_warn_sub, switch = true)
        b.rowBlock.bind(R.drawable.ic_block, R.color.danger_soft, R.color.on_danger_soft, R.string.set_cid_block, R.string.set_cid_block_sub, switch = true)
        b.rowCard.bind(R.drawable.ic_layers, R.color.soft, R.color.on_soft, R.string.set_cid_card, R.string.set_cid_card_sub, switch = true)
        // One callerid_toggle (option, on) per switch flip, as the reference.
        fun toggled(option: String, set: (Boolean) -> Unit): (Boolean) -> Unit = { on ->
            com.contacts.phone.sms.call.blocker.Analytics.action(requireContext(), "callerid_toggle", "option" to option, "on" to on)
            set(on)
        }
        b.rowWarn.sw.onChange = toggled("warn_spam", vm::setWarnSpam)
        val blockSpam = toggled("block_spam", vm::setBlockSpam)
        b.rowBlock.sw.onChange = { on ->
            if (on) {
                var allowed = false
                BlockUi.gate(this) { allowed = true; blockSpam(true); b.rowBlock.sw.setChecked(true) }
                if (!allowed) b.rowBlock.sw.setChecked(false) // stays off until the role is granted
            } else blockSpam(false)
        }
        b.rowCard.sw.onChange = toggled("popup") { on -> vm.setPopup(on); if (on) gate.overlay() }

        val preview = View.OnClickListener { CallerOverlay.preview(this, vm.sampleNumber) }
        b.preview.setOnClickListener(preview)
        b.previewChip.setOnClickListener(preview)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.state.collect { s ->
                    val c = s.settings
                    renderHero(c.enabled)
                    b.rowWarn.sw.setChecked(c.warnSpam)
                    b.rowBlock.sw.setChecked(c.blockSpam)
                    b.rowCard.sw.setChecked(c.popup)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
        // The reference's SpecialAccessPrompt(CALLER_ID, ready = enabled): once per permission at this place.
        if (vm.state.value.settings.enabled) SpecialAccess.prompt(this, Perms.CALLER_ID)
    }

    /** Hero switch: on = white track + azure thumb at the end; off = translucent track + white thumb at the start (180 ms, Ease.out). */
    private fun renderHero(on: Boolean) {
        b.heroTitle.setText(if (on) R.string.set_cid_on else R.string.set_cid_off)
        b.heroSub.setText(if (on) R.string.set_cid_on_sub else R.string.set_cid_off_sub)
        b.heroSwitch.isSelected = on
        val c = requireContext()
        b.heroSwitch.painter()?.fill = c.col(if (on) R.color.white else R.color.set_white30)
        b.heroThumb.painter()?.fill = c.col(if (on) R.color.azure else R.color.white)
        val x = (if (on) 20 * resources.displayMetrics.density else 0f) * if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1
        if (heroOn == null) b.heroThumb.translationX = x
        else if (heroOn != on) b.heroThumb.animate().translationX(x).setDuration(180).setInterpolator(Ease.out).start()
        heroOn = on
    }

    override fun onDestroyView() {
        super.onDestroyView()
        heroOn = null
        _b = null
    }
}
