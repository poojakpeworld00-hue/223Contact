package com.contacts.phone.sms.call.blocker.ui.home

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
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupMenu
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
import com.contacts.phone.sms.call.blocker.domain.model.Frequent
import com.contacts.phone.sms.call.blocker.domain.model.QuickDial
import com.contacts.phone.sms.call.blocker.domain.model.QuickSlot
import com.contacts.phone.sms.call.blocker.ui.block.BlockPickFragment
import com.contacts.phone.sms.call.blocker.ui.block.BlockUi
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.bidi
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.Box
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Home · Keypad, behaving like the reference dialer: the number, pad and its buttons (delete, video, Call) are fixed; only the list above them scrolls.
 * Empty: frequent contacts. Typing: the saved contact's card for a full number, else matching contacts, else the typed number's
 * card (Add contact, Identify, Message, WhatsApp, Block). Always the dialer, as in the reference: missing permissions are asked by Home's HOME step on top of it.
 */
class HomeKeypadFragment : Fragment() {
    private var _b: HomeKeypadBinding? = null
    private val b get() = _b!!
    private val vm get() = home.vm
    private val keys = mutableListOf<HomeKeypadKeyBinding>()
    private var keyDp = 0f // key height on screen now
    private var quick: List<QuickSlot> = emptyList()

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = HomeKeypadBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, s: Bundle?) {
        val ctx = requireContext()
        buildPad()
        setKeys(KEY)
        fitKeys()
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
            else -> withContacts { QuickLock.ask(home, key, used = false) { Nav.open(home, R.id.blockPick, BlockPickFragment.quickDial(key)) } }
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
            r.quAvatar.bind(slot?.name.orEmpty(), unknown = slot?.name == null, slot?.photo)
            val locked = slot == null && QuickLock.locked(ctx, free!!, used = false)
            r.quAvatar.avIcon.setImageResource(if (locked) R.drawable.ic_lock else if (slot == null) R.drawable.ic_plus else R.drawable.ic_user)
            r.quKey.text = (slot?.key ?: free).toString()
            r.quName.text = slot?.short ?: getString(R.string.home_add)
            r.root.contentDescription = if (slot == null) getString(R.string.home_quick_add) else getString(R.string.home_call_person, name)
            r.root.setOnClickListener {
                if (slot != null) Intents.call(ctx, slot.number) else withContacts {
                    // One ad is enough: the way in after a watched one has no interstitial.
                    if (locked) QuickLock.ask(home, free!!, used = false) { Nav.open(home, R.id.blockPick, BlockPickFragment.quickDial(free)) }
                    else Nav.open(home, "Home", R.id.blockPick, BlockPickFragment.quickDial(free!!))
                }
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

    /** Short screens (or a taller ad below): the keys shrink so the list always keeps room for its title and one person. */
    private fun fitKeys() = b.kpMain.addOnLayoutChangeListener { main, _, _, _, _, _, _, _, _ ->
        val rows = b.kpGrid.getChildAt(0).height * 4
        val room = (main.height - (b.kpPad.height - rows) - dp(130f)) / resources.displayMetrics.density / 4
        val fit = room.coerceIn(MIN_KEY, KEY)
        if (fit != keyDp) main.post { if (_b != null) setKeys(fit) }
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

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _b != null) render(vm.state.value)
    }

    private var savedFor: Pair<List<Contact>, List<Frequent>>? = null
    private var saved: List<Contact?> = emptyList()

    /** The saved contact of each frequent number, looked up once per loaded list and only among numbers with the same ending. */
    private fun savedOf(s: HomeUiState): List<Contact?> {
        if (savedFor?.first !== s.allContacts || savedFor?.second !== s.frequent) {
            fun end(n: String) = n.filter(Char::isDigit).takeLast(7)
            val byEnd = s.allContacts.groupBy { end(it.number) }
            saved = s.frequent.map { f -> byEnd[end(f.number)]?.firstOrNull { PhoneNumberUtils.compare(it.number, f.number) } }
            savedFor = s.allContacts to s.frequent
        }
        return saved
    }

    private fun render(s: HomeUiState) {
        val b = _b ?: return
        if (isHidden) return // rendered again when the tab shows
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
        val people = if (freq.isEmpty()) emptyList() else savedOf(s)
        b.kpFreq.secCard.rows(freq.size, { i, p -> HomeFrequentRowBinding.inflate(i, p, false) }) { r, i ->
            val f = freq[i]
            val saved = people[i]
            r.bindPerson(f.name, f.number, listOfNotNull(saved?.types?.takeIf { it.isNotBlank() }, bidi(dialFormat(f.number))).joinToString(" · "), saved, f.photo, i)
        }

        // Typing, no saved full number: matching contacts (number digits or keypad letters), the typed digits highlighted.
        val matches = if (num.isNotEmpty() && exact == null) s.dialMatches else emptyList()
        b.kpMatches.root.isVisible = matches.isNotEmpty()
        b.kpMatches.secLabel.text = getString(R.string.home_suggestions) + " · " + resources.getQuantityString(R.plurals.home_match_count, matches.size, matches.size)
        b.kpMatches.secCard.rows(matches.size, { i, p -> HomeFrequentRowBinding.inflate(i, p, false) }) { r, i ->
            val c = matches[i]
            val meta = SpannableStringBuilder()
            if (c.types.isNotBlank()) meta.append(c.types).append(" · ")
            meta.append(bidi(highlight(c.number, num, ctx.col(R.color.link))))
            r.bindPerson(c.name, c.number, meta, c, c.photo, i)
        }

        // A saved full number, or nothing matches: the typed number's card.
        b.kpCard.root.isVisible = num.isNotEmpty() && (exact != null || s.dialMatches.isEmpty())
        if (b.kpCard.root.isVisible) bindCard(num, exact, facts, s.dialInfo?.e164)
    }

    private fun facts(s: HomeUiState): List<String> {
        val unknown = getString(R.string.info_unknown)
        return listOfNotNull(s.dialInfo?.location, s.dialInfo?.carrier).filter { it.isNotBlank() && it != unknown }
    }

    /** Status line under the number, as in the reference. */
    private fun renderStatus(s: HomeUiState) {
        val matchCount = if (s.dialMatches.isNotEmpty()) s.dialMatches.size else if (s.dialExact != null) 1 else 0
        when {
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
    private fun HomeFrequentRowBinding.bindPerson(name: String, number: String, meta: CharSequence, saved: Contact?, photo: String?, i: Int) {
        frRule.isVisible = i > 0
        frAvatar.bind(name, photo = photo)
        frName.text = name
        frMeta.text = meta
        frRow.setOnClickListener(saved?.let { c -> View.OnClickListener { Nav.open(home, "Home", R.id.detail, Nav.detail(c.id)) } })
        frRow.isClickable = saved != null
        frStar.isVisible = false
        frCall.isVisible = true
        frCall.contentDescription = getString(R.string.home_call_person, name)
        frCall.setOnClickListener { Intents.call(requireContext(), number) }
    }

    private class Action(val icon: Int, val label: Int, val bg: Int, val fg: Int, val text: Int = R.color.text, val go: (View) -> Unit)

    private fun bindCard(num: String, exact: Contact?, facts: List<String>, e164: String?) {
        val ctx = requireContext()
        val c = b.kpCard
        val blocked = ctx.container.blocks.isBlocked(num)
        val openContact = exact?.let { e -> View.OnClickListener { Nav.open(home, "Home", R.id.detail, Nav.detail(e.id)) } }
        if (exact != null) {
            c.numAvatar.bind(exact.name, photo = exact.photo)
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
        val whatsapp = Action(R.drawable.ic_whatsapp, R.string.home_kp_whatsapp, R.color.av_green_bg, R.color.whatsapp) { Intents.whatsapp(ctx, e164 ?: num) }
        val identify = Action(R.drawable.ic_search, R.string.home_kp_identify, R.color.soft, R.color.on_soft) { Nav.open(home, "Home", R.id.lookup, Nav.lookup(num)) }
        val block = if (blocked) Action(R.drawable.ic_block, R.string.home_kp_unblock, R.color.av_green_bg, R.color.av_green_fg, R.color.av_green_fg) { BlockUi.unblock(this, exact?.name, num) }
        else Action(R.drawable.ic_block, R.string.home_block, R.color.danger_soft, R.color.danger, R.color.danger) { confirmBlock(exact?.name, num) }
        val actions = if (exact != null) listOf(
            message, whatsapp,
            Action(if (exact.starred) R.drawable.det_ic_heart_fill else R.drawable.ic_heart, if (exact.starred) R.string.home_kp_favorited else R.string.home_kp_favorite, R.color.danger_soft, R.color.danger) { vm.toggleFavorite(exact) },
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
            r.actText.setTextColor(ctx.col(a.text))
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
        keyDp = 0f
        keys.clear()
        _b = null
    }

    companion object {
        private const val KEY = 58f // key height, dp
        private const val MIN_KEY = 46f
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
