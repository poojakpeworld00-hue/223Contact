package com.contacts.phone.sms.call.blocker.ui.navigation

import android.os.Bundle
import android.view.View
import androidx.activity.addCallback
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.fragment.findNavController
import com.contacts.phone.sms.call.blocker.MainActivity
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.Perms

/**
 * Routes on the Navigation component. Every forward move: fade + 24dp slide from the end, 300 ms emphasized-decelerate;
 * back: the reverse, 220 ms (res/animator/nav_*.xml).
 */
object Nav {
    private fun opts(popTo: Int? = null) = NavOptions.Builder()
        .setEnterAnim(R.animator.nav_enter).setExitAnim(R.animator.nav_exit)
        .setPopEnterAnim(R.animator.nav_pop_enter).setPopExitAnim(R.animator.nav_pop_exit)
        .apply { if (popTo != null) setPopUpTo(popTo, true) }
        .build()

    fun open(nav: NavController, dest: Int, args: Bundle? = null) = nav.navigate(dest, args, opts())
    fun open(f: Fragment, dest: Int, args: Bundle? = null) = open(f.findNavController(), dest, args)

    /** Clears the back stack and opens [dest] (end of onboarding, "Keep Contacts"). */
    fun reset(f: Fragment, dest: Int, args: Bundle? = null) = f.findNavController().let { it.navigate(dest, args, opts(it.graph.id)) }

    fun back(f: Fragment) { if (!f.findNavController().popBackStack()) f.activity?.finish() }

    // ---- In-app interstitial flows (reference AppNavHost go/back): RC `inapp_flow.<screen>.on_click` / `on_back` ----

    /** Opens [dest] from [screen] after its `on_click` flow. */
    fun open(f: Fragment, screen: String, dest: Int, args: Bundle? = null) {
        Ads.click(f.activity ?: return, screen) { if (f.view != null) open(f, dest, args) } // a lookup may end after the screen was recreated
    }

    /** Back arrow(s) and system Back of [f] leave it through [screen]'s `on_back` flow. Register before other back callbacks. */
    fun backAd(f: Fragment, screen: String, vararg arrows: View) {
        Ads.ahead(f.requireActivity(), screen)
        val go = { f.activity?.let { a -> Ads.back(a, screen) { if (f.view != null) back(f) } }; Unit }
        f.requireActivity().onBackPressedDispatcher.addCallback(f.viewLifecycleOwner) { go() }
        arrows.forEach { it.setOnClickListener { go() } }
    }

    // ---- Arguments ----
    /** Home on a tab: [TAB_KEYPAD], [TAB_RECENTS], [TAB_CONTACTS], [TAB_MESSAGES] or [TAB_BLOCKED]; [missed] opens Recents on the Missed filter. */
    fun home(tab: Int = TAB_RECENTS, missed: Boolean = false) = bundleOf("tab" to tab, "missed" to missed)
    fun detail(id: Long) = bundleOf("id" to id)
    fun lookup(number: String = "") = bundleOf("number" to number)
    fun language(onboarding: Boolean) = bundleOf("onboarding" to onboarding)
    /** Special access page: [kind] "fsi" or "overlay"; [place] = where it was asked from, for Analytics.perm. */
    fun access(kind: String, onboarding: Boolean = false, place: String = "home") = bundleOf("kind" to kind, "onboarding" to onboarding, "place" to place)
    /** One SMS conversation, by thread id (0: look it up from [address]). */
    fun smsThread(thread: Long, address: String) = bundleOf("thread" to thread, "address" to address)

    /** Everything texted with one contact, on any of its [numbers]; replies go to [address]. */
    fun smsWith(address: String, numbers: List<String>) = bundleOf("address" to address, "numbers" to numbers.toTypedArray())

    const val TAB_KEYPAD = 0
    const val TAB_RECENTS = 1
    const val TAB_CONTACTS = 2
    const val TAB_BLOCKED = 3
    const val TAB_MESSAGES = 4

    // ---- First run: the order of RC onboarding_flow.order (FirstRunSteps), default language → full-screen alerts → intro → display over apps → default caller ID app → SMS sender names → Home ----

    /** Opens the first-run screen after [from] (null: the first), or Home when the steps are done. */
    fun firstRunNext(f: Fragment, from: Int?) {
        val c = f.requireContext()
        val steps = FirstRunSteps.order(c)
        // A step no longer in the RC order (changed mid-run) counts as the last one.
        val i = if (from == null) 0 else steps.indexOf(from).let { if (it < 0) steps.size else it + 1 }
        val next = steps.drop(i).firstOrNull { FirstRunSteps.due(c, it) }
        if (next != null) com.contacts.phone.sms.call.blocker.Analytics.log(c, "onboarding_step", "step" to c.resources.getResourceEntryName(next))
        if (next == null) {
            com.contacts.phone.sms.call.blocker.Analytics.once(c, "onboarding_complete")
            c.container.settings.onboarded = true
            reset(f, R.id.home, home())
        } else openStep(f, next)
    }

    /** Back to the first-run step before [from]; with none left to show the app closes. */
    fun firstRunPrev(f: Fragment, from: Int) = FirstRunSteps.prev(f.requireContext(), from)?.let { openStep(f, it) } ?: f.requireActivity().finish()

    private fun openStep(f: Fragment, step: Int) = reset(f, step, when (step) {
        R.id.language -> language(true)
        R.id.access -> access("fsi", onboarding = true, place = Perms.FIRST_RUN)
        R.id.smsPermission -> bundleOf("onboarding" to true)
        else -> null
    })

    // ---- Launcher shortcuts and after-call links, once onboarding is done ----
    fun runAction(a: MainActivity) {
        val action = a.action ?: return
        val host = a.supportFragmentManager.findFragmentById(R.id.nav_host) as? NavHostFragment ?: return
        val nav = host.navController
        val cur = nav.currentDestination?.id ?: return
        if (!a.container.settings.onboarded || cur == R.id.splash) return
        a.action = null
        when (action) {
            MainActivity.LOOKUP -> open(nav, R.id.lookup, lookup())
            MainActivity.NEW_CONTACT -> Intents.save(a, null)
            MainActivity.MISSED -> nav.navigate(R.id.home, home(missed = true), opts(nav.graph.id))
            MainActivity.UNINSTALL -> host.childFragmentManager.primaryNavigationFragment?.let { com.contacts.phone.sms.call.blocker.ui.uninstall.UninstallFlow.start(it) }
            MainActivity.CALLER_ID -> open(nav, R.id.callerId)
        }
    }
}
