package com.contacts.phone.sms.call.blocker.ui.home

import android.animation.ValueAnimator
import androidx.core.animation.doOnEnd
import com.contacts.phone.sms.call.blocker.ui.access.AccessRequest
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.text.buildSpannedString
import androidx.core.text.color
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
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
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.databinding.HomeCallRowBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeCallSheetBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeCallTrayBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeChipBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeKpActionBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeRecChipsBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeRecentsBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeStateEmptyBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallFilter
import com.contacts.phone.sms.call.blocker.ui.access.SpecialAccess
import com.contacts.phone.sms.call.blocker.ui.block.BlockUi
import com.contacts.phone.sms.call.blocker.ui.block.Overlay
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.bidi
import com.contacts.phone.sms.call.blocker.ui.common.callTime
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.CardPlace
import com.contacts.phone.sms.call.blocker.ui.widget.CardRows
import com.contacts.phone.sms.call.blocker.ui.widget.clipToCard
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf
import com.contacts.phone.sms.call.blocker.ui.widget.up
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Home · Recents: Today card, filter chips and calls by day; the permission, empty, loading and error states. */
class HomeRecentsFragment : Fragment() {
    private var _b: HomeRecentsBinding? = null
    private val b get() = _b!!
    private val vm get() = home.vm
    private val adapter = Adapter()

    /** PermBanner: hidden while the permission or band state shows (they ask themselves). */
    private var bannerAllowed = false

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = HomeRecentsBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, s: Bundle?) {
        b.recSearch.root.setImageResource(R.drawable.ic_search)
        b.recSearch.root.contentDescription = getString(R.string.home_search_calls)
        b.recSearch.root.setOnClickListener { if (vm.state.value.hasCalls) Nav.open(home, "Home", R.id.callSearch) else home.allowTab("recents") }
        b.recSettings.root.setImageResource(R.drawable.ic_gear)
        b.recSettings.root.contentDescription = getString(R.string.home_settings)
        b.recSettings.root.setOnClickListener { Nav.open(home, "HomeSettings", R.id.settings) }
        b.recList.layoutManager = LinearLayoutManager(requireContext())
        b.recList.adapter = adapter
        b.recList.itemAnimator = null
        b.recList.addItemDecoration(CardRows(requireContext()) { (adapter.currentList.getOrNull(it) as? Item.Row)?.place })
        b.recList.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean { b.root.removeCallbacks(showHint); hintAnim?.cancel(); return false }
        }) // before SwipeLeft, so the hint is gone when a real swipe takes the row
        b.recList.addOnItemTouchListener(SwipeLeft(::callAt, ::sheet))
        // Back in front after an ad, a dialog or a permission question: the swipe hint may show now.
        b.root.viewTreeObserver.addOnWindowFocusChangeListener { if (it) hintSoon() }
        b.accBanner.accBannerEnable.setOnClickListener { finishSetup() }
        b.recPerm.setup(recents = true, onAllow = { home.allowTab("recents") }, onLater = { home.selectTab(Nav.TAB_KEYPAD) })
        with(b.recBand) {
            bandTitle.setText(R.string.home_tab_recents)
            bandSearchHint.setText(R.string.home_search_calls_numbers)
            bandSearch.setOnClickListener { Nav.open(home, "Home", R.id.lookup, Nav.lookup()) }
            bandSettings.setOnClickListener { Nav.open(home, "HomeSettings", R.id.settings) }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Block / Unblock in the open rows follows the block list.
                launch {
                    requireContext().container.blocks.blocked.collect {
                        for (v in b.recList.children) ((b.recList.getChildViewHolder(v) as? VH)?.vb as? HomeCallTrayBinding)?.let(::bindBlock)
                    }
                }
                vm.state.combine(Ads.ready) { st, _ -> st }.collect { render(it) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateBanner()
    }

    /** The reference PermissionBanner: shown while something of the five is pending (not granted, not denied twice) and RC perm_reask.banner is on. */
    private fun updateBanner() {
        val b = _b ?: return
        val c = context ?: return
        b.accBanner.root.isVisible = bannerAllowed && Perms.reaskOn(c, "banner") && Perms.pending(c).isNotEmpty()
    }

    /** Enable: the pending runtime permissions (one dialog each); when none is left, the display-over-apps page. Never App info. */
    private val overlay = AccessRequest(this, SpecialAccess.OVERLAY, "home_banner") { vm.refresh(); updateBanner() }

    private fun finishSetup() {
        val c = requireContext()
        val runtime = Perms.pending(c).filter { it.runtime }
        if (runtime.isNotEmpty()) home.perms.ask("home_banner", runtime, { vm.refresh(); updateBanner() }) {}
        else if (!Perms.overlay(c)) overlay.start()
    }

    private fun render(s: HomeUiState) {
        if (isHidden) return // rendered again when the tab shows
        val ctx = requireContext()
        val perm = !s.hasCalls
        val band = !perm && s.callsLoaded && (s.callsError || s.allCallsCount == 0)
        b.recPerm.root.isVisible = perm
        b.recList.isVisible = !perm
        b.recMain.isVisible = !band
        b.recBand.root.isVisible = band
        bannerAllowed = !perm && !band
        updateBanner()
        renderSub(s, shown = !perm && !band)
        if (band) renderBand(s)
        if (perm || band) return
        val items = mutableListOf<Item>(
            Item.Chips(s.filter, s.missedToday),
        )
        if (!s.callsLoaded) items += Item.Loading
        else if (s.calls.isEmpty()) items += Item.Empty
        else {
            // Reference: the native slot right after the 3rd call, splitting the card around it.
            val cut = if (AdSlots.nativeSlotOn(ctx, "HomeRecents") && s.calls.size >= 3) 3 else 0
            fun tray(c: CallEntry) = c.name == null && c.number.any(Char::isDigit)
            s.calls.forEachIndexed { i, c ->
                if (cut > 0 && i == cut) items += Item.Ad
                val first = i == 0 || i == cut
                val place = CardPlace(first, last = i == s.calls.lastIndex || i == cut - 1, top = if (i == 0) 12 else 0)
                items += Item.Row(c, place, tray(c), rule = !first)
            }
            if (cut == s.calls.size) items += Item.Ad
        }
        adapter.submitList(items) { hintSoon() }
    }

    /** Under the title: "128 calls · 9 missed", the missed part red. Its line is kept while the calls load, so nothing jumps. */
    private fun renderSub(s: HomeUiState, shown: Boolean) {
        b.recSub.isVisible = shown
        if (!shown) return
        b.recSub.text = if (!s.callsLoaded) "" else buildSpannedString {
            append(resources.getQuantityString(R.plurals.home_calls_count, s.allCallsCount, s.allCallsCount))
            if (s.missedCount > 0) {
                append(getString(R.string.home_meta_sep))
                color(requireContext().col(R.color.danger)) { append(getString(R.string.home_missed_count, s.missedCount)) }
            }
        }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && _b != null) { render(vm.state.value); hintSoon() }
    }

    private val showHint = Runnable { hint() }
    private var hinted = false // once per app open
    private var hintAnim: ValueAnimator? = null

    /** The swipe hint, a moment after the list settles; [hint] checks that nothing else is on screen. */
    private fun hintSoon() {
        val root = _b?.root ?: return
        root.removeCallbacks(showHint)
        if (!hinted && requireContext().container.settings.swipeHints < SWIPE_HINTS) root.postDelayed(showHint, 900)
    }

    /** "More" slides in twice by itself from the first call's right edge. Any touch stops it. */
    private fun hint() {
        val b = _b ?: return
        val ctx = context ?: return
        if (hinted || isHidden || !isResumed || !b.root.hasWindowFocus() || !b.recList.isShown || !ValueAnimator.areAnimatorsEnabled()) return
        if (b.recList.scrollState != RecyclerView.SCROLL_STATE_IDLE) return
        val at = adapter.currentList.indexOfFirst { it is Item.Row }
        val row = b.recList.findViewHolderForAdapterPosition(at)?.itemView ?: return
        val seen = android.graphics.Rect()
        if (row.width == 0 || !row.getGlobalVisibleRect(seen) || seen.height() < row.height) return // scrolled away
        hinted = true
        ctx.container.settings.swipeHints++

        val box = SwipeBox(row)
        hintAnim = row.kf(3600) {
            repeat = false
            ease = Ease.easeInOut
            custom(0f to 0f, .16f to 1f, .32f to 1f, .46f to 0f, .56f to 0f, .7f to 1f, .86f to 1f, 1f to 0f) { box.pull(box.width * it) }
        }.apply { doOnEnd { box.remove() } }
    }

    private fun renderBand(s: HomeUiState) = with(b.recBand) {
        bandSub.isVisible = false
        bandChipsScroll.isVisible = true
        chips(bandChips, s.filter, s.missedToday, onBand = true)
        when {
            s.callsError -> {
                bandEmpty.set(R.drawable.ic_alert, R.string.home_calls_error, R.string.home_error_text, R.drawable.ic_refresh, R.string.common_try_again) { vm.retry() }
            }
            else -> {
                bandEmpty.set(R.drawable.ic_clock, R.string.home_no_calls, R.string.home_no_calls_text, R.drawable.ic_keypad_w3, R.string.home_open_keypad) { home.selectTab(Nav.TAB_KEYPAD) }
            }
        }
    }

    /** All · Missed (today's count) · Incoming · Outgoing. */
    private fun chips(row: ViewGroup, cur: CallFilter, missed: Int, onBand: Boolean) {
        val names = listOf(R.string.home_all, R.string.home_missed, R.string.home_incoming, R.string.home_outgoing)
        row.rows(CallFilter.entries.size, { i, p -> HomeChipBinding.inflate(i, p, false) }) { c, i ->
            val f = CallFilter.entries[i]
            c.chipLabel.setText(names[i])
            c.chipCount.isVisible = f == CallFilter.Missed && missed > 0
            c.chipCount.text = missed.toString()
            c.style(f == cur, onBand)
            c.root.setOnClickListener { vm.setFilter(f) }
        }
    }

    private fun open(c: CallEntry) = vm.openNumber(
        c.number,
        { id -> Nav.open(home, "Home", R.id.detail, Nav.detail(id)) },
        { n -> Nav.open(home, "Home", R.id.lookup, Nav.lookup(n)) },
    )

    private fun bindRow(r: HomeCallRowBinding, c: CallEntry, rule: Boolean) {
        val ctx = requireContext()
        r.bindCall(c, rule)
        r.rowCall.setOnClickListener { Intents.call(ctx, c.number) }
        r.row.setOnClickListener { open(c) }
        r.row.setOnLongClickListener { confirmBlock(c.name, c.number); true }
        swipeAction(r.row, c)
    }

    /** The call row under a point of the list. */
    private fun callAt(x: Float, y: Float): Pair<View, CallEntry>? {
        val item = b.recList.findChildViewUnder(x, y) ?: return null
        val row = adapter.currentList.getOrNull(b.recList.getChildAdapterPosition(item)) as? Item.Row ?: return null
        return item to row.call
    }

    /** Screen readers can't swipe the row: the sheet is in their actions menu instead. */
    private fun swipeAction(row: View, c: CallEntry) = ViewCompat.replaceAccessibilityAction(
        row, AccessibilityActionCompat(R.id.recSheet, null), getString(R.string.home_more_for, c.name ?: c.number),
    ) { _, _ -> sheet(c); true }

    /** Swipe left: the call's options in a bottom sheet. */
    private fun sheet(c: CallEntry) {
        val ctx = requireContext()
        ctx.container.settings.swipeHints = SWIPE_HINTS
        val s = HomeCallSheetBinding.inflate(LayoutInflater.from(ctx))
        val o = Overlay(home, s.root, s.scrim, s.sheet, sheet = true)
        fun go(act: () -> Unit) = View.OnClickListener { o.close { if (isAdded) act() } }
        s.csAvatar.bind(c.name ?: c.number, unknown = c.name == null, c.photo)
        s.csName.text = c.name ?: c.number
        s.csSub.text = listOfNotNull(bidi(c.number).takeIf { c.name != null }, ctx.callMeta(c).takeIf { it.isNotBlank() }, callTime(c.date)).joinToString(getString(R.string.home_meta_sep))
        class Quick(val icon: Int, val label: Int, val bg: Int, val fg: Int, val act: () -> Unit)
        val quick = listOf(
            Quick(R.drawable.ic_phone, R.string.home_menu_call, R.color.primary, R.color.white) { Intents.call(ctx, c.number) },
            Quick(R.drawable.ic_message, R.string.home_menu_message, R.color.raised, R.color.text) { Intents.sms(ctx, c.number) },
            Quick(R.drawable.ic_whatsapp, R.string.home_menu_whatsapp, R.color.av_green_bg, R.color.whatsapp) { Intents.whatsapp(ctx, c.number) },
            Quick(R.drawable.ic_search, R.string.home_look_up, R.color.soft, R.color.on_soft) { Nav.open(home, "Home", R.id.lookup, Nav.lookup(c.number)) },
        )
        s.csActions.rows(quick.size, { i, p -> HomeKpActionBinding.inflate(i, p, false) }) { r, i ->
            val q = quick[i]
            r.actIcon.setImageResource(q.icon)
            r.actIcon.box.fill = ctx.col(q.bg)
            r.actIcon.imageTintList = ColorStateList.valueOf(ctx.col(q.fg))
            r.actText.setText(q.label)
            r.root.setOnClickListener(go(q.act))
        }
        s.csFav.isVisible = c.name != null
        s.csFav.setOnClickListener(go { vm.favoriteNumber(c.number) })
        s.csHistory.setOnClickListener(go { open(c) })
        val blocks = ctx.container.blocks
        val blocked = blocks.isBlocked(c.number)
        BlockUi.paint(blocked, s.csBlockIcon, s.csBlockText, null)
        s.csBlockText.setText(if (blocked) R.string.home_kp_unblock else R.string.home_block)
        s.csBlock.setOnClickListener(go { if (blocked) BlockUi.unblock(this, c.name, c.number) else confirmBlock(c.name, c.number) })
    }

    private fun bindTray(t: HomeCallTrayBinding, c: CallEntry, rule: Boolean, key: String) {
        val ctx = requireContext()
        val lookup = View.OnClickListener { Nav.open(home, "Home", R.id.lookup, Nav.lookup(c.number)) }
        with(t.trayRow) {
            bindCall(c, rule)
            rowMore.isVisible = true
            rowCall.setImageResource(R.drawable.ic_search)
            rowCall.contentDescription = getString(R.string.home_look_up)
            rowCall.setOnClickListener(lookup)
            row.setOnClickListener { toggle(t, key) }
            row.setOnLongClickListener { confirmBlock(null, c.number); true }
            swipeAction(row, c)
        }
        t.trayLookup.setOnClickListener(lookup)
        t.trayCall.setOnClickListener { Intents.call(ctx, c.number) }
        t.trayBlock.tag = c.number
        bindBlock(t)
        drop(t, open = key == openKey, animate = false)
    }

    /** Block, or Unblock for a number on the block list. */
    private fun bindBlock(t: HomeCallTrayBinding) {
        val number = t.trayBlock.tag as String
        val blocked = requireContext().container.blocks.isBlocked(number)
        t.trayBlock.isVisible = !blocked
        t.trayUnblock.isVisible = blocked
        t.trayBlock.setOnClickListener { confirmBlock(null, number) }
        t.trayUnblock.setOnClickListener { BlockUi.unblock(this, null, number) }
    }

    /** The row whose options are open; one at a time. */
    private var openKey: String? = null

    private fun toggle(t: HomeCallTrayBinding, key: String) {
        val open = key != openKey
        openKey = key.takeIf { open }
        for (v in b.recList.children) {
            val other = (b.recList.getChildViewHolder(v) as? VH)?.vb as? HomeCallTrayBinding ?: continue
            if (other !== t && other.trayDrop.isVisible) drop(other, open = false, animate = true)
        }
        drop(t, open, animate = true)
    }

    private fun drop(t: HomeCallTrayBinding, open: Boolean, animate: Boolean) {
        val box = t.trayDrop
        val buttons = listOf(t.trayLookup, t.trayCall, t.trayBlock, t.trayUnblock)
        val to = if (open) (60 * resources.displayMetrics.density).toInt() else 0
        fun height(h: Int) { box.isVisible = h > 0; box.updateLayoutParams { height = h } }
        (box.tag as? ValueAnimator)?.cancel()
        val arrow = t.trayRow.rowMore
        arrow.animate().cancel()
        if (animate && ValueAnimator.areAnimatorsEnabled()) {
            arrow.animate().rotation(if (open) 180f else 0f).setDuration(260).start()
            box.tag = ValueAnimator.ofInt(if (box.isVisible) box.layoutParams.height else 0, to).apply {
                duration = 260
                interpolator = Ease.out
                addUpdateListener { height(it.animatedValue as Int) }
                doOnEnd { if (open && openKey != null) _b?.recList?.showWhole(t.root) }
                start()
            }
            if (open) buttons.forEachIndexed { i, v -> v.up(40L * i, -10f, 260) }
        } else {
            arrow.rotation = if (open) 180f else 0f
            height(to)
            buttons.forEach { it.animate().cancel(); it.alpha = 1f; it.translationY = 0f }
        }
        // TalkBack says whether the row is open.
        val (now, not) = if (open) AccessibilityActionCompat.ACTION_COLLAPSE to AccessibilityActionCompat.ACTION_EXPAND
        else AccessibilityActionCompat.ACTION_EXPAND to AccessibilityActionCompat.ACTION_COLLAPSE
        ViewCompat.replaceAccessibilityAction(t.trayRow.row, not, null, null)
        ViewCompat.replaceAccessibilityAction(t.trayRow.row, now, null) { v, _ -> v.performClick() }
    }

    /** Options opened at the very bottom: brings them above the tab bar. */
    private fun RecyclerView.showWhole(item: View) {
        val hidden = item.bottom - (height - paddingBottom)
        if (item.parent === this && hidden > 0) smoothScrollBy(0, hidden)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        b.root.removeCallbacks(showHint)
        hintAnim?.cancel()
        _b = null
    }

    private companion object { const val SWIPE_HINTS = 3 }

    private sealed class Item(val key: String) {
        data class Chips(val filter: CallFilter, val missed: Int) : Item("chips")
        data class Row(val call: CallEntry, val place: CardPlace, val tray: Boolean, val rule: Boolean) : Item("${call.number}|${call.date}")
        data object Empty : Item("empty")
        data object Loading : Item("loading")
        data object Ad : Item("ad")
    }

    private open class VH(val vb: ViewBinding?, v: View = vb!!.root) : RecyclerView.ViewHolder(v)
    private class AdVH(v: View) : VH(null, v)

    private inner class Adapter : ListAdapter<Item, VH>(object : DiffUtil.ItemCallback<Item>() {
        override fun areItemsTheSame(a: Item, b: Item) = a.key == b.key
        override fun areContentsTheSame(a: Item, b: Item) = a == b
    }) {
        override fun getItemViewType(position: Int) = when (val it = getItem(position)) {
            is Item.Chips -> 1
            is Item.Row -> if (it.tray) 6 else 2
            Item.Empty -> 3
            Item.Ad -> 4
            Item.Loading -> 5
        }

        override fun onCreateViewHolder(p: ViewGroup, type: Int): VH {
            val i = LayoutInflater.from(p.context)
            if (type == 4) return AdVH(adRow(p, viewLifecycleOwner, "HomeRecents", "mid2", 16, 10))
            return VH(
                when (type) {
                    1 -> HomeRecChipsBinding.inflate(i, p, false)
                    2 -> HomeCallRowBinding.inflate(i, p, false)
                    6 -> HomeCallTrayBinding.inflate(i, p, false)
                    5 -> skeleton(i, p)
                    else -> HomeStateEmptyBinding.inflate(i, p, false).also { e ->
                        e.root.setPadding(e.root.paddingLeft, (40 * p.resources.displayMetrics.density).toInt(), e.root.paddingRight, 0)
                        e.set(R.drawable.ic_clock, R.string.home_no_calls_filtered, R.string.home_no_calls_filtered_text, null, null, null)
                    }
                },
            )
        }

        override fun onBindViewHolder(h: VH, pos: Int) {
            when (val it = getItem(pos)) {
                is Item.Chips -> chips((h.vb as HomeRecChipsBinding).chipRow, it.filter, it.missed, onBand = false)
                is Item.Row -> {
                    h.itemView.clipToCard(it.place)
                    if (it.tray) bindTray(h.vb as HomeCallTrayBinding, it.call, it.rule, it.key) else bindRow(h.vb as HomeCallRowBinding, it.call, it.rule)
                }
                Item.Empty, Item.Ad, Item.Loading -> Unit
            }
        }
    }
}
