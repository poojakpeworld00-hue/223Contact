package com.contacts.phone.sms.call.blocker.ui.home

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Space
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
import com.contacts.phone.sms.call.blocker.databinding.HomeConFavsBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeContactRowBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeContactsBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeFavRingBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeLetterSectionBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeStateEmptyBinding
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.BoxText
import kotlinx.coroutines.launch

/** Home · Contacts: count, Favourites, Add, search, favourites strip, A–Z cards and the letter rail; permission / loading / empty / error states. */
class HomeContactsFragment : Fragment() {
    private var _b: HomeContactsBinding? = null
    private val b get() = _b!!
    private val vm get() = home.vm
    private val adapter = Adapter()
    private var railLetters: List<String> = emptyList()
    private var activeLetter: String? = null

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
        b.conList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = syncRail()
        })
        setupRail()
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

    private fun render(s: HomeUiState) {
        val perm = !s.hasContacts
        val band = !perm && s.contactsLoaded && (s.contactsError || s.contactCount == 0)
        b.conCount.isVisible = !perm && s.contactsLoaded
        b.conFavs.isVisible = !perm
        b.conAdd.isVisible = !perm
        b.conSettings.root.isVisible = perm
        b.conSearchWrap.isVisible = !perm
        b.conAdWrap.isVisible = !perm
        b.conList.isVisible = !perm
        b.conPerm.root.isVisible = perm
        b.conBand.root.isVisible = band
        b.conCount.text = s.contactCount.toString()
        if (band) renderBand(s)
        val list = !perm && !band
        val items = mutableListOf<Item>()
        if (list && !s.contactsLoaded) items += Item.Loading
        else if (list) {
            if (s.contactQuery.isBlank()) items += Item.Favs(s.favorites.take(4))
            if (s.contacts.isEmpty()) items += Item.Empty
            else s.contacts.groupBy(::letterOf).entries.forEachIndexed { k, (l, c) -> items += Item.Letter(l, c, k == 0) }
        }
        adapter.submitList(items) { syncRail() }
        val letters = items.filterIsInstance<Item.Letter>().map { it.letter }
        if (letters != railLetters) { railLetters = letters; buildRail() }
        b.conRail.isVisible = list && letters.isNotEmpty()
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
        activeLetter = null
        syncRail()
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

    /** Highlights the letter of the first card on screen (800 on the soft chip; others 600 text3). */
    private fun syncRail() {
        val lm = _b?.conList?.layoutManager as? LinearLayoutManager ?: return
        val list = adapter.currentList
        val first = lm.findFirstVisibleItemPosition().coerceAtLeast(0)
        val cur = (first until list.size).firstNotNullOfOrNull { (list[it] as? Item.Letter)?.letter }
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
            r.ringAvatar.avatar(c.name)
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
        val ctx = requireContext()
        val d = resources.displayMetrics.density
        lb.root.setPadding(lb.root.paddingLeft, ((if (it.first) 16 else 12) * d).toInt(), lb.root.paddingRight, 0)
        lb.letter.text = it.letter
        lb.letterCard.rows(it.contacts.size, { i, p -> HomeContactRowBinding.inflate(i, p, false) }) { r, i ->
            val c = it.contacts[i]
            r.crRule.isVisible = i > 0
            r.crAvatar.bind(c.name)
            r.crName.text = c.name
            r.crMeta.text = c.types.ifBlank { c.number }
            r.crCall.contentDescription = getString(R.string.home_call_person, c.name)
            r.crCall.setOnClickListener { Intents.call(ctx, c.number) }
            r.crRow.setOnClickListener { Nav.open(home, "Home", R.id.detail, Nav.detail(c.id)) }
            r.crRow.setOnLongClickListener { confirmBlock(c.name, c.number); true }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
        railLetters = emptyList() // the next view starts with an empty rail
    }

    private sealed class Item(val key: String) {
        data class Favs(val favs: List<Contact>) : Item("favs")
        data class Letter(val letter: String, val contacts: List<Contact>, val first: Boolean) : Item("l:$letter")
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
        }

        override fun onCreateViewHolder(p: ViewGroup, type: Int): VH {
            val i = LayoutInflater.from(p.context)
            return VH(
                when (type) {
                    0 -> HomeConFavsBinding.inflate(i, p, false)
                    1 -> HomeLetterSectionBinding.inflate(i, p, false)
                    3 -> skeleton(i, p)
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
                Item.Empty, Item.Loading -> Unit
            }
        }
    }
}
