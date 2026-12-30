package com.contacts.phone.sms.call.blocker.ui.block

import android.os.Bundle
import android.telephony.PhoneNumberUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.BlkPickFragmentBinding
import com.contacts.phone.sms.call.blocker.databinding.BlkPickRowBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.model.CallType
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.QuickDial
import com.contacts.phone.sms.call.blocker.domain.usecase.SearchContactsUseCase
import com.contacts.phone.sms.call.blocker.ui.common.Avatar
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.common.callTime
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.common.photo
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Block "From contacts" / "From recents" as a page (content of designs BlockContacts / BlockRecents / BlockNoMatch):
 * smart search (name starts → word starts → contains → number), a Block pill per row (Blocked chip once blocked),
 * "No matches" with Enter number, and the screen's ad at the bottom. The caller asks for the permission first.
 * With a [key] it chooses the contact for that quick-dial key instead: a row tap saves it and goes back.
 */
class BlockPickFragment : Fragment() {
    private val key get() = arguments?.getInt(ARG_KEY) ?: 0
    private var _b: BlkPickFragmentBinding? = null
    private val b get() = _b!!
    private val recents get() = arguments?.getBoolean(ARG_RECENTS) == true

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) = BlkPickFragmentBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.root.applySystemBars()
        Nav.backAd(this, SCREEN, b.back)
        AdSlots.screenBanner(viewLifecycleOwner, b.adBottom, SCREEN)
        b.title.setText(if (recents) R.string.blk_pick_recents_title else R.string.blk_pick_contacts_title)
        b.search.setHint(if (recents) R.string.blk_search_recents else R.string.blk_search_contacts)
        if (key != 0) {
            b.eyebrow.setText(R.string.home_quick)
            b.title.text = getString(R.string.home_quick_key, key)
            b.enterNumber.isVisible = false
        }
        b.listCard.isVisible = false
        b.label.isVisible = false
        b.clear.setOnClickListener { b.search.text = null }
        b.enterNumber.setOnClickListener { BlockUi.enterNumber(this, series = false) }
        val adapter = PickAdapter(this, if (key == 0) null else { number ->
            val settings = requireContext().container.settings
            settings.quickDial = QuickDial.put(settings.quickDial, key, number) { PhoneNumberUtils.compare(it, number) }
            Nav.back(this)
        })
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        val ctx = requireContext().applicationContext
        val recents = recents
        viewLifecycleOwner.lifecycleScope.launch {
            val picks = withContext(Dispatchers.IO) {
                runCatching {
                    if (recents) ctx.container.callLogRepo.calls(liveNames = false)
                        .distinctBy { it.number.filter(Char::isDigit).takeLast(9) }.filter { it.number.isNotBlank() }.take(50)
                        .map { Pick(it.name, it.number, it.date, it.type, it.photo) }
                    else ctx.container.contactsRepo.contacts().filter { it.number.isNotBlank() }.map { Pick(it.name, it.number, 0L, photo = it.photo) }
                }.getOrDefault(emptyList())
            }
            val asContacts = picks.mapIndexed { i, p -> Contact(i.toLong(), p.name.orEmpty(), p.number, "", false) }
            val search = SearchContactsUseCase()
            b.label.text = if (recents) getString(R.string.blk_label_recents) else getString(R.string.blk_label_contacts, picks.size)
            var searching: Job? = null
            // Not a child of this loading coroutine: that is over once the list is in, and nothing more would start in it.
            fun show(q: String) { searching?.cancel(); searching = viewLifecycleOwner.lifecycleScope.launch {
                val shown = withContext(Dispatchers.Default) { search(asContacts, q).map { picks[it.id.toInt()] } }
                b.clear.isVisible = q.isNotEmpty()
                b.label.isVisible = shown.isNotEmpty()
                b.listCard.isVisible = shown.isNotEmpty()
                b.none.isVisible = shown.isEmpty()
                b.noneTitle.setText(if (picks.isEmpty()) R.string.blk_pick_none else R.string.blk_no_match)
                b.noneSub.isVisible = q.isNotBlank()
                b.noneSub.text = getString(R.string.blk_no_match_sub, q.trim())
                // The list's native after three rows, only while nothing is typed: results stay together.
                adapter.items = if (q.isEmpty() && shown.size >= 3 && AdSlots.nativeSlotOn(ctx, SCREEN)) shown.take(3) + null + shown.drop(3) else shown
                adapter.notifyDataSetChanged()
                b.list.scrollToPosition(0)
            } }
            b.search.doAfterTextChanged { if (_b != null) show(it?.toString().orEmpty()) }
            show(b.search.text?.toString().orEmpty())
        }
    }

    override fun onDestroyView() { super.onDestroyView(); _b = null }

    private class Pick(val name: String?, val number: String, val date: Long, val type: CallType? = null, val photo: String? = null)

    private class PickHolder(val row: BlkPickRowBinding?, v: View = row!!.root) : RecyclerView.ViewHolder(v) { val b get() = row!! }

    private class PickAdapter(val f: Fragment, val onPick: ((String) -> Unit)?) : RecyclerView.Adapter<PickHolder>() {
        var items: List<Pick?> = emptyList() // null: the native ad
        override fun getItemViewType(i: Int) = if (items[i] == null) 1 else 0
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
            if (type == 1) PickHolder(null, com.contacts.phone.sms.call.blocker.ui.home.adRow(parent, f.viewLifecycleOwner, SCREEN, "mid2", 12, 8))
            else PickHolder(BlkPickRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        override fun onBindViewHolder(h: PickHolder, i: Int) {
            val p = items[i] ?: return
            val ctx = h.b.root.context
            val known = !p.name.isNullOrBlank()
            val title = p.name?.takeIf { known } ?: p.number
            h.b.rule.isVisible = i > 0
            h.b.initials.isVisible = known
            h.b.unknown.isVisible = !known
            if (known) {
                val (bg, fg) = Avatar.tint(ctx, title)
                h.b.initials.text = initials(title)
                h.b.initials.setTextColor(fg)
                h.b.initials.painter()?.fill = bg
                h.b.initials.photo(p.photo)
            }
            h.b.name.text = title
            val blocked = ctx.container.blocks.isBlocked(p.number)
            h.b.sub.text = if (p.type == null) p.number.takeIf { title != it } ?: "" else listOfNotNull(
                ctx.getString(when (p.type) { CallType.Missed -> R.string.home_missed; CallType.Incoming -> R.string.home_incoming; CallType.Outgoing -> R.string.home_outgoing; CallType.Rejected -> R.string.home_declined; CallType.Blocked -> R.string.home_tab_blocked }),
                callTime(p.date),
                ctx.getString(R.string.lk_spam).takeIf { blocked && !known },
            ).joinToString(" · ")
            h.b.sub.isVisible = h.b.sub.text.isNotEmpty()
            h.b.block.isVisible = !blocked && onPick == null
            h.b.unblock.isVisible = blocked && onPick == null
            h.b.pickRow.setOnClickListener { onPick?.invoke(p.number) }
            h.b.pickRow.isClickable = onPick != null
            h.b.block.setOnClickListener { BlockUi.confirmBlock(f, p.name, p.number) { notifyItemChanged(h.bindingAdapterPosition) } }
            h.b.unblock.contentDescription = "${ctx.getString(R.string.blk_unblock)} $title"
            h.b.unblock.setOnClickListener { BlockUi.unblock(f, p.name, p.number); notifyItemChanged(h.bindingAdapterPosition) }
        }
    }

    companion object {
        private const val ARG_RECENTS = "recents"
        private const val SCREEN = "BlockPick"
        private const val ARG_KEY = "key"
        fun args(recents: Boolean) = bundleOf(ARG_RECENTS to recents)
        fun quickDial(key: Int) = bundleOf(ARG_KEY to key)
    }
}
