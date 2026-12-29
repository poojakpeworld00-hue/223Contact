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
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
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
import com.contacts.phone.sms.call.blocker.databinding.HomeRecHeroBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeRecentsBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeSectionBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeStateEmptyBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallFilter
import com.contacts.phone.sms.call.blocker.domain.model.CallType
import com.contacts.phone.sms.call.blocker.ui.access.SpecialAccess
import com.contacts.phone.sms.call.blocker.ui.block.CallBlocking
import com.contacts.phone.sms.call.blocker.ui.block.Overlay
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.callTime
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.BoxView
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf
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
        b.recSearch.root.setOnClickListener { Nav.open(home, "Home", R.id.lookup, Nav.lookup()) }
        b.recSettings.root.setImageResource(R.drawable.ic_sliders)
        b.recSettings.root.contentDescription = getString(R.string.home_settings)
        b.recSettings.root.setOnClickListener { Nav.open(home, "HomeSettings", R.id.settings) }
        b.recList.layoutManager = LinearLayoutManager(requireContext())
        b.recList.adapter = adapter
        b.recList.itemAnimator = null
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
        val ctx = requireContext()
        val perm = !s.hasCalls
        val band = !perm && s.callsLoaded && (s.callsError || s.allCallsCount == 0)
        b.recPerm.root.isVisible = perm
        b.recList.isVisible = !perm
        b.recMain.isVisible = !band
        b.recBand.root.isVisible = band
        bannerAllowed = !perm && !band
        updateBanner()
        if (band) renderBand(s)
        if (perm || band) return
        val items = mutableListOf<Item>(
            Item.Hero(s.callsLoaded, s.callsToday, s.missedToday, s.blockedToday, s.todaySlots, CallBlocking.active(ctx)),
            Item.Chips(s.filter, s.missedToday),
        )
        if (!s.callsLoaded) items += Item.Loading
        else if (s.calls.isEmpty()) items += Item.Empty
        else {
            // Reference: the native slot right after the 3rd call, splitting that day's card around it.
            var before = 0
            var adPlaced = !AdSlots.nativeSlotOn(ctx, "HomeRecents")
            s.calls.groupBy { dayLabel(ctx, it.date) }.entries.forEachIndexed { k, (day, list) ->
                if (adPlaced || before + list.size < 3) items += Item.Section(day, list, k == 0)
                else {
                    val cut = 3 - before
                    items += Item.Section(day, list.take(cut), k == 0)
                    items += Item.Ad
                    if (cut < list.size) items += Item.Section(day, list.drop(cut), first = false, head = false)
                    adPlaced = true
                }
                before += list.size
            }
        }
        adapter.submitList(items) { hintSoon() }
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) hintSoon()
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

    /** The first call slides left twice by itself, pulling "More options" in from its right edge. Any touch stops it. */
    private fun hint() {
        val b = _b ?: return
        val ctx = context ?: return
        if (hinted || isHidden || !isResumed || !b.root.hasWindowFocus() || !b.recList.isShown || !ValueAnimator.areAnimatorsEnabled()) return
        if (b.recList.scrollState != RecyclerView.SCROLL_STATE_IDLE) return
        val at = adapter.currentList.indexOfFirst { it is Item.Section }
        val card = ((b.recList.findViewHolderForAdapterPosition(at) as? VH)?.vb as? HomeSectionBinding)?.secCard ?: return
        val row = card.getChildAt(0) ?: return
        val seen = android.graphics.Rect()
        if (row.width == 0 || !row.getGlobalVisibleRect(seen) || seen.height() < row.height || row.translationX != 0f) return // scrolled away, or being swiped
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

    private fun bindSection(sb: HomeSectionBinding, sec: Item.Section) {
        val ctx = requireContext()
        sb.secLabel.text = sec.label
        (sb.secLabel.parent as View).isVisible = sec.head
        sb.root.setPadding(sb.root.paddingLeft, ((if (!sec.head) 0 else if (sec.first) 16 else 12) * resources.displayMetrics.density).toInt(), sb.root.paddingRight, 0)
        sb.secAction.isVisible = sec.first
        sb.secAction.setText(R.string.home_clear)
        sb.secAction.setOnClickListener { vm.clearCalls() }
        val card = sb.secCard
        val inf = LayoutInflater.from(ctx)
        sec.calls.forEachIndexed { i, c ->
            val tray = c.missed && c.name == null
            val old = card.getChildAt(i)?.tag
            val fits = if (tray) old is HomeCallTrayBinding else old is HomeCallRowBinding
            if (!fits) {
                val nb: ViewBinding = if (tray) HomeCallTrayBinding.inflate(inf, card, false) else HomeCallRowBinding.inflate(inf, card, false)
                nb.root.tag = nb
                if (card.getChildAt(i) != null) card.removeViewAt(i)
                card.addView(nb.root, i)
            }
            when (val vb = card.getChildAt(i).tag) {
                is HomeCallTrayBinding -> bindTray(vb, c)
                is HomeCallRowBinding -> bindRow(vb, c, rule = i > 0 && !(sec.calls[i - 1].missed && sec.calls[i - 1].name == null))
            }
        }
        while (card.childCount > sec.calls.size) card.removeViewAt(card.childCount - 1)
    }

    private fun meta(c: CallEntry): String {
        val parts = mutableListOf<String>()
        when (c.type) {
            CallType.Missed -> parts += getString(R.string.home_missed)
            CallType.Rejected -> parts += getString(R.string.home_declined)
            CallType.Blocked -> parts += getString(R.string.home_tab_blocked)
            else -> c.label?.takeIf { it.isNotBlank() }?.let(parts::add)
        }
        if (c.name == null) c.location?.takeIf { it.isNotBlank() }?.let(parts::add)
        if (!c.missed && c.duration > 0) parts += if (c.duration < 60) getString(R.string.home_sec, c.duration.toInt()) else getString(R.string.home_min, (c.duration / 60).toInt())
        return parts.joinToString(getString(R.string.home_meta_sep))
    }

    /** A row's second line. The day is in the section header above; the time comes first so a long line never cuts it. */
    private fun timeAndMeta(c: CallEntry): String {
        val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(c.date))
        return listOf(time, meta(c)).filter { it.isNotBlank() }.joinToString(getString(R.string.home_meta_sep))
    }

    private fun open(c: CallEntry) = vm.openNumber(
        c.number,
        { id -> Nav.open(home, "Home", R.id.detail, Nav.detail(id)) },
        { n -> Nav.open(home, "Home", R.id.lookup, Nav.lookup(n)) },
    )

    private fun bindRow(r: HomeCallRowBinding, c: CallEntry, rule: Boolean) {
        val ctx = requireContext()
        val red = ctx.col(R.color.danger)
        r.rowRule.isVisible = rule
        r.rowAvatar.bind(c.name ?: c.number, unknown = c.name == null)
        r.rowName.text = c.name ?: c.number
        r.rowName.setTextColor(if (c.missed) red else ctx.col(R.color.text))
        r.rowCount.isVisible = c.count > 1
        r.rowCount.text = " (${c.count})"
        // Design "HomeRecents": weight 500; grey on a normal row, the name's red at 75% on a missed one.
        r.rowCount.setTextColor(if (c.missed) androidx.core.graphics.ColorUtils.setAlphaComponent(red, 191) else ctx.col(R.color.text2))
        r.rowTypeIcon.setImageResource(if (c.outgoing) R.drawable.ic_call_out_w22 else R.drawable.ic_call_in_w22)
        r.rowTypeIcon.imageTintList = ColorStateList.valueOf(if (c.missed) red else ctx.col(R.color.text2))
        r.rowMeta.text = timeAndMeta(c)
        r.rowCall.contentDescription = getString(R.string.home_call_person, c.name ?: c.number)
        r.rowCall.setOnClickListener { Intents.call(ctx, c.number) }
        r.row.setOnClickListener { open(c) }
        r.row.setOnLongClickListener { confirmBlock(c.name, c.number); true }
        swipeAction(r.row, c)
    }

    /** The call row under a point of the list (rows live inside their day's card). */
    private fun callAt(x: Float, y: Float): Pair<View, CallEntry>? {
        val item = b.recList.findChildViewUnder(x, y) ?: return null
        val holder = b.recList.getChildViewHolder(item) as? VH ?: return null
        val card = (holder.vb as? HomeSectionBinding)?.secCard ?: return null
        val sec = adapter.currentList.getOrNull(holder.bindingAdapterPosition) as? Item.Section ?: return null
        val top = android.graphics.Rect().also { b.recList.offsetDescendantRectToMyCoords(card, it) }.top
        val i = (0 until card.childCount).firstOrNull { y - top >= card.getChildAt(it).top && y - top < card.getChildAt(it).bottom } ?: return null
        return sec.calls.getOrNull(i)?.let { card.getChildAt(i) to it }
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
        s.csAvatar.bind(c.name ?: c.number, unknown = c.name == null)
        s.csName.text = c.name ?: c.number
        s.csSub.text = listOfNotNull(c.number.takeIf { c.name != null }, meta(c).takeIf { it.isNotBlank() }, callTime(c.date)).joinToString(getString(R.string.home_meta_sep))
        class Quick(val icon: Int, val label: Int, val bg: Int, val fg: Int, val act: () -> Unit)
        val quick = listOf(
            Quick(R.drawable.ic_phone, R.string.home_menu_call, R.color.primary, R.color.white) { Intents.call(ctx, c.number) },
            Quick(R.drawable.ic_message, R.string.home_menu_message, R.color.raised, R.color.text) { Intents.sms(ctx, c.number) },
            Quick(R.drawable.ic_whatsapp, R.string.home_menu_whatsapp, R.color.av_green_bg, R.color.av_green_fg) { Intents.whatsapp(ctx, c.number) },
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
        s.csBlockText.setText(if (blocked) R.string.home_kp_unblock else R.string.home_block)
        s.csBlock.setOnClickListener(go { if (blocked) blocks.unblock(c.number) else confirmBlock(c.name, c.number) })
    }

    private fun bindTray(t: HomeCallTrayBinding, c: CallEntry) {
        val ctx = requireContext()
        t.trayNumber.text = c.number
        t.trayMeta.text = timeAndMeta(c)
        t.trayRow.setOnClickListener { open(c) }
        t.trayRow.setOnLongClickListener { confirmBlock(null, c.number); true }
        swipeAction(t.trayRow, c)
        with(t.trayCall) {
            root.tintPair(R.color.primary, R.color.white, tbIcon, tbText)
            tbIcon.setImageResource(R.drawable.ic_phone); tbText.setText(R.string.home_call_back)
            root.setOnClickListener { Intents.call(ctx, c.number) }
        }
        with(t.trayLookup) {
            root.tintPair(R.color.soft, R.color.on_soft, tbIcon, tbText)
            tbIcon.setImageResource(R.drawable.ic_search); tbText.setText(R.string.home_look_up)
            root.setOnClickListener { Nav.open(home, "Home", R.id.lookup, Nav.lookup(c.number)) }
        }
        with(t.trayBlock) {
            root.tintPair(R.color.danger_soft, R.color.on_danger_soft, tbIcon, tbText)
            tbIcon.setImageResource(R.drawable.ic_block); tbText.setText(R.string.home_block)
            root.setOnClickListener { confirmBlock(null, c.number) }
        }
    }

    private fun bindHero(h: HomeRecHeroBinding, it: Item.Hero) {
        h.heroProtected.isVisible = it.protected
        fun num(n: Int) = if (it.loaded) n.toString() else "–"
        h.statCalls.statNum.text = num(it.calls); h.statCalls.statLabel.setText(R.string.home_calls_today)
        h.statMissed.statNum.text = num(it.missed); h.statMissed.statLabel.setText(R.string.home_missed)
        h.statBlocked.statNum.text = num(it.blocked); h.statBlocked.statLabel.setText(R.string.home_tab_blocked)
        // 12 bars, one per 2 hours: 6–27 dp tall by calls, the current slot brighter.
        val d = resources.displayMetrics.density
        val max = it.slots.maxOrNull()?.coerceAtLeast(1) ?: 1
        val now = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) / 2
        if (h.heroBars.childCount == 0) repeat(12) { k ->
            h.heroBars.addView(
                BoxView(requireContext()).apply { box.setRadius(3 * d) },
                LinearLayout.LayoutParams(0, 0, 1f).apply { if (k > 0) marginStart = (5 * d).toInt() },
            )
        }
        it.slots.forEachIndexed { k, n ->
            val bar = h.heroBars.getChildAt(k) as BoxView
            bar.box.fill = requireContext().col(if (k == now) R.color.home_bar_now else R.color.home_bar)
            bar.updateLayoutParams { height = ((6 + 21f * n / max) * d).toInt() }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        b.root.removeCallbacks(showHint)
        hintAnim?.cancel()
        _b = null
    }

    private companion object { const val SWIPE_HINTS = 3 }

    private sealed class Item(val key: String) {
        data class Hero(val loaded: Boolean, val calls: Int, val missed: Int, val blocked: Int, val slots: List<Int>, val protected: Boolean) : Item("hero")
        data class Chips(val filter: CallFilter, val missed: Int) : Item("chips")
        data class Section(val label: String, val calls: List<CallEntry>, val first: Boolean, val head: Boolean = true) : Item((if (head) "s:" else "d:") + label)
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
        override fun getItemViewType(position: Int) = when (getItem(position)) {
            is Item.Hero -> 0
            is Item.Chips -> 1
            is Item.Section -> 2
            Item.Empty -> 3
            Item.Ad -> 4
            Item.Loading -> 5
        }

        override fun onCreateViewHolder(p: ViewGroup, type: Int): VH {
            val i = LayoutInflater.from(p.context)
            if (type == 4) return AdVH(adRow(p, viewLifecycleOwner, "HomeRecents", "mid2", 16, 10))
            return VH(
                when (type) {
                    0 -> HomeRecHeroBinding.inflate(i, p, false)
                    1 -> HomeRecChipsBinding.inflate(i, p, false)
                    2 -> HomeSectionBinding.inflate(i, p, false)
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
                is Item.Hero -> bindHero(h.vb as HomeRecHeroBinding, it)
                is Item.Chips -> chips((h.vb as HomeRecChipsBinding).chipRow, it.filter, it.missed, onBand = false)
                is Item.Section -> bindSection(h.vb as HomeSectionBinding, it)
                Item.Empty, Item.Ad, Item.Loading -> Unit
            }
        }
    }
}
