package com.contacts.phone.sms.call.blocker.ui.messages

import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.data.source.SmsCat
import com.contacts.phone.sms.call.blocker.data.source.SmsMessage
import com.contacts.phone.sms.call.blocker.data.source.SmsSource
import com.contacts.phone.sms.call.blocker.data.source.isBusiness
import com.contacts.phone.sms.call.blocker.data.source.otpIn
import com.contacts.phone.sms.call.blocker.data.source.sameSender
import com.contacts.phone.sms.call.blocker.databinding.HomeChipBinding
import com.contacts.phone.sms.call.blocker.databinding.SmsBubbleBinding
import com.contacts.phone.sms.call.blocker.databinding.SmsDayBinding
import com.contacts.phone.sms.call.blocker.databinding.SmsThreadFragmentBinding
import com.contacts.phone.sms.call.blocker.di.AppContainer
import com.contacts.phone.sms.call.blocker.domain.model.spamWarning
import com.contacts.phone.sms.call.blocker.sms.SmsNotSpam
import com.contacts.phone.sms.call.blocker.ui.block.BlockUi
import com.contacts.phone.sms.call.blocker.ui.common.Avatar
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.common.photo
import com.contacts.phone.sms.call.blocker.ui.home.rows
import com.contacts.phone.sms.call.blocker.ui.home.style
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/** [name]: saved contact or caller-ID name (null: show the number); [spam] already honours "Not spam" and the warn-spam setting. */
data class SmsThreadUi(
    val thread: Long = 0, val address: String = "", val name: String? = null, val photo: String? = null, val formatted: String? = null,
    val spam: Boolean = false, val remoteSpam: Boolean = false, val messages: List<SmsMessage> = emptyList(), val loaded: Boolean = false,
    /** A contact's whole history ([Nav.smsWith]) rather than one conversation; [sent] filters it. */
    val numbers: List<String> = emptyList(), val sent: Boolean? = null, val blocked: Boolean = false,
) {
    val business get() = isBusiness(address)
}

class SmsThreadViewModel(handle: SavedStateHandle, private val c: AppContainer, private val app: Context) : ViewModel() {
    private val _state = MutableStateFlow(SmsThreadUi(handle["thread"] ?: 0L, handle["address"] ?: "", numbers = handle.get<Array<String>>("numbers")?.toList().orEmpty()))
    val state = _state.asStateFlow()

    /** On resume: new texts may have arrived, and Block / Not spam change the verdict. */
    fun load() = viewModelScope.launch {
        val s0 = _state.value
        if (s0.numbers.isNotEmpty()) {
            val (who, texts) = withContext(Dispatchers.IO) {
                runCatching {
                    SmsSource.threadsWith(app, s0.numbers).forEach { (thread, newest) -> SmsSource.markRead(app, thread, newest) }
                    SmsSource.contactFor(app, s0.address) to SmsSource.messagesWith(app, s0.numbers)
                }.getOrDefault(null to emptyList())
            }
            _state.value = _state.value.copy(name = who?.name, photo = who?.photo, messages = texts, loaded = true, blocked = c.blocks.isBlocked(s0.address))
            return@launch
        }
        val blocked = { a: String -> c.blocks.isBlocked(a) }
        val (t, msgs) = withContext(Dispatchers.IO) {
            runCatching {
                val t = if (s0.thread != 0L) SmsSource.thread(app, s0.thread, blocked)
                else SmsSource.threads(app, blocked).firstOrNull { sameSender(it.address, s0.address) }
                t to (t?.let { SmsSource.messages(app, it.id) }.orEmpty())
            }.getOrDefault(null to emptyList())
        }
        if (t != null) msgs.lastOrNull()?.let { SmsSource.markRead(app, t.id, it.date) }
        val address = t?.address ?: s0.address
        val notSpam = SmsNotSpam.has(app, address)
        val base = s0.copy(
            thread = t?.id ?: s0.thread, address = address, name = t?.name ?: s0.name, photo = t?.photo, messages = msgs, loaded = true, blocked = c.blocks.isBlocked(address),
            spam = !notSpam && (t?.cat == SmsCat.Spam || c.blocks.isBlocked(address) || s0.remoteSpam),
        )
        _state.value = base
        // Unsaved numbers: the app's caller-ID lookup (same as the caller card) for a name and the spam verdict.
        if (t?.name != null || isBusiness(address) || address.isBlank()) return@launch
        val r = runCatching { c.lookupNumber(address)?.spamWarning(c.settings.callerId.warnSpam) }.getOrNull() ?: return@launch
        _state.value = _state.value.copy(name = r.name, formatted = r.info.formatted, remoteSpam = r.spam, spam = base.spam || (r.spam && !notSpam))
    }

    fun filter(sent: Boolean?) { _state.value = _state.value.copy(sent = sent) }

    fun notSpam() {
        val a = _state.value.address
        SmsNotSpam.add(app, a)
        if (c.blocks.isBlocked(a)) c.blocks.unblock(a)
        _state.value = _state.value.copy(spam = false, remoteSpam = false, blocked = false)
    }
}

/** SmsThread / SmsThreadSpam artboards: one conversation; a reply is written here and sent from the SMS app. */
class SmsThreadFragment : Fragment() {
    private var _b: SmsThreadFragmentBinding? = null
    private val b get() = _b!!
    private val vm by appViewModel { SmsThreadViewModel(it, this, requireContext().applicationContext) }
    private val adapter = Rows()
    private var handedAt = 0L // when the draft went to the SMS app
    private var atEnd: List<SmsMessage>? = null // the messages last scrolled to
    private var adOnTop: Boolean? = null // where the banner is; null: not asked for yet

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) = SmsThreadFragmentBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.root.applySystemBars(bottom = false)
        b.footer.applySystemBars(top = false)
        b.toastLayer.applySystemBars(top = false)
        Nav.backAd(this, "SmsThread", b.back)
        // "SmsThreadAd": with the banner the reply bar's bottom padding is 16 (else 22) and the copied pill sits at 230 (else 178).
        b.adBottom.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val dp = v.resources.displayMetrics.density
            val ad = v.isVisible
            b.footNormal.updatePadding(bottom = ((if (ad) 16 else 22) * dp).toInt())
            b.copied.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = ((if (ad) 230 else 178) * dp).toInt() }
        }
        b.list.layoutManager = LinearLayoutManager(requireContext()).apply { stackFromEnd = true }
        b.list.adapter = adapter
        val reply = View.OnClickListener { Intents.sms(requireContext(), vm.state.value.address) }
        b.reply.setOnClickListener(reply)
        b.replySpam.setOnClickListener(reply)
        com.contacts.phone.sms.call.blocker.ads.AdSlots.hideWithKeyboard(b.adBottom)
        b.draft.doAfterTextChanged { sendable() }
        b.send.setOnClickListener {
            handedAt = System.currentTimeMillis()
            Intents.sms(requireContext(), vm.state.value.address, b.draft.text.toString().trim())
        }
        b.block.setOnClickListener { block() }
        b.notSpam.setOnClickListener {
            vm.notSpam()
            Toast.makeText(requireContext(), R.string.sms_not_spam_done, Toast.LENGTH_SHORT).show()
        }
        b.more.setOnClickListener { more(it) }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.state.collect(::render) }
        }
    }

    override fun onResume() { super.onResume(); vm.load() }

    override fun onDestroyView() {
        ViewCompat.getWindowInsetsController(b.draft)?.hide(WindowInsetsCompat.Type.ime())
        super.onDestroyView(); _b = null; atEnd = null; adOnTop = null
    }

    override fun onViewStateRestored(s: Bundle?) { super.onViewStateRestored(s); sendable() }

    private fun sendable() {
        val on = !b.draft.text.isNullOrBlank()
        b.send.isEnabled = on
        b.send.alpha = if (on) 1f else .45f
    }

    private fun block() {
        val s = vm.state.value
        if (s.blocked) { BlockUi.unblock(this, s.name, s.address); vm.load() } else BlockUi.confirmBlock(this, s.name, s.address) { vm.load() }
    }

    private fun more(anchor: View) {
        val s = vm.state.value
        PopupMenu(requireContext(), anchor).apply {
            menu.add(0, 1, 0, if (s.blocked) R.string.det_menu_unblock else R.string.sms_block_number)
            if (!s.business) menu.add(0, 2, 1, R.string.sms_lookup)
            setOnMenuItemClickListener {
                if (it.itemId == 1) block() else Nav.open(this@SmsThreadFragment, R.id.lookup, Nav.lookup(s.address))
                true
            }
        }.show()
    }

    private fun render(s: SmsThreadUi) {
        val c = requireContext()
        val title = s.name ?: s.formatted ?: s.address
        b.name.text = title
        b.name.setTextColor(ContextCompat.getColor(c, if (s.spam) R.color.danger else R.color.text))
        b.statusIcon.isVisible = s.business && !s.spam
        b.status.text = when {
            s.spam -> getString(R.string.sms_likely_spam)
            s.business -> getString(R.string.sms_business_verified)
            s.numbers.isNotEmpty() -> getString(R.string.det_dot, getString(R.string.det_sms_title), s.address)
            s.name != null -> s.formatted ?: s.address
            else -> ""
        }
        (b.status.parent as View).isVisible = b.status.text.isNotEmpty()
        b.avatarText.isVisible = !s.spam && !s.business
        b.avatarIcon.isVisible = !b.avatarText.isVisible
        val (bg, fg) = when {
            s.spam -> ContextCompat.getColor(c, R.color.danger_soft) to ContextCompat.getColor(c, R.color.on_danger_soft)
            s.business -> ContextCompat.getColor(c, R.color.soft) to ContextCompat.getColor(c, R.color.on_soft)
            else -> Avatar.tint(c, title)
        }
        b.avatar.painter()?.fill = bg
        b.avatar.photo(s.photo.takeIf { !s.spam })
        b.avatarIcon.setImageResource(if (s.spam) R.drawable.ic_alert else R.drawable.ic_building)
        b.avatarIcon.imageTintList = android.content.res.ColorStateList.valueOf(fg)
        b.avatarText.setTextColor(fg)
        b.avatarText.text = initials(s.name ?: "").ifEmpty { "#" }
        b.more.isVisible = !s.spam
        b.spamCard.isVisible = s.spam
        b.footWrite.isVisible = !s.spam && !s.business && s.address.isNotBlank()
        b.footNormal.isVisible = !s.spam && !b.footWrite.isVisible
        // Sent from the SMS app: the draft is done. Not sent: it stays.
        if (handedAt > 0 && s.messages.any { it.mine && it.date >= handedAt && it.body.trim() == b.draft.text.toString().trim() }) { handedAt = 0; b.draft.text = null }
        b.footSpam.isVisible = s.spam
        if (s.loaded) banner(b.footWrite.isVisible)
        b.block.painter()?.fill = ContextCompat.getColor(c, if (s.blocked) R.color.call_green else R.color.sms_red)
        b.blockText.setText(if (s.blocked) R.string.det_menu_unblock else R.string.sms_block_number)
        b.filterScroll.isVisible = s.numbers.isNotEmpty() && s.messages.isNotEmpty()
        val options = listOf(null to R.string.home_all, false to R.string.det_sms_received, true to R.string.det_sms_sent)
        b.filters.rows(options.size, { i, p -> HomeChipBinding.inflate(i, p, false) }) { chip, i ->
            val (sent, label) = options[i]
            chip.chipLabel.setText(label)
            chip.style(sent == s.sent, onBand = false)
            chip.root.isSelected = sent == s.sent
            chip.root.setOnClickListener { vm.filter(sent) }
        }
        val shown = s.messages.filter { s.sent == null || it.mine == s.sent }
        b.empty.isVisible = s.loaded && shown.isEmpty()
        adapter.submit(shown, s.spam)
        // Only for new messages: a late caller name must not pull a reader down.
        if (shown.isNotEmpty() && shown != atEnd) b.list.scrollToPosition(adapter.itemCount - 1)
        atEnd = shown
    }

    /** With the reply box the banner stays fixed under the name, away from Send and the keyboard; without it, at the bottom. */
    private fun banner(top: Boolean) {
        if (adOnTop == top) return
        adOnTop = top
        com.contacts.phone.sms.call.blocker.ads.AdSlots.clear(if (top) b.adBottom else b.adTop)
        com.contacts.phone.sms.call.blocker.ads.AdSlots.screenBanner(viewLifecycleOwner, if (top) b.adTop else b.adBottom, "SmsThread", top)
    }

    private fun copied(code: String) {
        val c = requireContext()
        c.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("OTP", code.filter(Char::isDigit)))
        com.contacts.phone.sms.call.blocker.Analytics.action(c, "sms_otp_copy")
        val pill = b.copied
        pill.animate().cancel()
        pill.visibility = View.VISIBLE
        pill.animate().alpha(1f).setStartDelay(0).setDuration(180).withEndAction {
            pill.animate().alpha(0f).setStartDelay(1600).setDuration(220).withEndAction { pill.visibility = View.INVISIBLE }
        }
    }

    /** Day chips and bubbles, oldest first (the list sticks to the bottom). */
    private inner class Rows : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var rows: List<Any> = emptyList()
        private var spam = false

        fun submit(msgs: List<SmsMessage>, spam: Boolean) {
            this.spam = spam
            rows = buildList {
                var day = -1L
                for (m in msgs) {
                    val d = dayStart(m.date)
                    if (d != day) { add(d); day = d }
                    add(m)
                }
            }
            @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
        }

        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is Long) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val i = LayoutInflater.from(parent.context)
            return if (viewType == 0) Day(SmsDayBinding.inflate(i, parent, false)) else Bubble(SmsBubbleBinding.inflate(i, parent, false))
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (holder) {
                is Day -> holder.b.label.text = dayLabel(holder.b.root.context, rows[position] as Long)
                is Bubble -> bind(holder.b, rows[position] as SmsMessage)
            }
        }

        private fun bind(v: SmsBubbleBinding, m: SmsMessage) {
            val c = v.root.context
            val d = c.resources.displayMetrics.density
            val code = if (m.mine || spam) null else otpIn(m.body)
            v.body.text = styled(c, m.body, code)
            v.body.maxWidth = ((if (code != null) 300 else 290) - 28).times(d).toInt()
            v.body.setTextColor(ContextCompat.getColor(c, if (m.mine) R.color.white else R.color.text))
            v.otp.isVisible = code != null
            v.code.text = code
            v.copy.setOnClickListener { code?.let(::copied) }
            v.time.text = android.text.format.DateFormat.getTimeFormat(c).format(Date(m.date))
            v.time.setTextColor(ContextCompat.getColor(c, if (m.mine) R.color.white else R.color.text2))
            v.time.alpha = if (m.mine) .72f else 1f
            (v.card.layoutParams as android.widget.FrameLayout.LayoutParams).gravity =
                if (m.mine) android.view.Gravity.END else android.view.Gravity.START
            v.card.painter()?.apply {
                fill = ContextCompat.getColor(c, if (m.mine) R.color.primary else R.color.surface)
                radii = (if (m.mine) floatArrayOf(22f, 22f, 6f, 22f) else floatArrayOf(22f, 22f, 22f, 6f)).map { it * d }.toFloatArray()
                stroke = ContextCompat.getColor(c, if (spam && !m.mine) R.color.danger else R.color.card_stroke)
                strokeW = (if (spam && !m.mine) 1.5f else 1f) * d
            }
            v.card.invalidateOutline()
        }

        /** OTP code in bold; on a spam thread every link blue and struck through (as drawn). */
        private fun styled(c: Context, body: String, code: String?): CharSequence {
            val s = SpannableString(body)
            if (code != null) body.indexOf(code).takeIf { it >= 0 }?.let { s.setSpan(StyleSpan(Typeface.BOLD), it, it + code.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            if (spam) LINK.findAll(body).forEach {
                s.setSpan(ForegroundColorSpan(ContextCompat.getColor(c, R.color.link)), it.range.first, it.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                s.setSpan(StrikethroughSpan(), it.range.first, it.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            return s
        }
    }

    private class Day(val b: SmsDayBinding) : RecyclerView.ViewHolder(b.root)
    private class Bubble(val b: SmsBubbleBinding) : RecyclerView.ViewHolder(b.root)

    private companion object {
        val LINK = Regex("(?i)(https?://\\S+|www\\.\\S+|\\b[a-z0-9-]+(\\.[a-z0-9-]+)*\\.[a-z]{2,4}/\\S*)")

        fun dayStart(t: Long): Long = Calendar.getInstance().apply {
            timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        fun dayLabel(c: Context, day: Long): String = when {
            DateUtils.isToday(day) -> c.getString(R.string.sms_today)
            DateUtils.isToday(day + DateUtils.DAY_IN_MILLIS) -> c.getString(R.string.sms_yesterday)
            else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(day))
        }
    }
}
