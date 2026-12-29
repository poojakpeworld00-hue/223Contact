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
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.common.photo
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import com.contacts.phone.sms.call.blocker.ui.widget.up
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Design "LookupResult" (arg number, already E.164 from Lookup); "Lookup · error" when the directory can't be reached;
 * "Offline" with no connection; "HiddenName" → RevealDialog / RevealLimit → "NameUnlocked" for a caller-ID name behind a reveal.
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
    private var unblur: ValueAnimator? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) = LkResultFragmentBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.root.applySystemBars()
        b.back.setOnClickListener { Nav.back(this) }
        b.errorBack.setOnClickListener { Nav.back(this) }
        b.goBack.setOnClickListener { Nav.back(this) }
        b.retry.setOnClickListener { vm.search() }
        b.details.back.setOnClickListener { Nav.back(this) }
        b.offline.offlineBack.setOnClickListener { Nav.back(this) }
        offline(b.offline, this) { vm.search() }
        // A new look at the number blurs its names again (not a return from Detail).
        if (!started) { started = true; arguments?.getString("number")?.let(LookupReveal::forget) }
        AdSlots.screenNative(viewLifecycleOwner, b.adNative, "Lookup", defaultType = "mid2")
        fact(b.factLocation, R.drawable.ic_map_pin, R.string.lk_location)
        fact(b.factCarrier, R.drawable.ic_signal, R.string.lk_carrier)
        fact(b.factLine, R.drawable.ic_phone, R.string.lk_line_type)
        fact(b.factContacts, R.drawable.ic_users, R.string.lk_in_contacts)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.state.collect { render(it) } }
        }
    }

    override fun onDestroyView() { super.onDestroyView(); _b = null }

    private fun fact(f: LkFactBinding, icon: Int, label: Int) { f.icon.setImageResource(icon); f.label.setText(label) }

    private fun render(s: LookupUiState) {
        val r = s.result
        val ctx = requireContext()
        val offline = !s.loading && !Ads.online(ctx)
        val error = !s.loading && !offline && (s.error || r == null)
        b.loading.isVisible = s.loading
        b.offline.root.isVisible = offline
        if (!offline) b.offline.still.isVisible = false
        b.error.isVisible = error
        val gated = r != null && LookupReveal.gated(ctx, r)
        b.content.isVisible = !s.loading && !error && !offline && !gated
        b.details.root.isVisible = !s.loading && !error && !offline && gated
        if (s.loading || error || offline || r == null) return
        if (kept !== r) {
            kept = r
            LookupStore.seen(ctx, r.raw)
            LookupStore.keep(ctx, r.raw, r.name, r.spam)
        }
        val shown = r.spamWarning(ctx.container.settings.callerId.warnSpam)
        if (gated) details(shown) else show(shown)
    }

    /** "HiddenName" (blurred name, Reveal this name, Free reveals) or, once revealed, "NameUnlocked" (Call / Save / Block). */
    private fun details(r: LookupResult) {
        val ctx = requireContext()
        val d = b.details
        fun col(id: Int) = ContextCompat.getColor(ctx, id)
        val name = r.remote?.name.orEmpty()
        val locked = LookupReveal.hidden(ctx, r)
        val wasLocked = d.lockDisc.isVisible
        d.lockDisc.isVisible = locked
        d.avatar.isVisible = !locked
        val (bg, fg) = Avatar.tint(ctx, name)
        d.avatar.painter()?.fill = bg
        d.avatar.setTextColor(fg)
        d.avatar.text = initials(name)
        // Design: blur(7px) until revealed, easing out over 450 ms; Android 11 and older can't blur a view, so they mask the letters.
        d.name.text = if (locked && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) LookupReveal.masked(name) else name
        d.name.contentDescription = if (locked) getString(R.string.lkx_hidden_name) else null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val px = 7 * resources.displayMetrics.density
            fun blur(v: Float) = d.name.setRenderEffect(if (v > 0f) RenderEffect.createBlurEffect(v, v, Shader.TileMode.DECAL) else null)
            unblur?.cancel()
            if (locked) blur(px)
            else if (wasLocked && ValueAnimator.areAnimatorsEnabled()) unblur = ValueAnimator.ofFloat(px, 0f).apply {
                duration = 450; interpolator = com.contacts.phone.sms.call.blocker.ui.widget.Ease.ease
                addUpdateListener { blur(it.animatedValue as Float) }
                start()
            } else blur(0f)
        }
        val notFound = !locked && name.isBlank()
        d.mainCard.isVisible = !notFound
        d.notFound.isVisible = notFound
        if (notFound) {
            d.notFoundNumber.text = r.info.formatted.ifBlank { pretty(r.raw) }
            com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "lookup_not_found_shown")
        }
        d.verified.isVisible = !locked
        d.number.text = r.info.formatted.ifBlank { pretty(r.raw) }
        val (chipBg, chipFg) = if (locked) R.color.amber_soft to R.color.on_amber else R.color.soft to R.color.on_soft
        d.stateChip.painter()?.fill = col(chipBg)
        d.stateChipIcon.setImageResource(if (locked) R.drawable.ic_lock_w22 else R.drawable.ic_check_w22)
        d.stateChipIcon.imageTintList = ColorStateList.valueOf(col(chipFg))
        d.stateChipText.setText(if (locked) R.string.lkx_hidden_name else R.string.lkx_name_unlocked)
        d.stateChipText.setTextColor(col(chipFg))
        val unknown = getString(R.string.info_unknown)
        val meta = listOf(r.location, r.carrier).filter { it.isNotBlank() && it != unknown }.joinToString(" · ")
        d.metaChip.isVisible = meta.isNotEmpty()
        d.metaText.text = meta
        d.reveal.isVisible = locked
        d.free.isVisible = locked
        d.actions.isVisible = !locked
        d.tryAnother.setOnClickListener { com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "lookup_try_another"); Nav.back(this) }
        val left = LookupReveal.left(ctx)
        d.leftChip.isVisible = left != null
        if (left != null) d.leftChip.text = getString(R.string.lkx_left_of, left, LookupReveal.limit(ctx))
        d.reveal.setOnClickListener { ask(r, listOf(name)) }
        d.watch.setOnClickListener { ask(r, listOf(name)) }
        d.call.setOnClickListener { Intents.call(ctx, r.raw) }
        d.save.setOnClickListener { Intents.save(ctx, r.raw) }
        val blocked = { ctx.container.blocks.isBlocked(r.raw) }
        d.blockText.setText(if (blocked()) R.string.lkx_unblock else R.string.lkx_block)
        d.block.setOnClickListener {
            if (blocked()) {
                ctx.container.blocks.unblock(r.raw)
                Toast.makeText(ctx, getString(R.string.lk_unblocked, name), Toast.LENGTH_SHORT).show()
                d.blockText.setText(R.string.lkx_block)
            } else BlockUi.confirmBlock(this, name, r.raw) { _b?.details?.blockText?.setText(R.string.lkx_unblock) }
        }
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

        val name = r.name
        val title = name ?: getString(if (r.spam) R.string.lk_likely_spam else R.string.lk_unknown)
        val (bg, fg) = Avatar.tint(ctx, title)
        b.avatar.painter()?.fill = bg
        b.avatar.photo(r.contact?.photo)
        b.avatar.setTextColor(fg)
        b.avatar.text = initials(name.orEmpty())
        b.name.text = title
        b.verified.isVisible = name != null && !r.spam
        b.number.text = r.info.formatted.ifBlank { pretty(r.raw) }
        val chip = when {
            r.contact != null -> Triple(R.drawable.ic_check_w22, R.string.lk_saved_contact, R.color.soft to R.color.on_soft)
            r.spam -> Triple(R.drawable.ic_alert_w22, R.string.lk_reported_spam, R.color.danger_soft to R.color.on_danger_soft)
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
        b.factCarrier.value.text = r.carrier.ifBlank { "—" }
        b.factLine.value.text = r.info.lineType.ifBlank { "—" }
        b.factContacts.value.setText(if (r.contact != null) R.string.lk_yes else R.string.lk_no)

        b.call.setOnClickListener { Intents.call(ctx, r.raw) }
        val saved = r.contact
        b.saveLabel.setText(if (saved != null) R.string.lk_open else R.string.lk_save)
        b.saveIcon.setImageResource(if (saved != null) R.drawable.ic_user else R.drawable.ic_user_plus)
        b.save.setOnClickListener { if (saved != null) Nav.open(this, "Lookup", R.id.detail, Nav.detail(saved.id)) else Intents.save(ctx, r.raw) }
        renderBlock(r, title)
        b.block.setOnClickListener { toggleBlock(r, title) }
        b.report.setOnClickListener { if (!ctx.container.blocks.isBlocked(r.raw)) toggleBlock(r, title) }
        b.share.setOnClickListener { Intents.shareText(ctx, if (name != null) "$name\n${b.number.text}" else b.number.text.toString()) }

        val aka = r.remote?.aka.orEmpty()
        val locked = aka.map { it.first }.filter { LookupReveal.hidden(ctx, r, it, other = true) }
        b.akaCard.isVisible = aka.isNotEmpty()
        b.akaReveal.isVisible = locked.isNotEmpty()
        b.akaReveal.setOnClickListener { ask(r, locked) }
        b.akaList.removeAllViews()
        aka.forEach { (n, count) ->
            val hidden = n in locked
            if (b.akaList.childCount > 0) b.akaList.addView(divider(ctx, 16))
            LkItemAkaBinding.inflate(layoutInflater, b.akaList, true).apply {
                // Design: blur(5px) until revealed; Android 11 and older can't blur a view, so they mask the letters.
                this.name.text = if (hidden && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) LookupReveal.masked(n) else n
                this.name.contentDescription = if (hidden) getString(R.string.lk_reveal_hidden) else null
                if (hidden && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val px = 5 * resources.displayMetrics.density
                    this.name.setRenderEffect(RenderEffect.createBlurEffect(px, px, Shader.TileMode.DECAL))
                }
                meta.text = resources.getQuantityString(R.plurals.lk_saved_by, count, count)
            }
        }
    }

    /**
     * Reference RevealState.ask: the daily limit first (RevealLimit), then RevealDialog → rewarded ad → [names] unlocked.
     * With no rewarded ad configured the names show straight away.
     */
    private fun ask(r: LookupResult, names: List<String>) {
        val ctx = requireContext()
        if (revealing || names.isEmpty()) return
        if (!LookupReveal.canReveal(ctx)) return limitDialog(this)
        if (!Rewarded.on(ctx)) return earned(r, names)
        revealDialog(this) {
            val a = activity ?: return@revealDialog
            revealing = true
            // Rewarded shows its own wait spinner; offline or no fill in "free" mode it answers EARNED, "wait" mode toasts.
            Rewarded.show(a, placement = "reveal") { res ->
                revealing = false
                if (res == Rewarded.Result.EARNED && _b != null) earned(r, names)
            }
        }
    }

    private fun earned(r: LookupResult, names: List<String>) {
        val ctx = requireContext()
        LookupReveal.reveal(ctx, r.raw, names)
        render(vm.state.value)
        val left = LookupReveal.left(ctx)
        b.toast.toastText.text = if (left != null) resources.getQuantityString(R.plurals.lkx_revealed_left, left, left) else getString(R.string.lkx_revealed)
        b.toast.root.isVisible = true
        b.toast.root.up()
        toastJob?.cancel()
        toastJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(2600)
            _b?.toast?.root?.animate()?.alpha(0f)?.setDuration(200)?.withEndAction { _b?.toast?.root?.isVisible = false }?.start()
        }
    }

    private fun renderBlock(r: LookupResult, title: String) {
        b.blockLabel.setText(if (requireContext().container.blocks.isBlocked(r.raw)) R.string.lk_unblock else R.string.lk_block)
    }

    private fun toggleBlock(r: LookupResult, title: String) {
        val blocks = requireContext().container.blocks
        if (blocks.isBlocked(r.raw)) {
            blocks.unblock(r.raw)
            Toast.makeText(requireContext(), getString(R.string.lk_unblocked, title), Toast.LENGTH_SHORT).show()
            renderBlock(r, title)
        } else BlockUi.confirmBlock(this, r.name, r.raw) {
            // BlockUi may already store it; block() is only called when it did not.
            if (!blocks.isBlocked(r.raw)) blocks.block(r.raw)
            if (_b != null) renderBlock(r, title)
        }
    }
}
