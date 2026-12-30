package com.contacts.phone.sms.call.blocker.ui.uninstall

import com.contacts.phone.sms.call.blocker.ui.settings.titles
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.SetFragmentUninstallReasonBinding
import com.contacts.phone.sms.call.blocker.databinding.SetReasonTileBinding
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.settings.col
import com.contacts.phone.sms.call.blocker.ui.settings.set
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.launch

/** Icons of the six [UNINSTALL_REASONS], in order. */
private val REASON_ICONS = listOf(R.drawable.ic_zap, R.drawable.ic_id_card, R.drawable.ic_alert, R.drawable.ic_refresh, R.drawable.ic_check, R.drawable.ic_more_vert_w3)

/** Uninstall step 2: optional reason (2-column radio tiles) and details. */
class UninstallReasonFragment : Fragment() {
    private var _b: SetFragmentUninstallReasonBinding? = null
    private val b get() = _b!!
    private val vm by appViewModel { UninstallViewModel(settings) }
    private val tiles get() = listOf(b.reason0, b.reason1, b.reason2, b.reason3, b.reason4, b.reason5)

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) =
        SetFragmentUninstallReasonBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.root.applySystemBars()
        b.top.back.setOnClickListener { UninstallFlow.afterReason(this) }
        UninstallFlow.onBack(this) { UninstallFlow.afterReason(this) }
        b.top.titles(R.string.set_un_reason_eyebrow, R.string.set_un_reason_title)
        tiles.forEachIndexed { i, t ->
            t.icon.setImageResource(REASON_ICONS[i])
            t.label.setText(UNINSTALL_REASONS[i])
            t.root.setOnClickListener { vm.pickReason(i) }
        }
        b.details.doAfterTextChanged { vm.setDetails(it?.toString().orEmpty()) }
        b.next.setOnClickListener {
            vm.state.value.reason?.let { com.contacts.phone.sms.call.blocker.Analytics.action(requireContext(), "uninstall_reason", "reason" to resources.getResourceEntryName(UNINSTALL_REASONS[it])) }
            UninstallFlow.afterReason(this)
        }
        AdSlots.uninstallNative(viewLifecycleOwner, b.adSlot, "reason")
        // The keyboard leaves no room for the fixed ad.
        ViewCompat.setOnApplyWindowInsetsListener(b.scroll) { _, insets ->
            _b?.adBox?.isVisible = !insets.isVisible(WindowInsetsCompat.Type.ime())
            insets
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.state.collect { s -> tiles.forEachIndexed { i, t -> render(t, s.reason == i) } }
            }
        }
    }

    /** Picked: 2px azure border, soft fill, surface icon tile, on_soft ink. Otherwise: 1px line border, surface, raised tile, text. */
    private fun render(t: SetReasonTileBinding, on: Boolean) {
        val c = requireContext()
        t.root.painter()?.apply {
            fill = c.col(if (on) R.color.soft else R.color.surface)
            stroke = c.col(if (on) R.color.azure else R.color.line)
            strokeW = (if (on) 2 else 1) * resources.displayMetrics.density
        }
        t.icon.painter()?.fill = c.col(if (on) R.color.surface else R.color.raised)
        val ink = c.col(if (on) R.color.on_soft else R.color.text)
        t.icon.imageTintList = ColorStateList.valueOf(ink)
        t.label.setTextColor(ink)
        t.radio.set(on)
        t.root.isSelected = on
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
