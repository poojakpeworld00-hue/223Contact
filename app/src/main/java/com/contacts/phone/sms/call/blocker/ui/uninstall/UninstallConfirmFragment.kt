package com.contacts.phone.sms.call.blocker.ui.uninstall

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.SetFragmentUninstallConfirmBinding
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.settings.bind
import com.contacts.phone.sms.call.blocker.ui.settings.titles

/** Uninstall step 3: what stops working, then "Keep Contacts" or the system uninstaller. */
class UninstallConfirmFragment : Fragment() {
    private val vm by appViewModel { UninstallViewModel(settings, blocks.blocked.value.size, lookupNumber.recent.size) }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        val b = SetFragmentUninstallConfirmBinding.inflate(i, c, false)
        b.root.applySystemBars()
        // No back arrow: back here means "go on", which an arrow would misstate.
        b.top.back.visibility = View.GONE
        b.top.titles(R.string.set_un_confirm_eyebrow, R.string.set_un_confirm_bar_title)
        b.rowCallerId.bind(R.drawable.ic_id_card, R.color.danger_soft, R.color.on_danger_soft, R.string.set_un_lose_caller_id, trail = R.drawable.ic_close, trailSize = 16, tile = 38, glyph = 17, titleSp = 15f)
        b.rowBlocked.bind(R.drawable.ic_block, R.color.danger_soft, R.color.on_danger_soft, R.string.set_un_lose_blocked, trail = R.drawable.ic_close, trailSize = 16, tile = 38, glyph = 17, titleSp = 15f)
        b.rowLookups.bind(R.drawable.ic_clock, R.color.danger_soft, R.color.on_danger_soft, R.string.set_un_lose_lookups, trail = R.drawable.ic_close, trailSize = 16, tile = 38, glyph = 17, titleSp = 15f)
        b.rowBlocked.title.text = resources.getQuantityString(R.plurals.set_un_lose_blocked_n, vm.blockedCount, vm.blockedCount)
        b.rowLookups.title.text = resources.getQuantityString(R.plurals.set_un_lose_lookups_n, vm.lookupCount, vm.lookupCount)
        b.keep.setOnClickListener { UninstallFlow.keep(this) }
        b.uninstall.setOnClickListener { UninstallFlow.finish(requireActivity()) }
        return b.root
    }

    override fun onViewCreated(view: View, s: Bundle?) {
        UninstallFlow.onBack(this) { UninstallFlow.finish(requireActivity()) }
        AdSlots.uninstallNative(viewLifecycleOwner, SetFragmentUninstallConfirmBinding.bind(view).adSlot, "thanks")
    }
}
