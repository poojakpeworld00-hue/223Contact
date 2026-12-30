package com.contacts.phone.sms.call.blocker.ui.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.HomeQuickDialBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeQuickRowBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.model.QuickDial
import com.contacts.phone.sms.call.blocker.domain.model.QuickSlot
import com.contacts.phone.sms.call.blocker.ui.block.BlockPickFragment
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import kotlinx.coroutines.launch

/** Quick dial: keys 1 (voicemail) to 9; tap a key to choose its contact, × to free it. */
class QuickDialFragment : Fragment() {
    private var _b: HomeQuickDialBinding? = null
    private val b get() = _b!!

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) = HomeQuickDialBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.root.applySystemBars()
        Nav.backAd(this, "QuickDial", b.back)
        AdSlots.screenBanner(viewLifecycleOwner, b.adBottom, "QuickDial")
        AdSlots.screenNative(viewLifecycleOwner, b.adNative, "QuickDial", defaultType = "mid2")
        load()
    }

    override fun onDestroyView() { super.onDestroyView(); _b = null }

    private fun load() { viewLifecycleOwner.lifecycleScope.launch { render(requireContext().container.getQuickDial()) } }

    private fun render(slots: List<QuickSlot>) = b.card.rows(9, { i, p -> HomeQuickRowBinding.inflate(i, p, false) }) { r, i ->
        val key = i + 1
        val slot = slots.firstOrNull { it.key == key }
        val name = slot?.let { it.name ?: it.number }
        val locked = QuickLock.locked(requireContext(), key, used = slot != null)
        r.qrRule.isVisible = i > 0
        r.qrKey.text = key.toString()
        r.qrAvatar.root.isVisible = key != 1
        r.qrAvatar.bind(slot?.name.orEmpty(), unknown = slot?.name == null, slot?.photo)
        r.qrAvatar.avIcon.setImageResource(if (locked) R.drawable.ic_lock else if (slot == null) R.drawable.ic_plus else R.drawable.ic_user)
        r.qrName.text = name ?: getString(if (key == 1) R.string.home_quick_voicemail else if (locked) R.string.lk_full_locked else R.string.home_quick_add)
        r.qrName.setTextColor(requireContext().col(if (slot == null && key != 1) R.color.link else R.color.text))
        r.qrNum.text = if (key == 1) getString(R.string.home_quick_fixed) else if (locked) getString(R.string.lkx_watch_ad) else slot?.number
        r.qrNum.isVisible = key == 1 || locked || slot?.name != null
        r.qrRemove.isInvisible = slot == null
        r.qrRemove.contentDescription = getString(R.string.home_quick_remove, name, key)
        r.qrRemove.setOnClickListener {
            val settings = requireContext().container.settings
            settings.quickDial = settings.quickDial - key
            load()
        }
        r.qrRow.setOnClickListener { QuickLock.ask(this, key, used = slot != null) { Nav.open(this, R.id.blockPick, BlockPickFragment.quickDial(key)) } }
        r.qrRow.isClickable = key in QuickDial.KEYS
    }
}
