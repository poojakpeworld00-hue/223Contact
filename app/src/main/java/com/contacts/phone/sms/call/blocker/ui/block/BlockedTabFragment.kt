package com.contacts.phone.sms.call.blocker.ui.block

import android.animation.ValueAnimator
import android.app.role.RoleManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.Switch
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.BlkBarBinding
import com.contacts.phone.sms.call.blocker.databinding.BlkRowBinding
import com.contacts.phone.sms.call.blocker.databinding.BlkTabBinding
import com.contacts.phone.sms.call.blocker.databinding.BlkTileBinding
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.common.bidi
import com.contacts.phone.sms.call.blocker.ui.common.dateFormat
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * The Blocked tab inside Home (artboards Blocked / BlockedEmpty / BlockedOff), without the dock: Home draws it over the
 * 96dp bottom padding. Pads itself for the status and navigation bars, so Home's tab container must be edge to edge.
 * Off = Contacts isn't the call-screening app (CTA asks for the role); Empty = on, nothing blocked; else the list.
 */
class BlockedTabFragment : Fragment(R.layout.blk_tab) {
    private var b: BlkTabBinding? = null
    private val vm by appViewModel { BlockedViewModel(this, requireContext().applicationContext) }
    private val askRole = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { render(vm.state.value) }
    private var heroOn: Boolean? = null
    private var drawn: Pair<List<BlockedRow>, Boolean>? = null
    private val dp get() = resources.displayMetrics.density

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = BlkTabBinding.bind(view).also { b = it }
        heroOn = null
        drawn = null
        b.content.applySystemBars(top = true, bottom = true)
        AdSlots.screenNative(viewLifecycleOwner, b.blkAd, "Blocked")
        AdSlots.hideWithKeyboard(b.blkAd)
        b.settings.setOnClickListener { Nav.open(this, "HomeSettings", R.id.settings) }
        tile(b.tileRecents, R.drawable.ic_clock, R.string.blk_tile_recents, R.string.blk_tile_recents_sub) { BlockUi.pickRecent(this) }
        tile(b.tileContacts, R.drawable.ic_users, R.string.blk_tile_contacts, R.string.blk_tile_contacts_sub) { BlockUi.pickContact(this) }
        tile(b.tileNumber, R.drawable.ic_keypad_w3, R.string.blk_tile_number, R.string.blk_tile_number_sub) { BlockUi.enterNumber(this, series = false) }
        // shortcut: the design gives "Edit" no screen of its own; it opens the add sheet (rows already carry Unblock).
        b.edit.setOnClickListener { BlockUi.addToBlocked(this) }
        b.offCta.setOnClickListener { askForRole() }
        b.heroAuto.setOnClickListener { vm.setAutoSpam(!vm.state.value.autoSpam) }
        b.heroAuto.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Switch::class.java.name
                info.isCheckable = true
                info.isChecked = vm.state.value.autoSpam
            }
        }
        b.autoSwitch.onChange = { vm.setAutoSpam(it) }
        // .pulse / .pulseB: obPulse 2.4s ease-out infinite (B 1.2s later); scale .9→2, opacity .55→0.
        listOf(b.pulseA to 0L, b.pulseB to 1200L).forEach { (v, delay) ->
            v.kf(2400) { ease = Ease.easeOut; this.delay = delay; scale(0f to .9f, 1f to 2f); alpha(0f to .55f, 1f to 0f) }
            // CSS shows the un-animated circle during the delay (and with reduced motion).
            if (delay > 0 || !ValueAnimator.areAnimatorsEnabled()) { v.alpha = 1f; v.scaleX = 1f; v.scaleY = 1f }
        }
        // Day letters for the last 7 days, today last (the design's M T W T F S S ending on today's highlighted bar).
        val fmt = SimpleDateFormat("EEEEE", Locale.getDefault())
        bars().forEachIndexed { i, bar ->
            bar.day.text = fmt.format(Date(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, i - 6) }.timeInMillis))
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.state.collect { render(it) } }
        }
    }

    override fun onResume() {
        super.onResume()
        // The role is granted in a system dialog and the call log changes while away: re-read both.
        vm.refresh()
        render(vm.state.value)
    }

    // Home keeps tabs alive and only hides them, so coming back to the tab is a "resume" too.
    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && view != null) { vm.refresh(); render(vm.state.value) }
    }

    override fun onDestroyView() { b = null; super.onDestroyView() }

    private fun bars(): List<BlkBarBinding> = b!!.let { listOf(it.bar0, it.bar1, it.bar2, it.bar3, it.bar4, it.bar5, it.bar6) }

    private fun tile(t: BlkTileBinding, icon: Int, title: Int, sub: Int, go: () -> Unit) {
        t.icon.setImageResource(icon)
        t.title.setText(title)
        t.sub.setText(sub)
        t.root.setOnClickListener { go() }
    }

    private fun askForRole() {
        if (Build.VERSION.SDK_INT < 29) return
        val roles = requireContext().getSystemService(RoleManager::class.java) ?: return
        runCatching { askRole.launch(roles.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)) }
    }

    private fun render(s: BlockedState) {
        val b = b ?: return
        val ctx = requireContext()
        val on = CallBlocking.active(ctx)
        val has = s.rows.isNotEmpty()
        val empty = on && !has
        b.hero.isVisible = on && has
        b.off.isVisible = !on
        b.offCta.isVisible = CallBlocking.supported(ctx)
        b.empty.isVisible = empty
        b.body.updatePadding(top = ((if (empty) 22 else 14) * dp).toInt())
        b.body.gap = ((if (empty) 12 else 10) * dp).toInt()
        val tiles = on || !has
        b.addHead.isVisible = tiles
        b.tiles.isVisible = tiles
        b.listHead.isVisible = has
        b.listHead.updateLayoutParams<LinearLayout.LayoutParams> { topMargin = ((if (tiles) 12 else 2) * dp).toInt() }
        b.listTitle.text = if (on) getString(R.string.blk_list_section) else getString(R.string.blk_list_paused, s.rows.size)
        b.edit.isVisible = on
        b.listCard.isVisible = has
        b.listCard.alpha = if (on) 1f else .7f
        b.autoCard.isVisible = empty
        b.autoSwitch.setChecked(s.autoSpam, b.autoSwitch.isLaidOut)
        b.info.isVisible = !on && has
        if (on && has) hero(b, s)
        rows(b, s.rows, on)
    }

    private fun hero(b: BlkTabBinding, s: BlockedState) {
        val total = s.weekTotal
        b.weekCount.text = total.toString()
        b.weekUnit.text = resources.getQuantityString(R.plurals.blk_calls_stopped, total)
        b.heroCount.text = getString(R.string.blk_n_blocked, s.rows.size)
        val week = s.week ?: List(7) { 0 }
        val max = week.maxOrNull()?.coerceAtLeast(1) ?: 1
        bars().forEachIndexed { i, bar ->
            bar.fill.updateLayoutParams { height = ((6 + 24f * week[i] / max) * dp).toInt() }
            bar.fill.painter()?.fill = ContextCompat.getColor(requireContext(), if (i == 6) R.color.blk_bar_today else R.color.blk_bar)
        }
        // The hero's own 46×28 switch: white track + azure knob on the right when on.
        if (heroOn == s.autoSpam) return
        val animate = heroOn != null && ValueAnimator.areAnimatorsEnabled()
        heroOn = s.autoSpam
        val x = (if (s.autoSpam) 18 * dp else 0f) * if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1
        val ctx = requireContext()
        b.heroTrack.painter()?.fill = ContextCompat.getColor(ctx, if (s.autoSpam) R.color.white else R.color.blk_bar)
        b.heroKnob.painter()?.fill = ContextCompat.getColor(ctx, if (s.autoSpam) R.color.azure else R.color.white)
        if (animate) b.heroKnob.animate().translationX(x).setDuration(180).setInterpolator(Ease.out).start() else b.heroKnob.translationX = x
    }

    private fun rows(b: BlkTabBinding, rows: List<BlockedRow>, on: Boolean) {
        if (drawn == rows to on) return
        drawn = rows to on
        val card = b.listCard
        card.removeAllViews()
        val inf = LayoutInflater.from(card.context)
        val since = dateFormat("dMMM")
        rows.forEachIndexed { i, r ->
            if (i > 0) card.addView(View(card.context).apply { setBackgroundColor(ContextCompat.getColor(context, R.color.line)) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp.toInt().coerceAtLeast(1)).apply { marginStart = (68 * dp).toInt() })
            val row = BlkRowBinding.inflate(inf, card, false)
            val title = when { r.series -> getString(R.string.blk_series_title, r.key); else -> r.name ?: r.key }
            row.title.text = title
            val kind = getString(when { r.series -> R.string.blk_kind_series; r.name != null -> R.string.blk_kind_contact; else -> R.string.blk_kind_number })
            val tail = when {
                !on -> getString(R.string.blk_will_ring)
                r.stopped > 0 -> resources.getQuantityString(R.plurals.blk_attempts, r.stopped, r.stopped)
                else -> getString(R.string.blk_since, since.format(Date(r.at)))
            }
            row.sub.text = getString(R.string.blk_sub, kind, tail)
            row.unblock.isVisible = on
            row.paused.isVisible = !on
            if (!on) {
                row.disc.painter()?.fill = ContextCompat.getColor(card.context, R.color.raised)
                row.discIcon.imageTintList = ContextCompat.getColorStateList(card.context, R.color.text)
            }
            row.unblock.contentDescription = "${getString(R.string.blk_unblock)} $title"
            row.unblock.setOnClickListener {
                vm.unblock(r)
                BlockUi.toast(this, getString(R.string.blk_toast_unblocked, bidi(title)))
            }
            card.addView(row.root)
        }
    }
}
