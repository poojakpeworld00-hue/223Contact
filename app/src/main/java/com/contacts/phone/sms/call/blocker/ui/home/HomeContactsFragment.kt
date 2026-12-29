package com.contacts.phone.sms.call.blocker.ui.home

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Space
import androidx.core.content.ContextCompat
import androidx.core.view.children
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
import androidx.viewbinding.ViewBinding
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.HomeAccountRowBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeAccountSheetBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeConFavsBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeContactRowBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeContactsBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeFavRingBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeLetterSectionBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeStateEmptyBinding
import com.contacts.phone.sms.call.blocker.domain.model.AccountKind
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.ContactAccount
import com.contacts.phone.sms.call.blocker.ui.block.Overlay
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.CardPlace
import com.contacts.phone.sms.call.blocker.ui.widget.CardRows
import com.contacts.phone.sms.call.blocker.ui.widget.clipToCard
import com.contacts.phone.sms.call.blocker.ui.widget.BoxText
import kotlinx.coroutines.launch

/** Home · Contacts: the account shown (tap: choose one), Favourites, Add, search, favourites strip, A–Z cards and the letter rail; permission / loading / empty / error states. */
class HomeContactsFragment : Fragment() {
    private var _b: HomeContactsBinding? = null
    private val b get() = _b!!
    private val vm get() = home.vm
    private val adapter = Adapter()
    private var railLetters: List<String> = emptyList()
    private var activeLetter: String? = null
    private var shownQuery = "" // the search the list was last scrolled to the top for

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = HomeContactsBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, s: Bundle?) {
        val ctx = requireContext()
        b.conFavs.setOnClickListener { Nav.open(home, R.id.favorites) }
        b.conAdd.setOnClickListener { Intents.save(ctx, null) }
        b.conSettings.root.setImageResource(R.drawable.ic_sliders)
        b.conSettings.root.contentDescription = getString(R.string.home_settings)
        b.conSettings.root.setOnClickListener { Nav.open(home, "HomeSettings", R.id.settings) }
        b.conSearch.setText(vm.state.value.contactQuery)
        b.conSearch.doAfterTextChanged { vm.onContactQuery(it?.toString().orEmpty()) }
        b.conList.layoutManager = LinearLayoutManager(ctx)
        b.conList.adapter = adapter
        b.conList.itemAnimator = null
        b.conList.addItemDecoration(CardRows(ctx, endDp = 22) { (adapter.currentList.getOrNull(it) as? Item.Row)?.place }) // 22: room for the A–Z rail
        b.conList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = syncRail()
        })
        setupRail()
        b.root.addOnLayoutChangeListener { v, _, top, _, bottom, _, oldTop, _, oldBottom -> if (bottom - top != oldBottom - oldTop) v.post { thinRail() } }
        AdSlots.screenNative(viewLifecycleOwner, b.conAd, "HomeContacts", defaultType = "nb")
        b.conPerm.setup(recents = false, onAllow = { home.allowTab("contacts") }, onLater = { home.selectTab(Nav.TAB_KEYPAD) })
        with(b.conBand) {
            bandTitle.setText(R.string.home_tab_contacts)
            bandChipsScroll.isVisible = false
            bandAdd.isVisible = true
            bandAdd.setOnClickListener { Intents.save(ctx, null) }
            bandSettings.setOnClickListener { Nav.open(home, "HomeSettings", R.id.settings) }
            bandHead.setPadding(bandHead.paddingLeft, bandHead.paddingTop, bandHead.paddingRight, (24 * resources.displayMetrics.density).toInt())
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.state.collect(::render) }
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _b != null) render(vm.state.value)
    }

    private fun render(s: HomeUiState) {
        if (isHidden) return // rendered again when the tab shows
        val perm = !s.hasContacts
        val band = !perm && s.contactsLoaded && (s.contactsError || s.contactCount == 0)
        renderAccount(s, choose = !perm && s.contactsLoaded && s.contactCount > 0)
        b.conFavs.isVisible = !perm
        b.conAdd.isVisible = !perm
        b.conSettings.root.isVisible = perm
        b.conSearchWrap.isVisible = !perm
        b.conAdWrap.isVisible = !perm
        b.conList.isVisible = !perm
        b.conPerm.root.isVisible = perm
        b.conBand.root.isVisible = band
        if (band) renderBand(s)
        val list = !perm && !band
        val items = mutableListOf<Item>()
        if (list && !s.contactsLoaded) items += Item.Loading
        else if (list) {
            if (s.contactQuery.isBlank() && s.account == null) items += Item.Favs(s.favorites.take(4))
            if (s.contacts.isEmpty()) items += Item.Empty
            // A search is one card, best match first: letters would pull "Ajay" back above it.
            else if (s.contactQuery.isNotBlank()) s.contacts.forEachIndexed { i, one -> items += Item.Row(one, "", CardPlace(i == 0, i == s.contacts.lastIndex, top = if (i == 0) 12 else 0)) }
            else s.contacts.groupBy(::letterOf).entries.forEachIndexed { k, (l, c) -> 
                items += Item.Letter(l, k == 0)
                c.forEachIndexed { i, one -> items += Item.Row(one, l, CardPlace(i == 0, i == c.lastIndex, top = 8)) }
            }
        }
        val newQuery = s.contactQuery != shownQuery
        shownQuery = s.contactQuery
        adapter.submitList(items) { if (newQuery) _b?.conList?.scrollToPosition(0); syncRail() }
        val letters = items.filterIsInstance<Item.Letter>().map { it.letter }
        if (letters != railLetters) { railLetters = letters; buildRail() }
        b.conRail.isVisible = list && letters.isNotEmpty()
    }

    /** The title: which account's contacts are listed, how many, and a tap to choose another. */
    private fun renderAccount(s: HomeUiState, choose: Boolean) {
        val count = if (s.account == null) s.contactCount else s.accounts.firstOrNull { it.first == s.account }?.second ?: 0
        val title = if (choose) accountTitle(s.account, s.accounts) else getString(R.string.home_tab_contacts)
        b.conTitle.text = title
        b.conIcon.isVisible = choose
        b.conIcon.setImageResource(accountIcon(s.account))
        val side = (18 * resources.displayMetrics.density).toInt()
        val chevron = if (choose) ContextCompat.getDrawable(requireContext(), R.drawable.ic_chevron_down)?.mutate()?.apply { setTint(requireContext().col(R.color.text)); setBounds(0, 0, side, side) } else null
        b.conTitle.setCompoundDrawablesRelative(null, null, chevron, null)
        b.conCount.isVisible = choose
        b.conCount.text = resources.getQuantityString(R.plurals.home_contact_count, count, count)
        b.conAccount.contentDescription = if (choose) getString(R.string.home_account_cd, title, b.conCount.text) else null
        b.conAccount.setOnClickListener { chooseAccount() }
        b.conAccount.isClickable = choose
    }

    private fun accountIcon(a: ContactAccount?) = when (a?.kind) {
        null -> R.drawable.ic_users
        AccountKind.Google -> R.drawable.ic_mail
        AccountKind.Other -> R.drawable.ic_user
        AccountKind.Phone -> R.drawable.ic_smartphone_w2
        AccountKind.Sim -> R.drawable.ic_sim
        AccountKind.WhatsApp -> R.drawable.ic_whatsapp
    }

    private fun accountTitle(a: ContactAccount?, all: List<Pair<ContactAccount, Int>>): String = when (a?.kind) {
        null -> getString(R.string.home_account_all)
        AccountKind.Phone -> getString(R.string.home_account_phone)
        AccountKind.Sim -> all.map { it.first }.filter { it.kind == AccountKind.Sim }.let { sims ->
            if (sims.size < 2) getString(R.string.home_account_sim_card) else getString(R.string.home_account_sim, sims.indexOf(a) + 1)
        }
        else -> a.label.ifEmpty { a.name }
    }

    private fun accountSub(a: ContactAccount?, title: String): String? = when (a?.kind) {
        null -> getString(R.string.home_account_all_sub)
        AccountKind.Google -> getString(R.string.home_account_google)
        AccountKind.Phone -> getString(R.string.home_account_phone_sub)
        AccountKind.Sim -> getString(R.string.home_account_sim_card)
        AccountKind.WhatsApp, AccountKind.Other -> a.name
    }.takeIf { it != title }

    private fun chooseAccount() {
        val ctx = requireContext()
        val s = vm.state.value
        val v = HomeAccountSheetBinding.inflate(layoutInflater)
        val o = Overlay(home, v.root, v.scrim, v.sheet, sheet = true)
        val list = listOf<Pair<ContactAccount?, Int>>(null to s.contactCount) + s.accounts
        v.rows.rows(list.size, { i, p -> HomeAccountRowBinding.inflate(i, p, false) }) { r, i ->
            val (a, count) = list[i]
            val on = a == s.account
            val green = a?.kind == AccountKind.WhatsApp
            r.root.box.fill = if (on) ctx.col(R.color.soft) else Color.TRANSPARENT
            r.root.isSelected = on
            r.acIcon.setImageResource(accountIcon(a))
            r.acIcon.box.fill = ctx.col(if (on) R.color.surface else if (green) R.color.av_green_bg else R.color.raised)
            r.acIcon.imageTintList = ColorStateList.valueOf(ctx.col(if (green) R.color.whatsapp else if (on) R.color.on_soft else R.color.text))
            r.acTitle.text = accountTitle(a, s.accounts)
            r.acSub.text = accountSub(a, r.acTitle.text.toString())
            r.acSub.isVisible = r.acSub.text.isNotEmpty()
            r.acCount.text = count.toString()
            r.acCount.setTextColor(ctx.col(if (on) R.color.on_soft else R.color.text2))
            r.acCheck.isInvisible = !on
            r.root.setOnClickListener { vm.setAccount(a); _b?.conList?.scrollToPosition(0); o.close() }
        }
    }

    private fun renderBand(s: HomeUiState) = with(b.conBand) {
        bandSub.text = resources.getQuantityString(R.plurals.home_people, s.contactCount, s.contactCount)
        bandSearchHint.text = getString(R.string.home_search_n_contacts, s.contactCount)
        when {
            s.contactsError -> {
                bandEmpty.set(R.drawable.ic_alert, R.string.home_contacts_error, R.string.home_error_text, R.drawable.ic_refresh, R.string.common_try_again) { vm.retry() }
            }
            else -> {
                bandEmpty.set(R.drawable.ic_users, R.string.home_no_contacts_yet, R.string.home_no_contacts_yet_text, R.drawable.ic_plus, R.string.home_add_contact) { Intents.save(requireContext(), null) }
            }
        }
    }

    private fun letterOf(c: Contact) = c.name.trim().firstOrNull()?.takeIf { it.isLetter() }?.uppercaseChar()?.toString() ?: "#"

    // ---------------- A–Z rail ----------------

    private fun buildRail() {
        b.conRail.removeAllViews()
        val d = resources.displayMetrics.density
        railLetters.forEach { l ->
            b.conRail.addView(
                BoxText(requireContext()).apply {
                    text = l
                    textSize = 10f
                    gravity = android.view.Gravity.CENTER
                    includeFontPadding = false
                    box.setRadius(8 * d)
                },
                // The weight only shrinks: a full A–Z closes up to end above the dock.
                LinearLayout.LayoutParams((16 * d).toInt(), (15 * d).toInt(), 1f),
            )
        }
        thinRail()
        activeLetter = null
        syncRail()
    }

    /** On a short screen every 2nd (3rd…) letter shows, so each keeps 12dp; dragging still reaches them all. */
    private fun thinRail() {
        val rail = _b?.conRail ?: return
        val m = rail.layoutParams as ViewGroup.MarginLayoutParams
        val room = b.root.height - m.topMargin - m.bottomMargin
        if (room <= 0) return
        val need = railLetters.size * 12 * resources.displayMetrics.density
        val step = kotlin.math.ceil(need / room).toInt().coerceAtLeast(1)
        rail.children.forEachIndexed { i, v -> v.isVisible = i % step == 0 }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupRail() {
        b.conRail.setOnTouchListener { v, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE) {
                val n = railLetters.size
                if (n > 0) {
                    val k = (e.y / v.height * n).toInt().coerceIn(0, n - 1)
                    val pos = adapter.currentList.indexOfFirst { it is Item.Letter && it.letter == railLetters[k] }
                    if (pos >= 0) (b.conList.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(pos, 0)
                }
            }
            true
        }
    }

    /** Highlights the letter of the first row on screen (800 on the soft chip; others 600 text3). */
    private fun syncRail() {
        val lm = _b?.conList?.layoutManager as? LinearLayoutManager ?: return
        val list = adapter.currentList
        val first = lm.findFirstVisibleItemPosition().coerceAtLeast(0)
        val cur = (first until list.size).firstNotNullOfOrNull { list[it].let { i -> (i as? Item.Letter)?.letter ?: (i as? Item.Row)?.letter } }
        if (cur == activeLetter && b.conRail.childCount > 0 && activeLetter != null) return
        activeLetter = cur
        val ctx = requireContext()
        for (i in 0 until b.conRail.childCount) {
            val t = b.conRail.getChildAt(i) as BoxText
            val on = railLetters.getOrNull(i) == cur
            t.box.fill = if (on) ctx.col(R.color.soft) else android.graphics.Color.TRANSPARENT
            t.setTextColor(ctx.col(if (on) R.color.on_soft else R.color.text3))
            t.typeface = androidx.core.content.res.ResourcesCompat.getFont(ctx, if (on) R.font.inter_bold else R.font.inter_semibold)
        }
    }

    // ---------------- List ----------------

    private fun bindFavs(fb: HomeConFavsBinding, favs: List<Contact>) {
        val ctx = requireContext()
        fb.favsSeeAll.setOnClickListener { Nav.open(home, R.id.favorites) }
        val row = fb.favsRow
        row.removeAllViews()
        val inf = LayoutInflater.from(ctx)
        fun gap() = row.addView(Space(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        favs.forEach { c ->
            val r = HomeFavRingBinding.inflate(inf, row, false)
            r.ringAvatar.avatar(c.name, c.photo)
            r.ringName.text = c.name.trim().substringBefore(' ')
            r.root.contentDescription = c.name
            r.root.setOnClickListener { Nav.open(home, "Home", R.id.detail, Nav.detail(c.id)) }
            row.addView(r.root)
            gap()
        }
        val add = HomeFavRingBinding.inflate(inf, row, false)
        add.ringOuter.isVisible = false
        add.ringAdd.isVisible = true
        add.ringName.setText(R.string.home_add)
        add.ringName.setTextColor(ctx.col(R.color.text2))
        add.root.setOnClickListener { Nav.open(home, R.id.favorites) }
        row.addView(add.root)
        if (favs.isEmpty()) gap()
    }

    private fun bindLetter(lb: HomeLetterSectionBinding, it: Item.Letter) {
        lb.root.setPadding(lb.root.paddingLeft, ((if (it.first) 16 else 12) * resources.displayMetrics.density).toInt(), lb.root.paddingRight, 0)
        lb.letter.text = it.letter
    }

    private fun bindRow(r: HomeContactRowBinding, c: Contact, rule: Boolean) {
        val ctx = requireContext()
        r.crRule.isVisible = rule
        r.crAvatar.bind(c.name, photo = c.photo)
        r.crName.text = c.name
        r.crMeta.text = c.types.ifBlank { c.number }
        r.crCall.contentDescription = getString(R.string.home_call_person, c.name)
        r.crCall.setOnClickListener { Intents.call(ctx, c.number) }
        r.crRow.setOnClickListener { Nav.open(home, "Home", R.id.detail, Nav.detail(c.id)) }
        r.crRow.setOnLongClickListener { confirmBlock(c.name, c.number); true }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
        railLetters = emptyList() // the next view starts with an empty rail
    }

    private sealed class Item(val key: String) {
        data class Favs(val favs: List<Contact>) : Item("favs")
        data class Letter(val letter: String, val first: Boolean) : Item("l:$letter")
        data class Row(val contact: Contact, val letter: String, val place: CardPlace) : Item("c:${contact.id}")
        data object Empty : Item("empty")
        data object Loading : Item("loading")
    }

    private class VH(val vb: ViewBinding) : RecyclerView.ViewHolder(vb.root)

    private inner class Adapter : ListAdapter<Item, VH>(object : DiffUtil.ItemCallback<Item>() {
        override fun areItemsTheSame(a: Item, b: Item) = a.key == b.key
        override fun areContentsTheSame(a: Item, b: Item) = a == b
    }) {
        override fun getItemViewType(position: Int) = when (getItem(position)) {
            is Item.Favs -> 0
            is Item.Letter -> 1
            Item.Empty -> 2
            Item.Loading -> 3
            is Item.Row -> 4
        }

        override fun onCreateViewHolder(p: ViewGroup, type: Int): VH {
            val i = LayoutInflater.from(p.context)
            return VH(
                when (type) {
                    0 -> HomeConFavsBinding.inflate(i, p, false)
                    1 -> HomeLetterSectionBinding.inflate(i, p, false)
                    3 -> skeleton(i, p)
                    4 -> HomeContactRowBinding.inflate(i, p, false)
                    else -> HomeStateEmptyBinding.inflate(i, p, false).also { e ->
                        e.root.setPadding(e.root.paddingLeft, (40 * p.resources.displayMetrics.density).toInt(), e.root.paddingRight, 0)
                        e.set(R.drawable.ic_search, R.string.home_no_contacts, R.string.home_no_contacts_text, null, null, null)
                    }
                },
            )
        }

        override fun onBindViewHolder(h: VH, pos: Int) {
            when (val it = getItem(pos)) {
                is Item.Favs -> bindFavs(h.vb as HomeConFavsBinding, it.favs)
                is Item.Letter -> bindLetter(h.vb as HomeLetterSectionBinding, it)
                is Item.Row -> { h.itemView.clipToCard(it.place); bindRow(h.vb as HomeContactRowBinding, it.contact, rule = !it.place.first) }
                Item.Empty, Item.Loading -> Unit
            }
        }
    }
}
