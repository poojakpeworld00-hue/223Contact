package com.contacts.phone.sms.call.blocker.ui.uninstall

import com.contacts.phone.sms.call.blocker.ui.settings.titles
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.SetFragmentUninstallBinding
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.settings.bind

/** Uninstall step 1 ("Before you go"): go ad-free instead, or go on to the reason. */
class UninstallFragment : Fragment() {
    private var _b: SetFragmentUninstallBinding? = null
    private val b get() = _b!!

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) =
        SetFragmentUninstallBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.root.applySystemBars()
        b.top.back.setOnClickListener { UninstallFlow.toReason(this) }
        UninstallFlow.onBack(this) { UninstallFlow.toReason(this) }
        b.top.titles(R.string.set_un_eyebrow, R.string.set_un_title)
        b.rowAdFree.bind(R.drawable.ic_zap, R.color.amber_soft, R.color.on_amber, R.string.set_un_adfree, R.string.set_un_adfree_sub, trail = R.drawable.ic_chevron_right, tile = 44, padV = 14)
        b.rowAdFree.root.setOnClickListener { Nav.open(this, R.id.adFree) }
        b.keep.setOnClickListener { UninstallFlow.keep(this) }
        b.next.setOnClickListener { UninstallFlow.toReason(this) }
        AdSlots.uninstallNative(viewLifecycleOwner, b.adSlot, "sorry")
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
