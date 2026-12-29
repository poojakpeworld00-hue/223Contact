package com.contacts.phone.sms.call.blocker.ui.messages

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isInvisible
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
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.data.source.SmsCat
import com.contacts.phone.sms.call.blocker.data.source.SmsThread
import com.contacts.phone.sms.call.blocker.databinding.HomeChipBinding
import com.contacts.phone.sms.call.blocker.databinding.MsgFeatureBinding
import com.contacts.phone.sms.call.blocker.databinding.MsgRowBinding
import com.contacts.phone.sms.call.blocker.databinding.MsgSkelRowBinding
import com.contacts.phone.sms.call.blocker.databinding.MsgTabBinding
import com.contacts.phone.sms.call.blocker.ui.common.Avatar
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.common.photo
import com.contacts.phone.sms.call.blocker.ui.home.col
import com.contacts.phone.sms.call.blocker.ui.home.home
import com.contacts.phone.sms.call.blocker.ui.home.rows
import com.contacts.phone.sms.call.blocker.ui.home.style
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.onboarding.OnbAnim
import com.contacts.phone.sms.call.blocker.ui.widget.CardPlace
import com.contacts.phone.sms.call.blocker.ui.widget.CardRows
import com.contacts.phone.sms.call.blocker.ui.widget.clipToCard
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Home · Messages: read-only SMS inbox (search, chips, one list) and its loading, empty, no-match and SMS-off states. */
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
        b.msgFind.setOnClickListener { openSearch(typing = true) }
        b.msgSearchBack.setOnClickListener { closeSearch() }
        b.msgClear.setOnClickListener { b.msgSearch.text = null; openSearch(typing = true) }
        b.msgSearch.doAfterTextChanged { vm.setQuery(it?.toString().orEmpty()); b.msgClear.isVisible = !it.isNullOrEmpty() }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, searchBack)
        b.msgList.layoutManager = LinearLayoutManager(ctx)
        b.msgList.adapter = adapter
        b.msgList.addItemDecoration(CardRows(requireContext()) { adapter.currentList.getOrNull(it)?.place })
        b.msgList.itemAnimator = null
        b.msgList.setHasFixedSize(true)
        b.msgShowAll.setOnClickListener { closeSearch(); vm.setCat(null) }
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

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        searchBack.isEnabled = !hidden && _b?.msgSearchRow?.isVisible == true
        if (hidden) keyboard(false) else vm.refresh()
    }

    /** Back from a conversation, or a rebuilt screen: a search that was on stays on. */
    override fun onViewStateRestored(s: Bundle?) {
        super.onViewStateRestored(s)
        if (!b.msgSearch.text.isNullOrEmpty()) openSearch(typing = false)
    }

    private val searchBack = object : OnBackPressedCallback(false) { override fun handleOnBackPressed() = closeSearch() }

    /** The search bar takes the header's place. [typing]: with the cursor in it and the keyboard up. */
    private fun openSearch(typing: Boolean) {
        b.msgHead.isInvisible = true
        b.msgSearchRow.isInvisible = false
        searchBack.isEnabled = !isHidden
        if (typing) b.msgSearch.post { _b?.msgSearch?.requestFocus(); keyboard(true) }
    }

    private fun closeSearch() {
        keyboard(false)
        b.msgSearch.text = null
        b.msgSearch.clearFocus()
        b.msgSearchRow.isInvisible = true
        b.msgHead.isInvisible = false
        searchBack.isEnabled = false
    }

    private fun keyboard(show: Boolean) {
        val bars = ViewCompat.getWindowInsetsController(_b?.msgSearch ?: return) ?: return
        if (show) bars.show(WindowInsetsCompat.Type.ime()) else bars.hide(WindowInsetsCompat.Type.ime())
    }

    /** "Turn on sender names": Home's Allow for the "sms" tab (RC perm_allow; App info only when Android refuses by itself). */
    private fun turnOn() = home.allowTab("sms") { vm.refresh(force = true) }

    private fun feature(f: MsgFeatureBinding, icon: Int, title: Int, text: Int) {
        f.featIcon.setImageResource(icon); f.featTitle.setText(title); f.featText.setText(text)
    }

    private fun render(s: MessagesUi) {
        val off = !s.granted
        val readOnly = getString(R.string.msg_read_only)
        b.msgSub.text = when {
            off -> getString(R.string.msg_read_only_off)
            s.unread > 0 -> getString(R.string.msg_unread, s.unread) + getString(R.string.home_meta_sep) + readOnly
            else -> readOnly
        }
        b.msgFind.isVisible = !off
        if (off && b.msgSearchRow.isVisible) closeSearch()
        b.msgOff.isVisible = off
        b.msgInbox.isVisible = !off
        if (off) return
        chips(s)
        val all = s.all
        b.msgLoading.isVisible = all == null
        b.msgEmpty.isVisible = all != null && all.isEmpty()
        b.msgNone.isVisible = !all.isNullOrEmpty() && s.shown.isEmpty()
        b.msgList.isVisible = s.shown.isNotEmpty()
        val rows = s.shown.mapIndexed { i, t -> Row(t, CardPlace(i == 0, i == s.shown.lastIndex, top = 10)) }
        // A new chip or search starts at the top, once the new list is laid out (scrolling earlier is undone by the diff).
        val filter = s.cat to s.query
        val top = filter != shownFilter
        shownFilter = filter
        adapter.submitList(rows) { if (top && _b != null) b.msgList.scrollToPosition(0) }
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
        r.msgAvatar.photo(t.photo.takeIf { !spam })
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
        r.msgTime.text = whenText(t.date)
        r.msgTime.typeface = font(if (fresh) R.font.inter_bold else R.font.inter_medium)
        r.msgTime.setTextColor(ctx.col(if (fresh) R.color.link else R.color.text2))
        r.msgPreview.text = t.body.replace('\n', ' ')
        r.msgPreview.typeface = font(if (fresh) R.font.inter_semibold else R.font.inter_regular)
        r.msgPreview.setTextColor(ctx.col(if (fresh) R.color.text else R.color.text2))
        r.msgBadge.isVisible = fresh
        r.msgBadge.text = if (t.unread > 99) getString(R.string.msg_badge_more) else t.unread.toString()
        val otp = t.cat == SmsCat.Otp
        r.msgTag.isVisible = spam || otp
        if (spam || otp) {
            r.msgTag.setText(if (spam) R.string.msg_spam else R.string.msg_otp)
            r.msgTag.painter()?.fill = ctx.col(if (spam) R.color.danger_soft else R.color.amber_soft)
            r.msgTag.setTextColor(ctx.col(if (spam) R.color.on_danger_soft else R.color.on_amber))
        }
        r.msgRow.setOnClickListener { keyboard(false); Nav.open(requireParentFragment(), "HomeMessages", R.id.smsThread, Nav.smsThread(t.id, t.address)) }
    }

    private val clock by lazy { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    private val day by lazy { dateFormat("dMMM") }
    private val dayAndYear by lazy { dateFormat("dMMMyyyy") }

    private fun dateFormat(skeleton: String) = Locale.getDefault().let { SimpleDateFormat(DateFormat.getBestDateTimePattern(it, skeleton), it) }

    /** Today: the time; then "Yesterday", the day, and the year once it is another one. */
    private fun whenText(at: Long): String = when {
        DateUtils.isToday(at) -> clock.format(Date(at))
        DateUtils.isToday(at + DateUtils.DAY_IN_MILLIS) -> getString(R.string.home_yesterday)
        Calendar.getInstance().apply { timeInMillis = at }[Calendar.YEAR] == Calendar.getInstance()[Calendar.YEAR] -> day.format(Date(at))
        else -> dayAndYear.format(Date(at))
    }

    private fun font(id: Int) = ResourcesCompat.getFont(requireContext(), id)

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private data class Row(val thread: SmsThread, val place: CardPlace)

    private class VH(val b: MsgRowBinding) : RecyclerView.ViewHolder(b.root)

    private inner class Adapter : ListAdapter<Row, VH>(object : DiffUtil.ItemCallback<Row>() {
        override fun areItemsTheSame(a: Row, b: Row) = a.thread.id == b.thread.id
        override fun areContentsTheSame(a: Row, b: Row) = a == b
    }) {
        override fun onCreateViewHolder(p: ViewGroup, type: Int) = VH(MsgRowBinding.inflate(LayoutInflater.from(p.context), p, false))

        override fun onBindViewHolder(h: VH, pos: Int) {
            val row = getItem(pos)
            h.itemView.clipToCard(row.place)
            bindRow(h.b, row.thread, rule = !row.place.first)
        }
    }

    companion object {
        /** "New message alerts" switch on the empty inbox; the SMS alert notifier should honour it. */
        const val ALERT_PREFS = "sms_alerts"
        const val ALERT_KEY = "on"
    }
}
