package com.contacts.phone.sms.call.blocker.ui.settings

import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdFree
import com.contacts.phone.sms.call.blocker.ads.Rewarded
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.databinding.SetFragmentAdFreeBinding
import com.contacts.phone.sms.call.blocker.databinding.SetOptionBinding
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ad-free time (reference AdFreeScreen): the picked RC tier's ring, the status, and Watch a video (rewarded). */
class AdFreeFragment : Fragment() {
    private var _b: SetFragmentAdFreeBinding? = null
    private val b get() = _b!!
    private var picked = 0
    private val ring = Ring()
    private var ringAnim: ValueAnimator? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) = SetFragmentAdFreeBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, s: Bundle?) {
        b.scroll.applySystemBars()
        Nav.backAd(this, "AdFree", b.top.back)
        Ads.whenReadyOnce { context?.let { if (Ads.preloadOn(it)) Rewarded.preload(it) } }
        b.top.titles(R.string.set_ad_eyebrow, R.string.set_ad_title)
        b.ring.background = ring
        b.watch.setOnClickListener {
            val tier = AdFree.tiers(requireContext()).getOrNull(picked) ?: return@setOnClickListener
            AdFree.watch(requireActivity(), tier) { if (_b != null) render() }
        }
        // Refreshes the remaining time twice a minute.
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { render(); delay(30_000) } }
        }
    }

    override fun onDestroyView() { ringAnim?.cancel(); super.onDestroyView(); _b = null }

    private fun render() {
        val c = requireContext()
        val tiers = AdFree.tiers(c)
        val tier = tiers.getOrNull(picked)
        val active = AdFree.active(c)
        val left = AdFree.sessionsLeft(c)
        val done = tier?.let { AdFree.progress(c, it) } ?: 0
        val rewards = tier?.rewards ?: 1
        b.count.text = getString(R.string.set_ad_count, done, rewards)
        b.ring.contentDescription = getString(R.string.set_ad_ring_desc, done, rewards)
        sweep(done.toFloat() / rewards)
        val mins = ((AdFree.until(c) - System.currentTimeMillis()) / 60_000 + 1).toInt()
        b.status.text = when {
            active -> getString(R.string.set_ad_status, mins)
            left == 0 -> getString(R.string.set_ad_used_up)
            tier != null -> resources.getQuantityString(R.plurals.set_ad_minutes, tier.minutes, tier.minutes)
            else -> getString(R.string.set_ad_intro)
        }
        b.statusSub.text = when {
            active -> getString(R.string.set_ad_status_sub)
            left > 0 && tier != null -> resources.getQuantityString(R.plurals.set_ad_watch_n, tier.rewards, tier.rewards)
            else -> ""
        }
        b.statusSub.isVisible = b.statusSub.text.isNotEmpty()
        val on = left > 0 && tier != null
        b.watch.isEnabled = on
        b.watch.alpha = if (on) 1f else 0.5f
        b.step2.text = tier?.let { resources.getQuantityString(R.plurals.set_ad_pause, it.minutes, it.minutes) } ?: getString(R.string.set_ad_intro)
        b.step3.text = if (left == Int.MAX_VALUE) getString(R.string.set_ad_intro) else resources.getQuantityString(R.plurals.set_ad_left, left, left)
        renderTiers(tiers)
    }

    /** Several tiers: radio cards (Import's source-card look); one tier needs no choice. */
    private fun renderTiers(tiers: List<AdFree.Tier>) {
        val list = b.tiers
        list.isVisible = tiers.size > 1
        if (tiers.size <= 1) return
        val c = requireContext()
        val d = resources.displayMetrics.density
        while (list.childCount > tiers.size) list.removeViewAt(list.childCount - 1)
        tiers.forEachIndexed { i, t ->
            val o = (list.getChildAt(i)?.tag as? SetOptionBinding) ?: SetOptionBinding.inflate(layoutInflater, list, false).also {
                it.root.tag = it
                list.addView(it.root, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) topMargin = (10 * d).toInt() })
            }
            val on = i == picked
            o.icon.setImageResource(R.drawable.ic_play)
            o.icon.painter()?.fill = c.col(if (on) R.color.soft else R.color.raised)
            o.icon.imageTintList = ColorStateList.valueOf(c.col(if (on) R.color.on_soft else R.color.text))
            o.title.text = resources.getQuantityString(R.plurals.set_ad_minutes, t.minutes, t.minutes) + if (t.badge.isNotBlank()) "  ·  ${t.badge}" else ""
            o.sub.text = resources.getQuantityString(R.plurals.set_ad_watch_n, t.rewards, t.rewards)
            o.root.painter()?.apply { stroke = c.col(if (on) R.color.azure else R.color.line); strokeW = (if (on) 2 else 1) * d }
            val bw = if (on) 2 else 1
            o.root.updatePadding(left = ((16 + bw) * d).toInt(), right = ((16 + bw) * d).toInt(), top = ((14 + bw) * d).toInt(), bottom = ((14 + bw) * d).toInt())
            o.radio.set(on)
            o.root.isSelected = on
            o.root.setOnClickListener { if (picked != i) { picked = i; render() } }
        }
    }

    /** Reference: the ring eases to its new sweep in 600 ms. */
    private fun sweep(to: Float) {
        if (ring.part == to) return
        ringAnim?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) { ring.part = to; ring.invalidateSelf(); return }
        ringAnim = ValueAnimator.ofFloat(ring.part, to).apply {
            duration = 600
            interpolator = Ease.out
            addUpdateListener { ring.part = it.animatedValue as Float; ring.invalidateSelf() }
            start()
        }
    }

    /** The design's ring (r62 of 150, 13 wide): white .22 track, white round-capped arc from 12 o'clock. */
    private class Ring : Drawable() {
        var part = 0f
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        override fun draw(canvas: Canvas) {
            val s = bounds.width() / 150f
            p.strokeWidth = 13 * s
            val r = RectF(bounds.left + 13 * s, bounds.top + 13 * s, bounds.left + 137 * s, bounds.top + 137 * s)
            p.color = 0x38FFFFFF
            canvas.drawOval(r, p)
            if (part > 0f) { p.color = -1; canvas.drawArc(r, -90f, 360f * part.coerceAtMost(1f), false, p) }
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(cf: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
