package com.contacts.phone.sms.call.blocker.ui.home

import com.contacts.phone.sms.call.blocker.ui.access.AccessRequest
import android.content.res.ColorStateList
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import android.widget.Toast
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.ads.InAppReview
import com.contacts.phone.sms.call.blocker.ads.InAppUpdate
import com.contacts.phone.sms.call.blocker.databinding.HomeDockTabBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeFragmentBinding
import com.contacts.phone.sms.call.blocker.ui.block.BlockedTabFragment
import com.contacts.phone.sms.call.blocker.ui.access.SpecialAccess
import com.contacts.phone.sms.call.blocker.ui.common.PermAsker
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.messages.MessagesTabFragment
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import kotlinx.coroutines.launch

/** Home: the tab content (child fragments) and the bottom bar. */
class HomeFragment : Fragment() {
    val vm by appViewModel {
        HomeViewModel(it, getContacts, getCallLog, findContact, contactsRepo, callLogRepo, settings, filterCalls, searchContacts, keypadMatch, frequentContacts, numberInfo)
    }

    private var _b: HomeFragmentBinding? = null
    private val b get() = _b!!
    private lateinit var tabs: List<HomeDockTabBinding>
    private var shownTab = -1

    /** Home's permission asks: the HOME step, the home re-ask, the banner and the tabs' Allow buttons. */
    val perms = PermAsker(this)
    /** The HOME step and re-ask are over: the special-access prompt may show (the reference's `permsDone`). */
    private var permsDone = false

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = HomeFragmentBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, s: Bundle?) {
        Analytics.endFirstSession(requireContext())
        if (s == null) com.contacts.phone.sms.call.blocker.notify.Migration.prompt(requireActivity(), com.contacts.phone.sms.call.blocker.notify.Migration.Where.HOME)
        if (s == null && shownTab == -1) vm.selectTab(arguments?.getInt("tab", Nav.TAB_RECENTS) ?: Nav.TAB_RECENTS)
        shownTab = -1
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, exitBack)
        Ads.ahead(requireActivity(), "Home", "HomeSettings", "HomeMessages", "HomeTab")
        // Pads by the bars here and hands the tabs no insets, so a hosted tab never pads twice; the dock steps aside for the keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = maxOf(bars.bottom, ime.bottom))
            b.dock.isVisible = !insets.isVisible(WindowInsetsCompat.Type.ime())
            WindowInsetsCompat.CONSUMED
        }
        AdSlots.screenBanner(viewLifecycleOwner, b.adBottom, "Home")
        AdSlots.hideWithKeyboard(b.adBottom)
        requireActivity().let { a -> Ads.whenReadyOnce { if (!a.isFinishing) { InAppUpdate.check(a); InAppReview.ask(a) } } }
        homeAsks()
        tabs = listOf(b.tabKeypad, b.tabRecents, b.tabContacts, b.tabBlocked, b.tabMessages) // indexed by Nav.TAB_*; the dock order is in the layout
        val names = listOf(R.string.home_tab_keypad, R.string.home_tab_recents, R.string.home_tab_contacts, R.string.home_tab_blocked, R.string.home_tab_messages)
        tabs.forEachIndexed { k, t ->
            t.tabLabel.setText(names[k])
            t.root.contentDescription = getString(names[k])
            t.root.setOnClickListener {
                if (vm.state.value.tab == k) return@setOnClickListener vm.selectTab(k) // not a tab change: no ad, not counted
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                val a = requireActivity()
                Ads.click(a, "HomeTab") {
                    if (view != null) vm.selectTab(k)
                    Ads.ahead(a, "HomeTab") // no screen opens here, so the next tap's ad is looked at now
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.state.collect { st ->
                    showTab(st.tab)
                    val badge = b.tabRecents.tabBadge
                    badge.isVisible = st.missedNew > 0
                    badge.text = if (st.missedNew > 99) getString(R.string.home_badge_more) else st.missedNew.toString()
                }
            }
        }
    }

    /** Back leaves the app only when pressed twice within 2 s, from whichever tab. */
    private val exitBack = object : OnBackPressedCallback(true) {
        private var last = 0L
        override fun handleOnBackPressed() {
            val now = SystemClock.elapsedRealtime()
            if (last > 0 && now - last < 2000) {
                last = 0
                isEnabled = false
                requireActivity().onBackPressedDispatcher.onBackPressed()
                isEnabled = true // the system may keep the app in the background
            } else {
                last = now
                Toast.makeText(requireContext(), R.string.home_back_again, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
        InAppUpdate.resume(requireActivity())
        ContactSharing.run(requireContext(), this)
        val a = requireActivity()
        if (Perms.P.entries.all { it == Perms.P.SMS || Perms.granted(a, it) }) Analytics.once(a, "perm_all_granted")
        if (permsDone) homeAccess()
    }

    /**
     * As the reference Home, whichever tab is selected (the dialogs show over it): the `home` step of RC perm_placement,
     * then the once-ever home re-ask of what it left out (Notifications, Phone, Contacts, Call log; SMS where RC places it at
     * home), then [homeAccess].
     */
    private fun homeAsks() {
        val c = requireContext()
        // What the normal Home step asks is not asked twice: the re-ask only covers what it left out.
        val stepAsks = Perms.due(c, Perms.HOME).toSet()
        // The re-ask follows RC perm_placement too: only what it places at home.
        val homeReask = HOME_REASK.filter { Perms.placedAt(c, it, Perms.HOME) }.toSet()
        perms.step(Perms.HOME) {
            vm.refresh()
            val then = { permsDone = true; homeAccess() }
            if (!perms.reask(Perms.HOME, homeReask - stepAsks, vm::refresh, then)) then()
        }
    }

    /** Display over other apps (straight to its switch), then full-screen alerts: each once per app open until it is on. */
    private fun homeAccess() {
        val c = context ?: return
        if (view == null || !isResumed) return // onResume runs it again
        if (Perms.reaskOn(c, Perms.HOME) && Perms.P.OVERLAY in Perms.due(c, Perms.HOME, special = true)) {
            Perms.asked(c, Perms.HOME, listOf(Perms.P.OVERLAY))
            overlayRequest.start()
        } else SpecialAccess.prompt(this, Perms.HOME, overlay = false)
    }

    /** The reference Home's overlay request: straight to the Settings switch, guide on top, back by itself. */
    private val overlayRequest = AccessRequest(this, SpecialAccess.OVERLAY, Perms.HOME) { vm.refresh() }

    /**
     * A tab's Allow button ([tab] "recents" | "contacts" | "sms"): RC perm_allow sets the asks and their order, one dialog
     * each; the display-over-apps page follows only when the list has it and it is still off.
     */
    fun allowTab(tab: String, onResult: () -> Unit = {}) {
        val c = requireContext()
        val order = Perms.allowOrder(c, tab)
        perms.allow("allow_$tab", order, { vm.refresh(); onResult() }) {
            if (view != null && Perms.P.OVERLAY in order && !Perms.overlay(requireContext()))
                overlayRequest.start()
        }
    }

    /** Opens another tab from inside one (e.g. "Open keypad", "Not now"). */
    fun selectTab(tab: Int) = vm.selectTab(tab)

    /** Switches the child fragment (kept alive) and marks its tab. No cross-fade: the tabs are see-through, so both would show. */
    private fun showTab(tab: Int) {
        if (tab == shownTab) return
        Analytics.log(requireContext(), listOf("keypad", "recents", "contacts", "blocked", "messages")[tab] + "_open") // indexed by Nav.TAB_*
        shownTab = tab
        val fm = childFragmentManager
        val tx = fm.beginTransaction().setReorderingAllowed(true)
        for (k in tabs.indices) {
            val tag = "tab$k"
            val f = fm.findFragmentByTag(tag)
            if (k == tab) {
                if (f == null) tx.add(R.id.homeContent, tabFragment(k), tag) else tx.show(f)
            } else if (f != null && !f.isHidden) tx.hide(f)
        }
        tx.commitNow()
        styleDock(tab)
    }

    private fun tabFragment(k: Int): Fragment = when (k) {
        Nav.TAB_KEYPAD -> HomeKeypadFragment()
        Nav.TAB_RECENTS -> HomeRecentsFragment()
        Nav.TAB_CONTACTS -> HomeContactsFragment()
        Nav.TAB_MESSAGES -> MessagesTabFragment()
        else -> BlockedTabFragment()
    }

    /** Selected: filled icon and bold label in the link colour; the rest outlined and grey. */
    private fun styleDock(active: Int) {
        val ctx = requireContext()
        tabs.forEachIndexed { k, t ->
            val on = k == active
            t.root.isSelected = on
            t.tabIcon.setImageResource(if (on) ICONS_ON[k] else ICONS[k])
            t.tabIcon.imageTintList = if (on) null else ColorStateList.valueOf(ctx.col(R.color.text2))
            t.tabLabel.setTextColor(ctx.col(if (on) R.color.link else R.color.text2))
            t.tabLabel.typeface = ResourcesCompat.getFont(ctx, if (on) R.font.inter_bold else R.font.inter_medium)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}

// Indexed by Nav.TAB_*.
private val ICONS = listOf(R.drawable.ic_keypad_w3, R.drawable.ic_clock, R.drawable.ic_users, R.drawable.ic_block, R.drawable.ic_message)
private val ICONS_ON = listOf(R.drawable.ic_nav_keypad_on, R.drawable.ic_nav_recents_on, R.drawable.ic_nav_contacts_on, R.drawable.ic_nav_blocked_on, R.drawable.ic_nav_messages_on)

/** What Home may re-ask; only those RC `perm_placement` puts at `home` are asked. */
private val HOME_REASK = setOf(Perms.P.NOTIFICATION, Perms.P.PHONE_STATE, Perms.P.CONTACTS, Perms.P.SMS, Perms.P.CALL_LOG)
