package com.contacts.phone.sms.call.blocker.ui.home

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.os.Bundle
import android.telephony.PhoneNumberUtils
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupMenu
import androidx.core.view.children
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.databinding.HomeKeypadBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeKeypadKeyBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeFrequentRowBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeKpActionBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeKpFactBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeQuickItemBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.QuickDial
import com.contacts.phone.sms.call.blocker.domain.model.QuickSlot
import com.contacts.phone.sms.call.blocker.ui.block.BlockPickFragment
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.Box
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Home · Keypad, behaving like the reference dialer: the number, pad and its buttons (delete, video, Call) are fixed; only the list above them scrolls.
 * The line above the pad resizes it (drag or tap) and the icon beside it moves the buttons between side and bottom; both are remembered.
 * Empty: frequent contacts. Typing: the saved contact's card for a full number, else matching contacts, else the typed number's
 * card (Add contact, Identify, Message, WhatsApp, Block). Always the dialer, as in the reference: missing permissions are asked by Home's HOME step on top of it.
 */
class HomeKeypadFragment : Fragment() {
    private var _b: HomeKeypadBinding? = null
    private val b get() = _b!!
    private val vm get() = home.vm
    private val settings get() = requireContext().container.settings
    private val keys = mutableListOf<HomeKeypadKeyBinding>()
    private var size = KeypadSize.Normal
    private var atBottom = false
    private var keyDp = 0f // key height on screen now
    private var maxKeyDp = Float.MAX_VALUE // what the screen leaves room for
    private var dragging = false
    private var resize: ValueAnimator? = null
    private var quick: List<QuickSlot> = emptyList()
    private var note: String? = null // shown for a moment in place of the status line
    private val clearNote = Runnable { note = null; if (_b != null) renderStatus(vm.state.value) }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = HomeKeypadBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, s: Bundle?) {
        val ctx = requireContext()
        size = KeypadSize.of(settings.keypadSize)
        atBottom = settings.keypadButtonsBottom
        buildPad()
        placeButtons()
        setKeys(size.key(atBottom, maxKeyDp))
        setUpResize()
        b.kpDelete.setOnClickListener { vm.setDial(vm.state.value.dialed.dropLast(1)) }
        b.kpDelete.setOnLongClickListener { vm.clearDial(); true }
        // Empty keypad: calls the newest number in the call log (calls are newest first), like the reference.
        // Like the system dialer: empty keypad → first tap fills in the newest call-log number, second tap calls it.
        b.kpCall.setOnClickListener {
            val s = vm.state.value
            if (s.dialed.isNotEmpty()) Intents.call(ctx, s.dialed) else s.calls.firstOrNull { it.number.isNotBlank() }?.number?.let(vm::setDial)
        }
        b.kpVideo.setOnClickListener { vm.state.value.dialed.takeIf { it.isNotEmpty() }?.let { Intents.video(ctx, it) } }
        // Long-press the number (or the line under it) to paste one, like the reference's text field.
        listOf(b.kpNumber.parent as View, b.kpStatus).forEach { it.setOnLongClickListener { v -> paste(v); true } }
        b.kpFreq.secLabel.setText(R.string.home_frequent_contacts)
        b.kpFreq.secAction.isVisible = false
        b.kpMatches.secAction.isVisible = false
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.state.collect(::render) }
                // Keys may have changed on the pages opened from here; names follow the contacts.
                launch { quick = ctx.container.getQuickDial(); renderQuick() }
                // Block / Unblock on the number card follows the block list.
                launch { ctx.container.blocks.blocked.collect { render(vm.state.value) } }
            }
        }
    }

    override fun onResume() { super.onResume(); b.kpVideo.isVisible = Intents.canVideo(requireContext()) }

    private fun buildPad() {
        keys.clear()
        LETTERS.toList().chunked(3).forEach { row ->
            val line = Box(requireContext()).apply { gap = dp(8f) }
            row.forEach { (digit, letters) ->
                val key = HomeKeypadKeyBinding.inflate(layoutInflater, line, false)
                key.keyDigit.text = digit
                key.keyLetters.text = letters
                key.keyLetters.isVisible = digit !in "*#" // no letters: the sign takes the middle of its box
                key.root.contentDescription = digit
                key.root.setOnClickListener { v -> v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); vm.setDial(vm.state.value.dialed + digit) }
                key.root.setOnLongClickListener { hold(digit) }
                line.addView(key.root)
                keys += key
            }
            b.kpGrid.addView(line, LinearLayout.LayoutParams(-1, -2))
        }
    }

    /** Long press: 0 types +; on an empty keypad 1 calls voicemail and 2-9 the key's person, or picks one for a free key. */
    private fun hold(digit: String): Boolean {
        if (digit == "0") { vm.setDial(vm.state.value.dialed + "+"); return true }
        val key = digit.toIntOrNull() ?: return false
        if (vm.state.value.dialed.isNotEmpty()) return false
        val slot = quick.firstOrNull { it.key == key }
        when {
            key == 1 -> Intents.voicemail(requireContext())
            slot != null -> Intents.call(requireContext(), slot.number)
            else -> withContacts { Nav.open(home, R.id.blockPick, BlockPickFragment.quickDial(key)) }
        }
        return true
    }

    private fun withContacts(go: () -> Unit) = if (vm.state.value.hasContacts) go() else home.allowTab("contacts")

    /** The people on keys 2-9 above the list, the next free key as "Add", and their names on the keys. */
    private fun renderQuick() {
        val b = _b ?: return
        val ctx = requireContext()
        val free = QuickDial.KEYS.firstOrNull { k -> quick.none { it.key == k } }
        b.kpQuickEdit.setOnClickListener { withContacts { Nav.open(home, "Home", R.id.quickDial) } }
        b.kpQuickRow.rows(quick.size + (if (free == null) 0 else 1), { i, p -> HomeQuickItemBinding.inflate(i, p, false) }) { r, i ->
            val slot = quick.getOrNull(i)
            val name = slot?.let { it.name ?: it.number }
            r.quAvatar.bind(slot?.name.orEmpty(), unknown = slot?.name == null)
            r.quAvatar.avIcon.setImageResource(if (slot == null) R.drawable.ic_plus else R.drawable.ic_user)
            r.quKey.text = (slot?.key ?: free).toString()
            r.quName.text = slot?.short ?: getString(R.string.home_add)
            r.root.contentDescription = if (slot == null) getString(R.string.home_quick_add) else getString(R.string.home_call_person, name)
            r.root.setOnClickListener {
                if (slot != null) Intents.call(ctx, slot.number) else withContacts { Nav.open(home, "Home", R.id.blockPick, BlockPickFragment.quickDial(free!!)) }
            }
        }
        keys.forEach { k ->
            val digit = k.keyDigit.text.toString()
            val slot = quick.firstOrNull { it.key.toString() == digit }
            val name = slot?.let { it.name ?: it.number }
            k.keyLetters.text = slot?.short ?: LETTERS[digit].orEmpty()
            k.keyLetters.setTextColor(ctx.col(if (slot == null) R.color.text2 else R.color.link))
            k.root.contentDescription = if (slot == null) digit else getString(R.string.home_quick_key_cd, slot.key, name)
        }
    }

    /** Video and Call: a column beside the keys, or a row below them with Call under the middle keys. */
    private fun placeButtons() {
        // Fresh params: Box works out its gaps again for the new direction.
        b.kpBody.orientation = if (atBottom) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        b.kpGrid.layoutParams = if (atBottom) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0, -2, 1f)
        b.kpBar.layoutParams = if (atBottom) LinearLayout.LayoutParams(-1, dp(70f)) else LinearLayout.LayoutParams(dp(68f), -1)
        b.kpBar.orientation = if (atBottom) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        b.kpBar.children.forEach { it.layoutParams = if (atBottom) LinearLayout.LayoutParams(0, -1, 1f) else LinearLayout.LayoutParams(-1, 0, 1f) }
        b.kpBarEnd.isVisible = atBottom
        b.kpSwap.setImageResource(if (atBottom) R.drawable.ic_pad_side else R.drawable.ic_pad_bottom)
        b.kpSwap.contentDescription = getString(if (atBottom) R.string.home_pad_to_side else R.string.home_pad_to_bottom)
    }

    private fun setKeys(dp: Float) {
        if (dp == keyDp) return
        keyDp = dp
        val h = dp(dp)
        val font = resources.configuration.fontScale.coerceAtMost(1.3f) // larger text would not fit the key
        keys.forEach {
            it.root.layoutParams = it.root.layoutParams.apply { height = h }
            it.keyDigit.setTextSize(TypedValue.COMPLEX_UNIT_DIP, dp * .44f * font.coerceAtMost(1.2f))
            // The star is drawn high on its line.
            if (it.keyDigit.text == "*") it.keyDigit.translationY = it.keyDigit.textSize * .17f
            it.keyLetters.setTextSize(TypedValue.COMPLEX_UNIT_DIP, (dp * .145f).coerceAtLeast(10f) * font)
        }
    }

    private fun animateKeys() {
        resize?.cancel()
        val to = size.key(atBottom, maxKeyDp)
        if (!ValueAnimator.areAnimatorsEnabled()) return setKeys(to)
        resize = ValueAnimator.ofFloat(keyDp, to).apply {
            duration = 220
            addUpdateListener { if (_b != null) setKeys(it.animatedValue as Float) }
            start()
        }
    }

    private fun choose(next: KeypadSize) {
        size = next
        settings.keypadSize = next.ordinal
        describeHandle()
        say(getString(next.label))
        animateKeys()
    }

    private fun describeHandle() { b.kpHandle.contentDescription = getString(R.string.home_pad_resize, getString(size.label)) }

    private fun say(text: String) {
        note = text
        renderStatus(vm.state.value)
        b.root.removeCallbacks(clearNote)
        b.root.postDelayed(clearNote, 1200)
    }

    @SuppressLint("ClickableViewAccessibility") // a touch that is not a drag ends in performClick()
    private fun setUpResize() {
        describeHandle()
        b.kpHandle.setOnClickListener { choose(size.next()) }
        b.kpSwap.setOnClickListener {
            atBottom = !atBottom
            settings.keypadButtonsBottom = atBottom
            resize?.cancel()
            placeButtons()
            setKeys(size.key(atBottom, maxKeyDp))
            say(getString(if (atBottom) R.string.home_pad_at_bottom else R.string.home_pad_at_side))
        }
        val slop = ViewConfiguration.get(requireContext()).scaledTouchSlop
        val density = resources.displayMetrics.density
        var startY = 0f
        var startKey = 0f
        b.kpHandle.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startY = e.rawY; startKey = keyDp; v.parent.requestDisallowInterceptTouchEvent(true) }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && abs(e.rawY - startY) > slop) {
                        dragging = true
                        resize?.cancel()
                        b.kpHandleBar.box.fill = v.context.col(R.color.azure)
                    }
                    if (dragging) {
                        // Four rows share the drag, so the line stays under the finger.
                        val key = startKey + (startY - e.rawY) / density / 4
                        setKeys(key.coerceIn(KeypadSize.Small.key(atBottom, maxKeyDp), KeypadSize.Large.key(atBottom, maxKeyDp)))
                        say(getString(KeypadSize.nearest(keyDp, atBottom, maxKeyDp).label))
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                    dragging = false
                    b.kpHandleBar.box.fill = v.context.col(R.color.text3)
                    choose(KeypadSize.nearest(keyDp, atBottom, maxKeyDp))
                } else if (e.actionMasked == MotionEvent.ACTION_UP) v.performClick()
            }
            true
        }
        // Short screens (or a taller ad below): the list always keeps room for its title and one person.
        b.kpMain.addOnLayoutChangeListener { main, _, _, _, _, _, _, _, _ ->
            val rows = b.kpGrid.getChildAt(0).height * 4
            maxKeyDp = (main.height - (b.kpPad.height - rows) - dp(130f)) / density / 4
            val fit = size.key(atBottom, maxKeyDp)
            if (!dragging && resize?.isRunning != true && fit != keyDp) main.post { if (_b != null && !dragging) setKeys(size.key(atBottom, maxKeyDp)) }
        }
    }

    private fun dp(v: Float) = (v * resources.displayMetrics.density).roundToInt()

    private fun paste(anchor: View) {
        val clip = requireContext().getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(requireContext())?.toString()
        val digits = clip.orEmpty().filter { it.isDigit() || it in "+*#" }
        if (digits.isEmpty()) return
        PopupMenu(requireContext(), anchor).apply {
            menu.add(R.string.home_kp_paste)
            setOnMenuItemClickListener { vm.setDial(vm.state.value.dialed + digits); true }
        }.show()
    }

    private fun render(s: HomeUiState) {
        val b = _b ?: return
        val ctx = requireContext()
        val num = s.dialed
        val exact = s.dialExact
        val facts = facts(s)
        b.kpNumber.text = dialFormat(num)
        // A long number shrinks to stay clear of delete.
        val room = resources.displayMetrics.widthPixels - dp(136f)
        b.kpNumber.textSize = 34f
        val wide = b.kpNumber.paint.measureText(b.kpNumber.text.toString())
        if (wide > room) b.kpNumber.textSize = (34f * room / wide).coerceAtLeast(18f)
        b.kpDelete.isInvisible = num.isEmpty()

        renderStatus(s)

        b.kpQuick.isVisible = num.isEmpty()
        // Empty: frequent contacts (up to 8), tap opens the saved contact, the round button calls.
        val freq = if (num.isEmpty()) s.frequent.take(8) else emptyList()
        b.kpFreq.root.isVisible = freq.isNotEmpty()
        b.kpFreq.secCard.rows(freq.size, { i, p -> HomeFrequentRowBinding.inflate(i, p, false) }) { r, i ->
            val f = freq[i]
            val saved = s.contacts.firstOrNull { PhoneNumberUtils.compare(it.number, f.number) }
            r.bindPerson(f.name, f.number, listOfNotNull(saved?.types?.takeIf { it.isNotBlank() }, dialFormat(f.number)).joinToString(" · "), saved, i)
        }

        // Typing, no saved full number: matching contacts (number digits or keypad letters), the typed digits highlighted.
        val matches = if (num.isNotEmpty() && exact == null) s.dialMatches else emptyList()
        b.kpMatches.root.isVisible = matches.isNotEmpty()
        b.kpMatches.secLabel.text = getString(R.string.home_suggestions) + " · " + resources.getQuantityString(R.plurals.home_match_count, matches.size, matches.size)
        b.kpMatches.secCard.rows(matches.size, { i, p -> HomeFrequentRowBinding.inflate(i, p, false) }) { r, i ->
            val c = matches[i]
            val meta = SpannableStringBuilder()
            if (c.types.isNotBlank()) meta.append(c.types).append(" · ")
            meta.append(highlight(c.number, num, ctx.col(R.color.link)))
            r.bindPerson(c.name, c.number, meta, c, i)
        }

        // A saved full number, or nothing matches: the typed number's card.
        b.kpCard.root.isVisible = num.isNotEmpty() && (exact != null || s.dialMatches.isEmpty())
        if (b.kpCard.root.isVisible) bindCard(num, exact, facts, s.dialInfo?.e164)
    }

    private fun facts(s: HomeUiState): List<String> {
        val unknown = getString(R.string.info_unknown)
        return listOfNotNull(s.dialInfo?.location, s.dialInfo?.carrier).filter { it.isNotBlank() && it != unknown }
    }

    /** Status line under the number, as in the reference; for a moment it says what a keypad change did. */
    private fun renderStatus(s: HomeUiState) {
        val matchCount = if (s.dialMatches.isNotEmpty()) s.dialMatches.size else if (s.dialExact != null) 1 else 0
        when {
            note != null -> b.kpStatus.status(note!!, R.color.link)
            s.dialed.isEmpty() -> b.kpStatus.status(getString(R.string.home_keypad_hint), R.color.text3)
            matchCount > 0 -> b.kpStatus.status(resources.getQuantityString(R.plurals.home_matches_found, matchCount, matchCount), R.color.link)
            else -> b.kpStatus.status((listOf(getString(R.string.home_no_matching_contacts)) + facts(s)).joinToString(" · "), R.color.danger)
        }
    }

    private fun android.widget.TextView.status(text: String, color: Int) {
        this.text = text
        setTextColor(context.col(color))
    }

    /** A frequent / matching person row: avatar, name, [meta]; tap opens the saved contact, the round button calls. */
    private fun HomeFrequentRowBinding.bindPerson(name: String, number: String, meta: CharSequence, saved: Contact?, i: Int) {
        frRule.isVisible = i > 0
        frAvatar.bind(name)
        frName.text = name
        frMeta.text = meta
        frRow.setOnClickListener(saved?.let { c -> View.OnClickListener { Nav.open(home, "Home", R.id.detail, Nav.detail(c.id)) } })
        frRow.isClickable = saved != null
        frStar.setImageResource(R.drawable.ic_phone)
        frStar.contentDescription = getString(R.string.home_call_person, name)
        frStar.setOnClickListener { Intents.call(requireContext(), number) }
    }

    private class Action(val icon: Int, val label: Int, val bg: Int, val fg: Int, val danger: Boolean = false, val go: (View) -> Unit)

    private fun bindCard(num: String, exact: Contact?, facts: List<String>, e164: String?) {
        val ctx = requireContext()
        val c = b.kpCard
        val blocked = ctx.container.blocks.isBlocked(num)
        val openContact = exact?.let { e -> View.OnClickListener { Nav.open(home, "Home", R.id.detail, Nav.detail(e.id)) } }
        if (exact != null) {
            c.numAvatar.bind(exact.name)
            c.numTitle.text = exact.name
            c.numSub.text = dialFormat(exact.number.filter { it.isDigit() || it == '+' })
        } else {
            c.numAvatar.bind("", unknown = true)
            c.numTitle.text = dialFormat(num)
            c.numSub.setText(R.string.home_not_in_contacts)
        }
        c.numDot.painter()?.fill = ctx.col(if (exact != null) R.color.primary else R.color.amber)
        c.numHead.setOnClickListener(openContact)
        c.numHead.isClickable = openContact != null
        c.numCall.setOnClickListener { Intents.call(ctx, num) }

        c.numFacts.isVisible = facts.isNotEmpty()
        c.numFacts.rows(facts.size, { i, p -> HomeKpFactBinding.inflate(i, p, false) }) { r, i ->
            r.factIcon.setImageResource(if (i == 0) R.drawable.ic_map_pin else R.drawable.ic_sim)
            r.factText.text = facts[i]
        }

        val message = Action(R.drawable.ic_message, R.string.home_kp_message, R.color.raised, R.color.text) { Intents.sms(ctx, num) }
        val whatsapp = Action(R.drawable.ic_whatsapp, R.string.home_kp_whatsapp, R.color.av_green_bg, R.color.av_green_fg) { Intents.whatsapp(ctx, e164 ?: num) }
        val identify = Action(R.drawable.ic_search, R.string.home_kp_identify, R.color.soft, R.color.on_soft) { Nav.open(home, "Home", R.id.lookup, Nav.lookup(num)) }
        val block = Action(R.drawable.ic_block, if (blocked) R.string.home_kp_unblock else R.string.home_block, R.color.danger_soft, R.color.danger, danger = true) {
            if (blocked) ctx.container.blocks.unblock(num) else confirmBlock(exact?.name, num)
        }
        val actions = if (exact != null) listOf(
            message, whatsapp,
            Action(R.drawable.ic_star, if (exact.starred) R.string.home_kp_favorited else R.string.home_kp_favorite, R.color.amber_soft, R.color.amber) { vm.toggleFavorite(exact) },
            identify, block,
        ) else listOf(
            Action(R.drawable.ic_user_plus, R.string.home_add_contact, R.color.soft, R.color.on_soft) { v -> addToContact(v, num) },
            identify, message, whatsapp, block,
        )
        c.numActions.rows(actions.size, { i, p -> HomeKpActionBinding.inflate(i, p, false) }) { r, i ->
            val a = actions[i]
            r.actIcon.setImageResource(a.icon)
            r.actIcon.painter()?.fill = ctx.col(a.bg)
            r.actIcon.imageTintList = android.content.res.ColorStateList.valueOf(ctx.col(a.fg))
            r.actText.setText(a.label)
            r.actText.setTextColor(ctx.col(if (a.danger) R.color.danger else R.color.text))
            r.root.setOnClickListener { v -> a.go(v) }
        }
    }

    /** Add contact: create a new contact, or add the number to an existing one (system picker). */
    private fun addToContact(anchor: View, num: String) = PopupMenu(requireContext(), anchor).apply {
        menu.add(0, 1, 0, R.string.home_kp_create_contact)
        menu.add(0, 2, 1, R.string.home_kp_add_existing)
        setOnMenuItemClickListener { if (it.itemId == 1) Intents.save(requireContext(), num) else Intents.addToExisting(requireContext(), num); true }
    }.show()

    override fun onDestroyView() {
        super.onDestroyView()
        resize?.cancel()
        b.root.removeCallbacks(clearNote)
        note = null
        dragging = false
        keyDp = 0f
        keys.clear()
        _b = null
    }

    companion object {
        private val LETTERS = linkedMapOf("1" to "", "2" to "ABC", "3" to "DEF", "4" to "GHI", "5" to "JKL", "6" to "MNO", "7" to "PQRS", "8" to "TUV", "9" to "WXYZ", "*" to "", "0" to "+", "#" to "")

        /** "98200 1": the first five digits, a space, the rest (as drawn); anything with + * # stays as typed. */
        fun dialFormat(n: String) = if (n.length > 5 && n.all(Char::isDigit)) n.take(5) + " " + n.drop(5) else n

        /** The typed digits inside [number] in bold link colour ("98200 1" + "4523"). */
        fun highlight(number: String, typed: String, color: Int): CharSequence {
            val t = typed.filter(Char::isDigit)
            val digits = number.withIndex().filter { it.value.isDigit() }
            val at = digits.joinToString("") { it.value.toString() }.indexOf(t)
            if (t.isEmpty() || at < 0) return number
            val start = digits[at].index
            val end = digits[at + t.length - 1].index + 1
            return SpannableString(number).apply {
                setSpan(StyleSpan(android.graphics.Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }
}
