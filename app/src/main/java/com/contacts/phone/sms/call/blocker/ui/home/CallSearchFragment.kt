package com.contacts.phone.sms.call.blocker.ui.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.HomeCallRowBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeCallSearchBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallFilter
import com.contacts.phone.sms.call.blocker.domain.usecase.searchCalls
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.CardPlace
import com.contacts.phone.sms.call.blocker.ui.widget.CardRows
import com.contacts.phone.sms.call.blocker.ui.widget.clipToCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Recents' search: the call log by name or number, all of it until something is typed. */
class CallSearchFragment : Fragment() {
    private var _b: HomeCallSearchBinding? = null
    private val b get() = _b!!
    private val adapter = Adapter()
    private var calls: List<CallEntry>? = null // null: still loading
    private var searching: Job? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) = HomeCallSearchBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, s: Bundle?) {
        b.root.applySystemBars()
        Nav.backAd(this, "CallSearch", b.back)
        AdSlots.screenBanner(viewLifecycleOwner, b.adBottom, "CallSearch")
        AdSlots.hideWithKeyboard(b.adBottom)
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.list.itemAnimator = null
        b.list.addItemDecoration(CardRows(requireContext()) { if (it in adapter.items.indices) adapter.place(it) else null })
        b.clear.setOnClickListener { b.search.text = null }
        b.search.doAfterTextChanged { if (_b != null) show() }
        if (s == null && calls == null) b.search.post { _b?.search?.run { requestFocus(); ViewCompat.getWindowInsetsController(this)?.show(WindowInsetsCompat.Type.ime()) } }
        val repo = requireContext().container.callLogRepo
        viewLifecycleOwner.lifecycleScope.launch {
            // The log's own names at once, the contacts' current ones when they are ready.
            if (calls == null) { calls = runCatching { repo.calls(liveNames = false) }.getOrDefault(emptyList()); show() }
            runCatching { repo.calls(liveNames = true) }.onSuccess { calls = it; show() }
        }
    }

    private fun show() {
        val all = calls ?: return
        val q = b.search.text?.toString().orEmpty()
        b.clear.isVisible = q.isNotEmpty()
        searching?.cancel()
        searching = viewLifecycleOwner.lifecycleScope.launch {
            val found = withContext(Dispatchers.Default) { requireContext().container.filterCalls(searchCalls(all, q), CallFilter.All) }
            val newQuery = adapter.query != q
            adapter.query = q
            // The list's native after three rows, only while nothing is typed: results stay together.
            adapter.items = if (q.isEmpty() && found.size >= 3 && AdSlots.nativeSlotOn(requireContext(), "CallSearch")) found.take(3) + null + found.drop(3) else found
            adapter.notifyDataSetChanged()
            if (newQuery) b.list.scrollToPosition(0)
            b.list.isVisible = found.isNotEmpty()
            b.none.root.isVisible = found.isEmpty()
            if (found.isNotEmpty()) return@launch
            // A number that never called can still be looked up.
            val number = q.trim().takeIf { t -> t.none(Char::isLetter) && t.count(Char::isDigit) >= 7 }
            if (all.isEmpty()) b.none.set(R.drawable.ic_clock, R.string.home_no_calls, R.string.home_no_calls_text, null, null, null)
            else b.none.set(R.drawable.ic_search, R.string.home_no_calls_found, R.string.home_no_calls_found_text, R.drawable.ic_search, if (number != null) R.string.home_look_up else null) {
                Nav.open(this@CallSearchFragment, "CallSearch", R.id.lookup, Nav.lookup(number.orEmpty()))
            }
        }
    }

    private fun open(c: CallEntry) = viewLifecycleOwner.lifecycleScope.launch {
        val saved = requireContext().container.findContact(c.number)
        if (saved != null) Nav.open(this@CallSearchFragment, "CallSearch", R.id.detail, Nav.detail(saved.id))
        else Nav.open(this@CallSearchFragment, "CallSearch", R.id.lookup, Nav.lookup(c.number))
    }

    override fun onDestroyView() { super.onDestroyView(); _b = null }

    private class VH(val r: HomeCallRowBinding?, v: View = r!!.root) : RecyclerView.ViewHolder(v)

    private inner class Adapter : RecyclerView.Adapter<VH>() {
        var items: List<CallEntry?> = emptyList() // null: the native ad
        var query = ""
        fun place(i: Int) = if (items[i] == null) null else CardPlace(first = i == 0 || items[i - 1] == null, last = i == items.lastIndex || items[i + 1] == null, top = if (i == 0) 12 else 0)
        override fun getItemViewType(i: Int) = if (items[i] == null) 1 else 0
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(p: ViewGroup, type: Int) =
            if (type == 1) VH(null, adRow(p, viewLifecycleOwner, "CallSearch", "mid2", 16, 10)) else VH(HomeCallRowBinding.inflate(LayoutInflater.from(p.context), p, false))
        override fun onBindViewHolder(h: VH, i: Int) {
            val c = items[i] ?: return
            val place = place(i) ?: return
            val r = h.r ?: return
            h.itemView.clipToCard(place)
            r.bindCall(c, rule = !place.first)
            r.rowCall.setOnClickListener { Intents.call(requireContext(), c.number) }
            r.row.setOnClickListener { open(c) }
            r.row.setOnLongClickListener { confirmBlock(c.name, c.number); true }
        }
    }
}
