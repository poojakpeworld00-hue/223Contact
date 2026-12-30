package com.contacts.phone.sms.call.blocker.ui.lookup

import android.content.res.ColorStateList
import android.animation.ValueAnimator
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.ads.Rewarded
import com.contacts.phone.sms.call.blocker.databinding.LkFactBinding
import com.contacts.phone.sms.call.blocker.databinding.LkItemAkaBinding
import com.contacts.phone.sms.call.blocker.databinding.LkResultFragmentBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.model.LookupResult
import com.contacts.phone.sms.call.blocker.domain.model.spamWarning
import com.contacts.phone.sms.call.blocker.ui.block.BlockUi
import com.contacts.phone.sms.call.blocker.ui.common.Avatar
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.common.bidi
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.common.photo
import com.contacts.phone.sms.call.blocker.ui.common.shrinkToFit
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.Box
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import com.contacts.phone.sms.call.blocker.ui.widget.up
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf
import androidx.core.graphics.ColorUtils
import android.os.SystemClock
import android.widget.TextView
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Design "LookupResult" (arg number, already E.164 from Lookup), after the radar; "Lookup · error" when the directory can't be
 * reached; "Offline" with no connection. The caller-ID name, the full details and each "Also known as" name are hidden on it, each
 * behind its own RevealDialog / RevealLimit and rewarded ad.
 */
class LookupResultFragment : Fragment() {
    private var _b: LkResultFragmentBinding? = null
    private val b get() = _b!!
    // The handle carries "number", so the ViewModel starts the lookup itself.
    private val vm by appViewModel { LookupViewModel(it, lookupNumber) }
    private var kept: LookupResult? = null
    private var started = false
    private var revealing = false
    private var toastJob: Job? = null
    private var radar: List<ValueAnimator> = emptyList()
    private var radarAt = 0L
    /** The page comes up piece by piece after the radar. */
    private var enter = false
    /** What the ad just paid for: its lock opens on the next render. */
    private var opened: List<String> = emptyList()

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) = LkResultFragmentBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.root.applySystemBars()
        b.back.setOnClickListener { Nav.back(this) }
        b.errorBack.setOnClickListener { Nav.back(this) }
        b.goBack.setOnClickListener { Nav.back(this) }
        b.retry.setOnClickListener { vm.search() }
        b.loading.loadingBack.setOnClickListener { Nav.back(this) }
        b.offline.offlineBack.setOnClickListener { Nav.back(this) }
        offline(b.offline, this) { vm.search() }
        // A new look at the number blurs its names again (not a return from Detail).
        if (!started) { started = true; LookupReveal.forget() }
        AdSlots.screenNative(viewLifecycleOwner, b.adNative, "LookupResult", defaultType = "mid2")
        AdSlots.screenBottom(viewLifecycleOwner, b.adBottom, "LookupResult")
        fact(b.factLocation, R.drawable.ic_map_pin, R.string.lk_location)
        fact(b.factCarrier, R.drawable.ic_signal, R.string.lk_carrier)
        fact(b.factLine, R.drawable.ic_phone, R.string.lk_line_type)
        fact(b.factContacts, R.drawable.ic_users, R.string.lk_in_contacts)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.state.collectLatest { s ->
                    if (s.loading) { if (radarAt == 0L) startRadar() } else if (radarAt != 0L) finishRadar()
                    render(s)
                }
            }
        }
    }

    override fun onDestroyView() { super.onDestroyView(); radar = emptyList(); radarAt = 0L; _b = null }

    private fun startRadar() {
        radarAt = SystemClock.uptimeMillis()
        listOf(b.callLabel, b.saveLabel, b.blockLabel).forEach { it.shrinkToFit() }
        b.loading.loadingNumber.text = pretty(arguments?.getString("number").orEmpty())
        radar = radar(b.loading)
    }

    /** A quick answer still lets the radar be seen for a moment; the last step ticks when the answer is really here. */
    private suspend fun finishRadar() {
        if (ValueAnimator.areAnimatorsEnabled()) {
            delay((radarAt + RADAR_MS - SystemClock.uptimeMillis()).coerceAtLeast(0))
            tick(b.loading.tick3)
            delay(300)
        }
        radar.forEach { it.cancel() }
        radarAt = 0L
        enter = true
    }

    private fun fact(f: LkFactBinding, icon: Int, label: Int) { f.icon.setImageResource(icon); f.label.setText(label) }

    private fun render(s: LookupUiState) {
        val r = s.result
        val ctx = requireContext()
        val offline = !s.loading && !Ads.online(ctx)
        val error = !s.loading && !offline && (s.error || r == null)
        b.loading.root.isVisible = s.loading
        b.offline.root.isVisible = offline
        if (!offline) b.offline.still.isVisible = false
        b.error.isVisible = error
        b.content.isVisible = !s.loading && !error && !offline
        if (error || offline) com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "lookup_failed", "reason" to if (offline) "offline" else "error")
        if (s.loading || error || offline || r == null) return
        if (kept !== r) {
            kept = r
            LookupStore.seen(ctx, r.raw)
            com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "lookup_result", "found" to (r.remote?.name != null), "spam" to r.spam, "saved" to (r.contact != null))
        }
        LookupStore.keep(ctx, r.raw, r.contact?.name, r.spam)
        show(r.spamWarning(ctx.container.settings.callerId.warnSpam))
        if (enter) { enter = false; enterResult() }
    }

    /** Design "Lookup animation 2": the verdict, its shield and bar, then card after card. */
    private fun enterResult() {
        (listOf(b.hero) + listOf(b.mainCard, b.fullCard, b.adNative, b.akaCard).filter { it.isVisible }).forEachIndexed { i, v -> v.up(i * 90L, 28f) }
        b.verdictIcon.kf(620) { repeat = false; ease = Ease.pop; scale(0f to 0f, .35f to 0f, 1f to 1f); rot(0f to -30f, .35f to -30f, 1f to 0f) }
        b.risk.pivotX = 0f
        b.risk.kf(900) { repeat = false; ease = Ease.out; sx(0f to 0f, .35f to 0f, 1f to 1f) }
    }

    /**
     * Shows [value], or while [hidden] only that there is something: a blur, or masked letters where a view can't be blurred
     * (Android 11 and older). [clear] = it was just paid for, so the blur eases away.
     */
    private fun TextView.secret(value: String, hidden: Boolean, clear: Boolean, blurDp: Float, hiddenLabel: Int) {
        text = if (hidden && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) LookupReveal.masked(value) else value
        contentDescription = if (hidden) getString(hiddenLabel) else null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val px = blurDp * resources.displayMetrics.density
        fun blur(v: Float) = setRenderEffect(if (v > .1f) RenderEffect.createBlurEffect(v, v, Shader.TileMode.DECAL) else null)
        if (clear) kf(900) { repeat = false; custom(0f to px, .5f to px, 1f to 0f) { blur(it) } } else blur(if (hidden) px else 0f)
    }

    private fun show(r: LookupResult) {
        val ctx = requireContext()
        fun col(id: Int) = ContextCompat.getColor(ctx, id)
        // Hero: safe (brand blue, 12% risk) or spam (red, 88%).
        b.hero.painter()?.gradient = getString(if (r.spam) R.string.lk_grad_spam else R.string.grad_brand)
        b.verdictIcon.setImageResource(if (r.spam) R.drawable.ic_alert else R.drawable.ic_shield_check)
        b.verdictEyebrow.setText(if (r.spam) R.string.lk_spam_caps else R.string.lk_safe_caps)
        b.verdictTitle.setText(if (r.spam) R.string.lk_reported_spam else R.string.lk_not_spam)
        (b.risk.layoutParams as LinearLayout.LayoutParams).weight = if (r.spam) 88f else 12f
        b.risk.requestLayout()

        val hidden = LookupReveal.hidden(ctx, r)
        val name = r.name.takeUnless { hidden }
        val title = name ?: getString(if (r.spam) R.string.lk_likely_spam else R.string.lk_unknown)
        val clear = r.remote?.name.orEmpty() in opened
        val (bg, fg) = Avatar.tint(ctx, title)
        b.avatar.painter()?.fill = if (hidden) col(R.color.raised) else bg
        b.avatar.photo(r.contact?.photo)
        b.avatar.setTextColor(fg)
        b.avatar.text = if (hidden) "" else initials(name.orEmpty())
        b.nameLock.isVisible = hidden || clear
        if (clear) b.nameLock.kf(900) { repeat = false; rot(0f to 0f, .1f to -16f, .2f to 14f, .3f to -10f, .4f to 0f); scale(0f to 1f, .4f to 1.15f, .55f to 0f); alpha(.4f to 1f, .55f to 0f) }
        b.name.secret(if (hidden) r.remote?.name.orEmpty() else title, hidden, clear, 7f, R.string.lkx_hidden_name)
        b.verified.isVisible = name != null && !r.spam
        b.nameReveal.isVisible = hidden
        listOf(b.nameReveal, b.name).forEach { v -> v.setOnClickListener { ask(r, r.remote?.name.orEmpty()) } }
        b.name.isClickable = hidden
        b.number.text = r.info.formatted.ifBlank { pretty(r.raw) }
        val chip = when {
            r.contact != null -> Triple(R.drawable.ic_check_w22, R.string.lk_saved_contact, R.color.soft to R.color.on_soft)
            r.spam -> Triple(R.drawable.ic_alert_w22, R.string.lk_reported_spam, R.color.danger_soft to R.color.on_danger_soft)
            hidden -> Triple(R.drawable.ic_lock_w22, R.string.lkx_hidden_name, R.color.amber_soft to R.color.on_amber)
            name != null -> Triple(R.drawable.ic_shield_check_w22, R.string.lk_identified, R.color.soft to R.color.on_soft)
            else -> null
        }
        b.chip.isVisible = chip != null
        if (chip != null) {
            b.chipIcon.setImageResource(chip.first)
            b.chipIcon.imageTintList = ColorStateList.valueOf(col(chip.third.second))
            b.chipText.setText(chip.second)
            b.chipText.setTextColor(col(chip.third.second))
            b.chip.painter()?.fill = col(chip.third.first)
        }

        val facts = numberFacts(r.raw)
        b.factLocation.value.text = r.location.takeUnless { it.isBlank() || it == getString(R.string.info_unknown) } ?: facts.country
        b.factContacts.value.setText(if (r.contact != null) R.string.lk_yes else R.string.lk_no)
        b.factsMore.isVisible = r.contact != null
        b.factCarrier.value.text = r.carrier.ifBlank { "—" }
        b.factLine.value.text = r.info.lineType.ifBlank { "—" }
        full(r, facts)

        b.call.setOnClickListener { Intents.call(ctx, r.raw) }
        val saved = r.contact
        b.saveLabel.setText(if (saved != null) R.string.lk_open else R.string.lk_save)
        b.saveIcon.setImageResource(if (saved != null) R.drawable.ic_user else R.drawable.ic_user_plus)
        b.save.setOnClickListener { if (saved != null) Nav.open(this, "Lookup", R.id.detail, Nav.detail(saved.id)) else Intents.save(ctx, r.raw) }
        renderBlock(r, title)
        b.block.setOnClickListener { toggleBlock(r, title) }
        b.report.setOnClickListener { if (!ctx.container.blocks.isBlocked(r.raw)) toggleBlock(r, title) }
        b.share.setOnClickListener { Intents.shareText(ctx, if (name != null) "$name\n${b.number.text}" else b.number.text.toString()) }

        // The name at the top has its own reveal, so the list holds the other ones.
        val aka = r.remote?.aka.orEmpty().filter { r.contact != null || !it.first.equals(r.remote?.name, ignoreCase = true) }
        val locked = aka.map { it.first }.filter { LookupReveal.hidden(ctx, r, it, other = true) }
        b.akaCard.isVisible = aka.isNotEmpty()
        b.akaLeft.text = if (locked.isEmpty()) getString(R.string.lk_aka_all) else getString(R.string.lk_aka_hidden, locked.size)
        b.akaList.removeAllViews()
        aka.forEachIndexed { i, (n, count) ->
            val shut = n in locked
            val open = n in opened
            if (i > 0) b.akaList.addView(divider(ctx, 54))
            LkItemAkaBinding.inflate(layoutInflater, b.akaList, true).apply {
                this.name.secret(n, shut, open, 5f, R.string.lk_reveal_hidden)
                meta.text = resources.getQuantityString(R.plurals.lk_saved_by, count, count)
                lock.isVisible = shut || open
                tick.isVisible = !shut
                reveal.isVisible = shut
                if (shut) {
                    lock.kf(4800) { delay = i * 500L; rot(0f to 0f, .72f to 0f, .76f to -14f, .8f to 12f, .84f to -8f, .88f to 5f, .92f to 0f) }
                    reveal.setOnClickListener { ask(r, n, other = true) }
                    root.setOnClickListener { ask(r, n, other = true) }
                }
                if (open) {
                    lock.kf(900) { repeat = false; rot(0f to 0f, .1f to -16f, .2f to 14f, .3f to -10f, .4f to 0f); scale(0f to 1f, .4f to 1.15f, .55f to 0f); alpha(.4f to 1f, .55f to 0f) }
                    tick.kf(900) { repeat = false; ease = Ease.pop2; scale(0f to 0f, .5f to 0f, .8f to 1f) }
                    val soft = ContextCompat.getColor(ctx, R.color.soft)
                    root.kf(1500) { repeat = false; custom(0f to 0f, .35f to 1f, 1f to 0f) { root.setBackgroundColor(ColorUtils.setAlphaComponent(soft, (it * 255).toInt())) } }
                }
            }
        }
    }

    /** "Full details" of a number that isn't a saved contact: only the rows we have something for, behind one reveal. */
    private fun full(r: LookupResult, facts: NumberFacts) {
        val ctx = requireContext()
        val rows = listOf(
            Triple(R.drawable.ic_signal, R.string.lk_carrier, r.carrier),
            Triple(R.drawable.ic_phone, R.string.lk_line_type, r.info.lineType),
            Triple(R.drawable.ic_map_pin, R.string.lk_country, facts.country),
            Triple(R.drawable.ic_clock, R.string.lk_local_time, facts.localTime),
        ).filter { it.third.isNotBlank() && it.third != "—" && it.third != getString(R.string.info_unknown) }
        b.fullCard.isVisible = r.contact == null && rows.isNotEmpty()
        if (!b.fullCard.isVisible) return
        val hidden = LookupReveal.fullHidden(ctx, r)
        val (bg, fg) = if (hidden) R.color.amber_soft to R.color.on_amber else R.color.soft to R.color.on_soft
        b.fullChip.painter()?.fill = ContextCompat.getColor(ctx, bg)
        b.fullChipIcon.setImageResource(if (hidden) R.drawable.ic_lock_w22 else R.drawable.ic_check_w22)
        b.fullChipIcon.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, fg))
        b.fullChipText.setText(if (hidden) R.string.lk_full_locked else R.string.lk_full_unlocked)
        b.fullChipText.setTextColor(ContextCompat.getColor(ctx, fg))
        b.fullList.removeAllViews()
        rows.chunked(2).forEach { pair ->
            val line = Box(ctx).apply { gap = (8 * resources.displayMetrics.density).toInt() }
            b.fullList.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            pair.forEach { (icon, label, value) ->
                LkFactBinding.inflate(layoutInflater, line, true).apply {
                    fact(this, icon, label)
                    this.value.secret(value, hidden, LookupReveal.FULL in opened, 5f, R.string.lk_full_locked)
                }
            }
        }
        b.fullLocked.isVisible = hidden
        b.fullShow.setOnClickListener { ask(r, LookupReveal.FULL) }
    }

    /**
     * Reference RevealState.ask: the daily limit first (RevealLimit), then RevealDialog → rewarded ad → [name] unlocked,
     * where [name] may be [LookupReveal.FULL]. Only a watched ad reveals: with no ad to show, it stays hidden.
     */
    private fun ask(r: LookupResult, name: String, other: Boolean = false) {
        val ctx = requireContext()
        if (revealing) return
        if (!LookupReveal.canReveal(ctx)) return limitDialog(this)
        val unit = LookupReveal.unit(ctx, name, other)
        Rewarded.preload(ctx, unit)
        revealDialog(this, full = name == LookupReveal.FULL, other = other) {
            val a = activity ?: return@revealDialog
            revealing = true
            // Rewarded shows its own wait spinner.
            Rewarded.show(a, unit, "reveal", adOnly = true) { res ->
                revealing = false
                if (res == Rewarded.Result.UNAVAILABLE) Toast.makeText(a, R.string.lk_reveal_no_ad, Toast.LENGTH_SHORT).show()
                if (res == Rewarded.Result.EARNED && _b != null) earned(r, name)
            }
        }
    }

    private fun earned(r: LookupResult, name: String) {
        val ctx = requireContext()
        val full = name == LookupReveal.FULL
        LookupReveal.reveal(ctx, r.raw, name)
        opened = listOf(name)
        render(vm.state.value)
        opened = emptyList()
        val left = LookupReveal.left(ctx)
        b.toast.toastText.text = if (left != null) resources.getQuantityString(if (full) R.plurals.lkx_full_left else R.plurals.lkx_revealed_left, left, left)
            else getString(if (full) R.string.lkx_full_done else R.string.lkx_revealed)
        b.toast.root.isVisible = true
        b.toast.root.up()
        toastJob?.cancel()
        toastJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(2600)
            _b?.toast?.root?.animate()?.alpha(0f)?.setDuration(200)?.withEndAction { _b?.toast?.root?.isVisible = false }?.start()
        }
    }

    private fun renderBlock(r: LookupResult, title: String) {
        val blocked = requireContext().container.blocks.isBlocked(r.raw)
        b.blockLabel.setText(if (blocked) R.string.lk_unblock else R.string.lk_block)
        BlockUi.paint(blocked, b.blockIcon, b.blockLabel, b.block)
    }

    private fun toggleBlock(r: LookupResult, title: String) {
        val blocks = requireContext().container.blocks
        if (blocks.isBlocked(r.raw)) {
            blocks.unblock(r.raw)
            Toast.makeText(requireContext(), getString(R.string.lk_unblocked, bidi(title)), Toast.LENGTH_SHORT).show()
            renderBlock(r, title)
        } else BlockUi.confirmBlock(this, r.name.takeUnless { LookupReveal.hidden(requireContext(), r) }, r.raw) {
            // BlockUi may already store it; block() is only called when it did not.
            if (!blocks.isBlocked(r.raw)) blocks.block(r.raw)
            if (_b != null) renderBlock(r, title)
        }
    }

    private companion object { const val RADAR_MS = 1200L }
}
