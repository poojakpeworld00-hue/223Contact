package com.contacts.phone.sms.call.blocker.ui.lookup

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.LkFilterChipBinding
import com.contacts.phone.sms.call.blocker.databinding.LkHistoryFragmentBinding
import com.contacts.phone.sms.call.blocker.databinding.LkItemRecentBinding
import com.contacts.phone.sms.call.blocker.databinding.LkSectionLabelBinding
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.Box
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.launch

/** Design "LookupHistory": search, All/Safe/Spam/Business filters, lookups grouped Today / Yesterday / Earlier. */
class LookupHistoryFragment : Fragment() {
    private var _b: LkHistoryFragmentBinding? = null
    private val b get() = _b!!
    private val vm by appViewModel { LookupViewModel(SavedStateHandle(), lookupNumber) }
    private var filter: Verdict? = null
    private var query = ""

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) = LkHistoryFragmentBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.root.applySystemBars()
        AdSlots.screenNative(viewLifecycleOwner, b.adNative, "LookupHistory")
        AdSlots.screenBottom(viewLifecycleOwner, b.adBottom, "LookupHistory")
        AdSlots.hideWithKeyboard(b.adBottom)
        b.back.setOnClickListener { Nav.back(this) }
        b.clearAll.setOnClickListener { vm.clearRecent() }
        b.query.doAfterTextChanged { query = it?.toString().orEmpty().trim(); render(vm.state.value) }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.state.collect { render(it) } }
        }
    }

    override fun onResume() { super.onResume(); vm.reload() }

    override fun onDestroyView() { super.onDestroyView(); _b = null }

    private fun render(s: LookupUiState) {
        if (_b == null) return
        val ctx = requireContext()
        val all = entries(ctx, s.recent)
        b.count.text = resources.getQuantityString(R.plurals.lk_history_count, all.size, all.size)

        b.filters.removeAllViews()
        listOf(null to R.string.lk_all, Verdict.Safe to R.string.lk_safe, Verdict.Spam to R.string.lk_spam, Verdict.Business to R.string.lk_business).forEach { (v, label) ->
            LkFilterChipBinding.inflate(layoutInflater, b.filters, true).apply {
                val on = filter == v
                val fg = ContextCompat.getColor(ctx, if (on) R.color.white else R.color.text)
                this.label.setText(label)
                this.label.setTextColor(fg)
                count.text = (if (v == null) all.size else all.count { it.verdict == v }).toString()
                count.setTextColor(fg)
                root.painter()?.apply {
                    fill = ContextCompat.getColor(ctx, if (on) R.color.primary else R.color.surface)
                    stroke = if (on) 0 else ContextCompat.getColor(ctx, R.color.line)
                    strokeW = if (on) 0f else resources.displayMetrics.density
                }
                root.setOnClickListener { filter = v; render(vm.state.value) }
            }
        }

        // Keep the search field, the filters and the ad (children 0 to 2); groups follow.
        val col = b.column
        while (col.childCount > 3) col.removeViewAt(3)
        val q = query.lowercase()
        val qDigits = query.filter(Char::isDigit)
        val shown = all.filter { e ->
            (filter == null || e.verdict == filter) &&
                (q.isEmpty() || e.name?.lowercase()?.contains(q) == true || (qDigits.isNotEmpty() && e.number.filter(Char::isDigit).contains(qDigits)))
        }
        if (shown.isEmpty()) col.addView(android.widget.TextView(ctx).apply {
            setText(if (all.isEmpty()) R.string.lk_history_empty else R.string.blk_no_match)
            setTextAppearance(R.style.T_I500); textSize = 15f; gravity = android.view.Gravity.CENTER
            setTextColor(ContextCompat.getColor(ctx, R.color.text2))
            setPadding(0, (48 * resources.displayMetrics.density).toInt(), 0, 0)
        })
        val titles = listOf(R.string.lk_today, R.string.lk_yesterday, R.string.lk_earlier)
        shown.groupBy { dayBucket(it.at) }.toSortedMap().forEach { (bucket, list) ->
            LkSectionLabelBinding.inflate(layoutInflater, col, true).root.setText(titles[bucket])
            val card = layoutInflater.inflate(R.layout.lk_history_card, col, false) as Box
            col.addView(card)
            list.forEach { e ->
                if (card.childCount > 0) card.addView(divider(ctx, 68))
                LkItemRecentBinding.inflate(layoutInflater, card, true).apply {
                    bind(e, history = true)
                    root.setOnClickListener { Nav.open(this@LookupHistoryFragment, R.id.lookupResult, Nav.lookup(e.number)) }
                    root.setOnLongClickListener { vm.removeRecent(e.number); Toast.makeText(ctx, R.string.lk_removed, Toast.LENGTH_SHORT).show(); true }
                }
            }
        }
    }
}
