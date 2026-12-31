package com.contacts.phone.sms.call.blocker.ui.onboarding

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.databinding.OnbIntroPage1Binding
import com.contacts.phone.sms.call.blocker.databinding.OnbIntroPage2Binding
import com.contacts.phone.sms.call.blocker.databinding.OnbIntroPage3Binding
import com.contacts.phone.sms.call.blocker.databinding.OnbIntroPage4Binding
import com.contacts.phone.sms.call.blocker.databinding.OnbIntroNextBinding
import com.contacts.phone.sms.call.blocker.ui.common.PermAsker
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.FirstRunSteps
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import kotlinx.coroutines.Job

/**
 * The intro pages (designs Intro…Intro4), swipeable; RC `onboarding_flow.intro_pages` picks which and in what order. Each page replays its entrance when it becomes current;
 * Skip, Next on the last page and "Get started" move on to the next first-run step.
 */
class IntroFragment : Fragment() {
    private lateinit var pager: ViewPager2
    /** The design (0-3) at each position. All four if RC emptied the list while this screen was open. */
    private val order by lazy { FirstRunSteps.introPages(requireContext()).ifEmpty { listOf(0, 1, 2, 3) } }
    private val pages by lazy { arrayOfNulls<View>(order.size) }
    private var auto: Job? = null
    private var shown = -1
    private val perm = PermAsker(this)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        pager = ViewPager2(inflater.context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            offscreenPageLimit = (order.size - 1).coerceAtLeast(1)
            adapter = PageAdapter()
            registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) = show(position)
            })
        }
        return pager
    }

    override fun onViewCreated(view: View, s: Bundle?) {
        stepBack({ key(pager.currentItem) }, { if (pager.currentItem > 0) pager.currentItem -= 1 else Nav.firstRunPrev(this, R.id.intro) },
            default = { if (pager.currentItem > 0) "prev" else "exit" }) { next(pager.currentItem) }
    }

    override fun onDestroyView() { pages.fill(null); shown = -1; super.onDestroyView() }

    override fun onResume() { super.onResume(); onbLightIcons(true) }
    override fun onPause() { onbLightIcons(false); super.onPause() }

    private fun done() = Nav.firstRunNext(this, R.id.intro)

    /** onboarding_ads page key of the page at position [i]. */
    private fun key(i: Int) = "onb_${order[i] + 1}"

    /**
     * Next / Get started: page [i]'s RC `on_continue` ad first, then the next page (or the next first-run step). On the last
     * page the `onboarding` permission step (RC perm_placement) runs before the ad, as in the reference.
     */
    private fun next(i: Int) {
        val adThenNext = {
            if (view != null) Ads.flow(requireActivity(), AdSlots.onboardingContinue(requireContext(), key(i)), key(i), "onboarding") {
                if (view == null) return@flow
                if (i < order.lastIndex) pager.currentItem = i + 1 else done()
            }
        }
        if (i == order.lastIndex) perm.step(Perms.ONBOARDING, adThenNext) else adThenNext()
    }

    /** Plays page [i]'s entrance (the artboard's load animation) and its progress ring. */
    private fun show(i: Int) {
        val v = pages[i] ?: return
        if (shown == i) return
        shown = i
        AdSlots.onboardingPreload(requireContext(), key(i))
        OnbAnim.hide(v)
        OnbAnim.entrances(v)
        v.findViewById<View?>(R.id.nav)?.let { OnbIntroNextBinding.bind(it).ring.play(i / order.size.toFloat(), (i + 1) / order.size.toFloat()) }
        auto?.cancel()
        auto = autoNext(key(i)) { next(i) }
    }

    private inner class PageAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = order.size
        override fun getItemViewType(position: Int) = position

        override fun onCreateViewHolder(parent: ViewGroup, i: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            val root: View
            val hero: View; val content: View; val skip: View; val dots: LinearLayout; val adTop: ViewGroup; val adBottom: ViewGroup
            when (order[i]) {
                0 -> OnbIntroPage1Binding.inflate(inf, parent, false).let { root = it.root; hero = it.hero; content = it.content; skip = it.skip; dots = it.nav.dots; adTop = it.adTop; adBottom = it.adBottom; it.nav.next.setOnClickListener { next(i) } }
                1 -> OnbIntroPage2Binding.inflate(inf, parent, false).let { root = it.root; hero = it.hero; content = it.content; skip = it.skip; dots = it.nav.dots; adTop = it.adTop; adBottom = it.adBottom; it.nav.next.setOnClickListener { next(i) } }
                2 -> OnbIntroPage3Binding.inflate(inf, parent, false).let { root = it.root; hero = it.hero; content = it.content; skip = it.skip; dots = it.nav.dots; adTop = it.adTop; adBottom = it.adBottom; it.nav.next.setOnClickListener { next(i) } }
                else -> OnbIntroPage4Binding.inflate(inf, parent, false).let { root = it.root; hero = it.hero; content = it.content; skip = it.skip; dots = it.dots; adTop = it.adTop; adBottom = it.adBottom; it.start.setOnClickListener { next(i) } }
            }
            AdSlots.onboardingSlot(viewLifecycleOwner, adTop, key(i), "top_slot")
            AdSlots.onboardingSlot(viewLifecycleOwner, adBottom, key(i), "bottom_slot")
            root.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            hero.onbRoundBottom(32f)
            hero.applySystemBars(top = true, bottom = false)
            content.applySystemBars(top = false, bottom = true)
            // Skip: the `onboarding` permission step, then the next first-run step (no ad), as in the reference.
            skip.setOnClickListener { perm.step(Perms.ONBOARDING) { if (view != null) done() } }
            root.findViewById<android.widget.TextView>(R.id.num).text = "0${i + 1}" // its place in RC's order, not the design's number
            skip.isVisible = FirstRunSteps.skip(parent.context, key(i))
            dots.onbDots(i, order.size)
            dots.contentDescription = getString(R.string.onb_screen_of, i + 1, order.size)
            OnbAnim.loops(root)
            OnbAnim.hide(root)
            pages[i] = root
            root.post { if (pager.currentItem == i) show(i) }
            return object : RecyclerView.ViewHolder(root) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) = Unit
    }
}
