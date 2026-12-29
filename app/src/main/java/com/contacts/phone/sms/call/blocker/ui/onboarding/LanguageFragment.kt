package com.contacts.phone.sms.call.blocker.ui.onboarding

import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.animation.doOnEnd
import androidx.core.content.ContextCompat
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import androidx.core.os.LocaleListCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.databinding.OnbFragmentLanguageBinding
import com.contacts.phone.sms.call.blocker.databinding.OnbItemLanguageBinding
import com.contacts.phone.sms.call.blocker.domain.model.LANGUAGES
import com.contacts.phone.sms.call.blocker.domain.model.Lang
import com.contacts.phone.sms.call.blocker.ui.common.PermAsker
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.BoxImage
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import com.contacts.phone.sms.call.blocker.ui.widget.up
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Language picker (design "Language"): first-run step when `onboarding`, else opened from Settings. */
class LanguageFragment : Fragment(R.layout.onb_fragment_language) {
    private val vm by appViewModel { LanguageViewModel(it, settings) }
    private val perm = PermAsker(this)

    override fun onViewCreated(view: View, s: Bundle?) {
        val b = OnbFragmentLanguageBinding.bind(view)
        b.root.applySystemBars()
        OnbAnim.loops(b.header)
        val adapter = LangAdapter { vm.pick(it.code) }
        b.list.adapter = adapter
        b.list.itemAnimator = null // a pick rebinds the row in place
        adapter.submitList(LANGUAGES)
        val onboarding = vm.state.value.onboarding
        if (onboarding) {
            AdSlots.onboardingPreload(requireContext(), "language")
            AdSlots.onboardingSlot(viewLifecycleOwner, b.adTop, "language", "top_slot")
            AdSlots.onboardingSlot(viewLifecycleOwner, b.adBottom, "language", "bottom_slot")
        } else AdSlots.screenNative(viewLifecycleOwner, b.adBottom, "Language")
        b.cont.setOnClickListener {
            val go = {
                val tag = vm.confirm()
                if (onboarding) Nav.firstRunNext(this, R.id.language) else Nav.back(this)
                // Pins the app to the picked language even when it matches the default (else dates follow the phone's language). Recreates the activity in the new locale; the back stack (next step or Settings) is restored.
                if (AppCompatDelegate.getApplicationLocales().toLanguageTags() != tag) AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
            }
            // First run: the `language` permission step (RC perm_placement), then the step's ad, then the next step.
            if (onboarding) perm.step(Perms.LANGUAGE) { if (view != null) Ads.flow(requireActivity(), AdSlots.onboardingContinue(requireContext(), "language"), "language", "onboarding") { if (view != null) go() } } else go()
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.state.collectLatest { st ->
                    adapter.picked = st.picked
                    b.contText.text = if (st.current.code == "en") getString(R.string.onb_continue) else st.current.cta
                    b.title.animate().cancel()
                    b.title.alpha = 1f; b.title.translationY = 0f
                    b.title.text = titleOf(st.current)
                    b.title.contentDescription = titleOf(st.current) // TalkBack reads one steady title
                    if (st.taps == 0 && ValueAnimator.areAnimatorsEnabled()) cycleTitle(b.title, st.current)
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.state.map { it.picked to it.taps }.distinctUntilChanged().collectLatest { landFlag(b, it) }
            }
        }
    }

    /** The flag of the [pick]ed language (code to tap count) hops from its row into the Continue button, which bounces as it lands. Cancelling (a newer pick) drops the flight. */
    private suspend fun landFlag(b: OnbFragmentLanguageBinding, pick: Pair<String, Int>) {
        if (b.contFlag.tag == pick) return // back from another screen: already seated
        if (pick.second == 0) delay(700) // first one: let the page settle
        val row = b.list.layoutManager?.findViewByPosition(LANGUAGES.indexOfFirst { it.code == pick.first }) ?: return
        val from = OnbItemLanguageBinding.bind(row).flag
        if (from.width == 0) return
        // Not drawToBitmap(): it refuses a recycled row, whose children never count as laid out again.
        val copy = createBitmap(from.width, from.height).applyCanvas { from.draw(this) }
        val flag = RoundedBitmapDrawableFactory.create(resources, copy).apply { isCircular = true }
        if (ValueAnimator.areAnimatorsEnabled()) fly(b, from, flag)
        b.contFlag.setImageDrawable(flag)
        b.contFlag.isVisible = true
        b.contFlag.tag = pick
        b.cont.kf(450) { repeat = false; ease = Ease.easeInOut; scale(0f to 1f, .4f to 1.07f, 1f to 1f) }
    }

    /** Flies a copy of the row's flag above the page; the target is read every frame, as the button resizes with its label. */
    private suspend fun fly(b: OnbFragmentLanguageBinding, from: View, flag: Drawable) {
        val pad = b.contFlag.paddingLeft
        val copy = BoxImage(requireContext()).apply { box.fill = Color.WHITE; box.oval = true; setPadding(pad, pad, pad, pad); setImageDrawable(flag) }
        copy.layout(0, 0, from.width, from.height)
        val start = Rect(0, 0, from.width, from.height).also { b.root.offsetDescendantRectToMyCoords(from, it) }
        val end = Rect()
        b.root.overlay.add(copy)
        try {
            suspendCancellableCoroutine { done ->
                val a = ValueAnimator.ofFloat(0f, 1f).setDuration(750)
                a.interpolator = Ease.easeInOut
                a.addUpdateListener {
                    val u = it.animatedValue as Float; val w = 1 - u
                    end.set(0, 0, b.contFlag.width, b.contFlag.height)
                    b.root.offsetDescendantRectToMyCoords(b.contFlag, end)
                    // A curve that rises first, then drops into the button; the flag swells mid-air and shrinks to fit.
                    val midX = start.exactCenterX() + (end.exactCenterX() - start.exactCenterX()) * .4f
                    val midY = end.exactCenterY() - 24 * resources.displayMetrics.density
                    copy.translationX = w * w * start.exactCenterX() + 2 * w * u * midX + u * u * end.exactCenterX() - copy.width / 2f
                    copy.translationY = w * w * start.exactCenterY() + 2 * w * u * midY + u * u * end.exactCenterY() - copy.height / 2f
                    val s = w + u * end.width() / copy.width + 1.6f * w * u
                    copy.scaleX = s; copy.scaleY = s
                }
                a.doOnEnd { if (done.isActive) done.resume(Unit) }
                done.invokeOnCancellation { a.cancel() }
                a.start()
            }
        } finally { b.root.overlay.remove(copy) }
    }

    private fun titleOf(l: Lang) = if (l.code == "en") getString(R.string.onb_lang_title) else l.title

    /** "Language → भाषा → Idioma → Langue", one every 2 s from [first], until cancelled by a pick. */
    private suspend fun cycleTitle(v: TextView, first: Lang) {
        val titles = (listOf(first) + TITLE_LANGS.mapNotNull { c -> LANGUAGES.find { it.code == c } }).map(::titleOf).distinct()
        // Scripts differ in line height: reserve the tallest, so the ad and the list below never jump.
        v.minHeight = titles.maxOf { v.text = it; v.measure(0, 0); v.measuredHeight }
        v.text = titles[0]
        var i = 0
        while (true) {
            delay(1800)
            v.animate().alpha(0f).translationY(-8 * resources.displayMetrics.density).setStartDelay(0).setDuration(200).start()
            delay(200)
            i = (i + 1) % titles.size
            v.text = titles[i]
            v.up(dy = 8f, ms = 300)
        }
    }

    private companion object { val TITLE_LANGS = listOf("en", "hi", "es", "fr") }
}

private class LangAdapter(val onPick: (Lang) -> Unit) : ListAdapter<Lang, LangAdapter.VH>(Diff) {
    var picked: String = ""
        set(v) { if (field != v) { val old = field; field = v; notify(old); notify(v) } }

    private fun notify(code: String) = currentList.indexOfFirst { it.code == code }.takeIf { it >= 0 }?.let { notifyItemChanged(it) }

    class VH(val b: OnbItemLanguageBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(p: ViewGroup, t: Int) = VH(OnbItemLanguageBinding.inflate(LayoutInflater.from(p.context), p, false))

    override fun onBindViewHolder(h: VH, i: Int) {
        val l = getItem(i); val b = h.b; val c = b.root.context
        val on = l.code == picked
        fun col(id: Int) = ContextCompat.getColor(c, id)
        b.name.text = l.native
        b.sub.text = l.english
        b.name.setTextAppearance(if (on) R.style.T_I700 else R.style.T_I600)
        b.name.textSize = 16f
        b.name.setTextColor(col(if (on) R.color.on_soft else R.color.text))
        b.sub.setTextColor(col(if (on) R.color.on_soft else R.color.text2))
        b.row.painter()?.fill = if (on) col(R.color.soft) else 0
        b.radio.painter()?.stroke = col(if (on) R.color.primary else R.color.text3)
        b.radioDot.visibility = if (on) View.VISIBLE else View.GONE
        // The design draws the UK and India flags; other countries use the emoji flag.
        val img = when { l.code == "en" -> R.drawable.onb_flag_gb; l.country == "in" -> R.drawable.onb_flag_in; else -> 0 }
        b.flagImg.setImageResource(img)
        b.flagImg.visibility = if (img != 0) View.VISIBLE else View.GONE
        b.flagEmoji.visibility = if (img == 0) View.VISIBLE else View.GONE
        b.flagEmoji.text = if (img == 0) l.flag else ""
        b.divider.visibility = if (i == itemCount - 1) View.GONE else View.VISIBLE
        b.row.contentDescription = "${l.native}, ${l.english}"
        b.row.setOnClickListener { onPick(l) }
    }

    object Diff : DiffUtil.ItemCallback<Lang>() {
        override fun areItemsTheSame(a: Lang, b: Lang) = a.code == b.code
        override fun areContentsTheSame(a: Lang, b: Lang) = a == b
    }
}
