package com.contacts.phone.sms.call.blocker.ui.messages

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.data.source.SmsCat
import com.contacts.phone.sms.call.blocker.data.source.SmsThread
import com.contacts.phone.sms.call.blocker.databinding.HomeChipBinding
import com.contacts.phone.sms.call.blocker.databinding.MsgBannerBinding
import com.contacts.phone.sms.call.blocker.databinding.MsgFeatureBinding
import com.contacts.phone.sms.call.blocker.databinding.MsgRowBinding
import com.contacts.phone.sms.call.blocker.databinding.MsgSectionBinding
import com.contacts.phone.sms.call.blocker.databinding.MsgSkelRowBinding
import com.contacts.phone.sms.call.blocker.databinding.MsgTabBinding
import com.contacts.phone.sms.call.blocker.ui.common.Avatar
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.home.col
import com.contacts.phone.sms.call.blocker.ui.home.dayLabel
import com.contacts.phone.sms.call.blocker.ui.home.home
import com.contacts.phone.sms.call.blocker.ui.home.rows
import com.contacts.phone.sms.call.blocker.ui.home.style
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.onboarding.OnbAnim
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.launch

/** Home · Messages: read-only SMS inbox (chips, spam summary, days) and its loading, empty, no-match and SMS-off states. */
class MessagesTabFragment : Fragment() {
    private val vm by appViewModel { MessagesViewModel(requireContext().applicationContext, blocks) }
    private var _b: MsgTabBinding? = null
    private val b get() = _b!!
    private val adapter = Adapter()

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = MsgTabBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, s: Bundle?) {
        val ctx = requireContext()
        b.msgSettings.setOnClickListener { Nav.open(home, "HomeSettings", R.id.settings) }
        b.msgSearch.doAfterTextChanged { vm.setQuery(it?.toString().orEmpty()) }
        b.msgList.layoutManager = LinearLayoutManager(ctx)
        b.msgList.adapter = adapter
        b.msgList.itemAnimator = null
        b.msgShowAll.setOnClickListener { b.msgSearch.setText(""); vm.setCat(null) }
        // Loading skeleton: six rows, name bars as drawn.
        val widths = listOf(50f, 57f, 64f, 71f, 78f, 55f)
        b.msgSkeleton.rows(widths.size, { i, p -> MsgSkelRowBinding.inflate(i, p, false) }) { r, i ->
            r.skelRule.isVisible = i > 0
            (r.skelName.layoutParams as LinearLayout.LayoutParams).weight = widths[i]
        }
        // New message alerts (read by the SMS alert notifier).
        val prefs = ctx.getSharedPreferences(ALERT_PREFS, Context.MODE_PRIVATE)
        b.msgAlerts.setChecked(prefs.getBoolean(ALERT_KEY, true), false)
        b.msgAlerts.onChange = { prefs.edit().putBoolean(ALERT_KEY, it).apply() }
        b.msgAlertsRow.setOnClickListener { b.msgAlerts.toggle() }
        // SMS access off: three benefits, a grey "before" card (filter: grayscale(1)) and the turn-on button.
        feature(b.msgF1, R.drawable.ic_id_card, R.string.msg_off_f1, R.string.msg_off_f1_sub)
        feature(b.msgF2, R.drawable.ic_alert, R.string.msg_off_f2, R.string.msg_off_f2_sub)
        feature(b.msgF3, R.drawable.ic_eye, R.string.msg_read_only, R.string.msg_off_f3_sub)
        b.msgGhost.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) })
        b.msgTurnOn.setOnClickListener { turnOn() }
        OnbAnim.loops(b.msgEmpty)
        OnbAnim.loops(b.msgOff)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.state.collect(::render) }
        }
    }

    override fun onResume() { super.onResume(); vm.refresh() }

    override fun onHiddenChanged(hidden: Boolean) { super.onHiddenChanged(hidden); if (!hidden) vm.refresh() }

    /** "Turn on sender names": Home's Allow for the "sms" tab (RC perm_allow; App info only when Android refuses by itself). */
    private fun turnOn() = home.allowTab("sms") { vm.refresh(force = true) }

    private fun feature(f: MsgFeatureBinding, icon: Int, title: Int, text: Int) {
        f.featIcon.setImageResource(icon); f.featTitle.setText(title); f.featText.setText(text)
    }

    private fun render(s: MessagesUi) {
        val off = !s.granted
        // The pill beside the title already says "Read only".
        b.msgSub.isVisible = off || s.unread > 0
        b.msgSub.text = if (off) getString(R.string.msg_read_only_off) else getString(R.string.msg_unread, s.unread)
        b.msgOff.isVisible = off
        b.msgInbox.isVisible = !off
        if (off) return
        chips(s)
        val all = s.all
        b.msgLoading.isVisible = all == null
        b.msgEmpty.isVisible = all != null && all.isEmpty()
        b.msgNone.isVisible = !all.isNullOrEmpty() && s.shown.isEmpty()
        b.msgList.isVisible = s.shown.isNotEmpty()
        val items = mutableListOf<Item>()
        val spam = s.counts[SmsCat.Spam] ?: 0
        if (spam > 0 && s.cat == null && s.query.isEmpty()) items += Item.Banner(spam, s.identifiedWeek)
        s.shown.groupBy { dayLabel(requireContext(), it.date) }.entries.forEachIndexed { k, (day, list) -> items += Item.Section(day, list, k == 0) }
        // A new chip or search starts at the top, once the new list is laid out (scrolling earlier is undone by the diff).
        val filter = s.cat to s.query
        val top = filter != shownFilter
        shownFilter = filter
        adapter.submitList(items) { if (top && _b != null) b.msgList.scrollToPosition(0) }
    }

    private var shownFilter: Pair<SmsCat?, String>? = null

    private val chipCats = listOf(null) + SmsCat.entries
    private val chipNames = listOf(R.string.msg_all, R.string.msg_personal, R.string.msg_otp, R.string.msg_transactions, R.string.msg_offers, R.string.msg_spam)

    /** All · Personal · OTP · Transactions · Offers · Spam (count when there is spam). */
    private fun chips(s: MessagesUi) {
        val spam = s.counts[SmsCat.Spam] ?: 0
        b.msgChips.rows(chipCats.size, { i, p -> HomeChipBinding.inflate(i, p, false) }) { c, i ->
            val cat = chipCats[i]
            c.chipLabel.setText(chipNames[i])
            c.chipCount.isVisible = cat == SmsCat.Spam && spam > 0
            c.chipCount.text = spam.toString()
            c.style(cat == s.cat, onBand = false)
            c.root.isSelected = cat == s.cat
            c.root.setOnClickListener { pick(cat) }
        }
    }

    private fun pick(cat: SmsCat?) {
        vm.setCat(cat)
        val chip = b.msgChips.getChildAt(chipCats.indexOf(cat)) ?: return
        b.msgChipsScroll.post { b.msgChipsScroll.smoothScrollTo((chip.left - b.msgChipsScroll.width / 2 + chip.width / 2).coerceAtLeast(0), 0) }
    }

    private fun bindBanner(v: MsgBannerBinding, it: Item.Banner) {
        val r = resources
        v.banTitle.text = r.getQuantityString(R.plurals.msg_spam_flagged, it.spam, it.spam)
        v.banSub.text = r.getQuantityString(R.plurals.msg_identified_week, it.identified, it.identified)
        v.banReview.setOnClickListener { pick(SmsCat.Spam) }
    }

    private fun bindSection(v: MsgSectionBinding, sec: Item.Section) {
        v.secLabel.text = sec.label
        v.root.setPadding(v.root.paddingLeft, ((if (sec.first) 14 else 12) * resources.displayMetrics.density).toInt(), v.root.paddingRight, 0)
        v.secCard.rows(sec.threads.size, { i, p -> MsgRowBinding.inflate(i, p, false) }) { r, i -> bindRow(r, sec.threads[i], i > 0) }
    }

    private fun bindRow(r: MsgRowBinding, t: SmsThread, rule: Boolean) {
        val ctx = requireContext()
        val spam = t.cat == SmsCat.Spam
        val fresh = t.unread > 0
        val title = t.name ?: t.address
        r.msgRule.isVisible = rule
        // Avatar: spam mark, business building, contact initials, or the unknown-person glyph.
        val av = r.msgAvatar.painter()
        val (bg, fg) = when {
            spam -> ctx.col(R.color.danger_soft) to ctx.col(R.color.on_danger_soft)
            t.business -> ctx.col(R.color.soft) to ctx.col(R.color.on_soft)
            t.name != null -> Avatar.tint(ctx, t.name)
            else -> ctx.col(R.color.raised) to ctx.col(R.color.text)
        }
        av?.fill = bg
        val initials = !spam && !t.business && t.name != null
        r.msgAvText.isVisible = initials
        r.msgAvIcon.isVisible = !initials
        if (initials) { r.msgAvText.text = initials(title); r.msgAvText.setTextColor(fg) }
        else {
            r.msgAvIcon.setImageResource(if (spam) R.drawable.ic_alert else if (t.business) R.drawable.ic_building else R.drawable.ic_user)
            r.msgAvIcon.imageTintList = ColorStateList.valueOf(fg)
        }
        r.msgName.text = title
        r.msgName.typeface = font(if (fresh) R.font.inter_bold else R.font.inter_semibold)
        r.msgName.setTextColor(ctx.col(if (spam) R.color.danger else R.color.text))
        // The section title above gives the day.
        r.msgTime.text = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(t.date))
        r.msgTime.typeface = font(if (fresh) R.font.inter_bold else R.font.inter_medium)
        r.msgTime.setTextColor(ctx.col(if (fresh) R.color.link else R.color.text2))
        r.msgPreview.text = t.body.replace('\n', ' ')
        r.msgPreview.typeface = font(if (fresh) R.font.inter_semibold else R.font.inter_regular)
        r.msgPreview.setTextColor(ctx.col(if (fresh) R.color.text else R.color.text2))
        r.msgBadge.isVisible = fresh
        r.msgBadge.text = if (t.unread > 99) getString(R.string.msg_badge_more) else t.unread.toString()
        val tag = when {
            spam -> Triple(R.drawable.ic_alert_w22, R.string.msg_likely_spam, R.color.danger_soft to R.color.on_danger_soft)
            t.cat == SmsCat.Otp -> Triple(R.drawable.ic_lock_w22, R.string.msg_otp, R.color.amber_soft to R.color.on_amber)
            else -> null
        }
        r.msgTag.isVisible = tag != null
        if (tag != null) {
            r.msgTag.painter()?.fill = ctx.col(tag.third.first)
            r.msgTagIcon.setImageResource(tag.first)
            r.msgTagIcon.imageTintList = ColorStateList.valueOf(ctx.col(tag.third.second))
            r.msgTagText.setText(tag.second)
            r.msgTagText.setTextColor(ctx.col(tag.third.second))
        }
        r.msgRow.setOnClickListener { Nav.open(requireParentFragment(), "HomeMessages", R.id.smsThread, Nav.smsThread(t.id, t.address)) }
    }

    private fun font(id: Int) = ResourcesCompat.getFont(requireContext(), id)

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private sealed class Item(val key: String) {
        data class Banner(val spam: Int, val identified: Int) : Item("banner")
        data class Section(val label: String, val threads: List<SmsThread>, val first: Boolean) : Item("s:$label")
    }

    private class VH(val vb: ViewBinding) : RecyclerView.ViewHolder(vb.root)

    private inner class Adapter : ListAdapter<Item, VH>(object : DiffUtil.ItemCallback<Item>() {
        override fun areItemsTheSame(a: Item, b: Item) = a.key == b.key
        override fun areContentsTheSame(a: Item, b: Item) = a == b
    }) {
        override fun getItemViewType(position: Int) = if (getItem(position) is Item.Banner) 0 else 1

        override fun onCreateViewHolder(p: ViewGroup, type: Int): VH {
            val i = LayoutInflater.from(p.context)
            return VH(if (type == 0) MsgBannerBinding.inflate(i, p, false) else MsgSectionBinding.inflate(i, p, false))
        }

        override fun onBindViewHolder(h: VH, pos: Int) {
            when (val it = getItem(pos)) {
                is Item.Banner -> bindBanner(h.vb as MsgBannerBinding, it)
                is Item.Section -> bindSection(h.vb as MsgSectionBinding, it)
            }
        }
    }

    companion object {
        /** "New message alerts" switch on the empty inbox; the SMS alert notifier should honour it. */
        const val ALERT_PREFS = "sms_alerts"
        const val ALERT_KEY = "on"
    }
}
