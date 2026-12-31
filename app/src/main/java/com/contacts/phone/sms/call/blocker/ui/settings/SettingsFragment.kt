package com.contacts.phone.sms.call.blocker.ui.settings

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.notify.Comeback
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.contacts.phone.sms.call.blocker.BuildConfig
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ui.block.Overlay
import com.contacts.phone.sms.call.blocker.databinding.BlkDialogBinding
import com.contacts.phone.sms.call.blocker.ads.AdConfig
import com.contacts.phone.sms.call.blocker.ads.AdFree
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.databinding.SetFragmentSettingsBinding
import com.contacts.phone.sms.call.blocker.domain.model.ThemeMode
import com.contacts.phone.sms.call.blocker.domain.model.TodayCalls
import com.contacts.phone.sms.call.blocker.ui.block.CallBlocking
import com.contacts.phone.sms.call.blocker.ui.callerid.CallerIdGate
import com.contacts.phone.sms.call.blocker.ui.callerid.CallerIdViewModel
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.common.flag
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.BoxView
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.launch

/** Settings artboard: app hero with today's calls, shortcut tiles, caller-ID switches, theme picker, general and support rows. */
class SettingsFragment : Fragment() {
    private var _b: SetFragmentSettingsBinding? = null
    private val b get() = _b!!
    private val vm by appViewModel { SettingsViewModel(settings, setContactSharing, blocks, callLogRepo) }
    private val cid by appViewModel { CallerIdViewModel(settings, lookupNumber) }
    private val gate = CallerIdGate(this) { cid }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) =
        SetFragmentSettingsBinding.inflate(i, c, false).also { _b = it }.root

    private val askNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val c = context ?: return@registerForActivityResult
        Perms.answered(c, "settings", Perms.P.NOTIFICATION)
        Comeback.setReminder(c, ok)
        syncReminder()
    }

    /** On asks for notifications first on Android 13+; the switch follows what was saved. */
    private fun setReminder(on: Boolean) {
        val c = requireContext()
        if (on && android.os.Build.VERSION.SDK_INT >= 33 && !NotificationManagerCompat.from(c).areNotificationsEnabled()) {
            if (!Perms.blocked(c, "settings", Perms.P.NOTIFICATION)) {
                Analytics.perm(c, "shown", "notification", "settings")
                askNotif.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        } else Comeback.setReminder(c, on)
        syncReminder()
    }

    /** Design "Settings": "Nudge to come back · On / Off". */
    private fun syncReminder() {
        _b?.let {
            val on = Comeback.reminderOn(it.root.context)
            it.rowReminder.sw.setChecked(on)
            it.rowReminder.sub.text = getString(R.string.set_reminder_sub, getString(if (on) R.string.set_stat_on else R.string.set_stat_off))
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // Status-bar space on the page, not the scroller: scrolled cards must not draw under the status bar.
        (b.scroll.parent as View).applySystemBars(bottom = false)
        b.adBar.applySystemBars(top = false)
        Nav.backAd(this, "Settings", b.top.back)
        AdSlots.screenNative(viewLifecycleOwner, b.adNative, "Settings", defaultType = "big")
        AdSlots.screenBanner(viewLifecycleOwner, b.adBottom, "Settings")
        b.tileAdFree.isVisible = AdFree.offered(requireContext())
        b.top.titles(R.string.set_eyebrow, R.string.set_title)
        val time = android.text.format.DateFormat.getTimeFormat(requireContext())
        fun hour(h: Int) = time.format(java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, 0) }.time)
        b.barsStart.text = hour(0); b.barsNoon.text = hour(12); b.barsEnd.text = hour(0)
        b.version.text = getString(R.string.set_version, BuildConfig.VERSION_NAME)

        b.tileLookup.setOnClickListener { Nav.open(this, "Settings", R.id.lookup, Nav.lookup()) }
        b.tileBlocked.setOnClickListener { Ads.click(requireActivity(), "Settings") { if (view != null) Nav.reset(this, R.id.home, Nav.home(Nav.TAB_BLOCKED)) } }
        b.tileImport.setOnClickListener { Nav.open(this, "Settings", R.id.importExport) }
        b.tileAdFree.setOnClickListener { Nav.open(this, R.id.adFree) }

        b.rowCallerId.bind(R.drawable.ic_id_card, R.color.soft, R.color.on_soft, R.string.set_caller_id, R.string.set_caller_id_sub, switch = true)
        // The switch flips itself on tap; snap it back to the saved value while a permission request is pending.
        b.rowCallerId.sw.onChange = { on -> gate.setEnabled(on); b.rowCallerId.sw.setChecked(cid.state.value.settings.enabled) }
        // The row itself opens the full Caller ID page; its switch keeps the quick toggle.
        b.rowCallerId.root.setOnClickListener { Nav.open(this, "Settings", R.id.callerId) }

        b.themeLight.setOnClickListener { vm.setTheme(ThemeMode.Light) }
        b.themeDark.setOnClickListener { vm.setTheme(ThemeMode.Dark) }
        b.themeAuto.setOnClickListener { vm.setTheme(ThemeMode.Auto) }

        b.rowLanguage.setOnClickListener { Nav.open(this, "Settings", R.id.language, Nav.language(false)) }

        val reminderShown = Comeback.reminderShown(requireContext())
        b.reminderRule.isVisible = reminderShown
        b.rowReminder.root.isVisible = reminderShown
        b.rowReminder.bind(R.drawable.ic_clock, R.color.soft, R.color.on_soft, R.string.set_reminder, R.string.set_reminder_sub, switch = true)
        b.rowReminder.sw.onChange = { on -> setReminder(on) }
        syncReminder()
        b.rowReminder.root.setOnClickListener { setReminder(!Comeback.reminderOn(requireContext())) }

        b.rowRate.bind(R.drawable.ic_star, R.color.amber_soft, R.color.on_amber, R.string.set_rate, trail = R.drawable.ic_chevron_right)
        b.rowShare.bind(R.drawable.ic_share, R.color.soft, R.color.on_soft, R.string.set_share, trail = R.drawable.ic_chevron_right)
        b.rowPrivacy.bind(R.drawable.ic_lock, R.color.soft, R.color.on_soft, R.string.set_privacy, trail = R.drawable.ic_chevron_right)
        // RC `rate_app_setting` / `share_app_setting`: each row shows unless it says false.
        val rc = AdConfig.root(requireContext())
        rc.optBoolean("rate_app_setting", true).let { b.rowRate.root.isVisible = it; b.rateRule.isVisible = it }
        rc.optBoolean("share_app_setting", true).let { b.rowShare.root.isVisible = it; b.shareRule.isVisible = it }
        b.rowRate.root.setOnClickListener { Intents.rate(requireContext()) }
        b.rowShare.root.setOnClickListener {
            val c = requireContext()
            Intents.shareText(c, getString(R.string.set_share_text, getString(R.string.app_name), "https://play.google.com/store/apps/details?id=${c.packageName}"))
        }
        b.rowPrivacy.root.setOnClickListener {
            val url = getString(R.string.set_privacy_url)
            if (url.isBlank()) Toast.makeText(requireContext(), R.string.set_not_available, Toast.LENGTH_SHORT).show()
            else Intents.open(requireContext(), Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
        b.rowDelete.bind(R.drawable.ic_trash_alt, R.color.danger_soft, R.color.on_danger_soft, R.string.data_deletion, trail = R.drawable.ic_chevron_right)
        b.rowDelete.root.setOnClickListener { confirmDeletion() }
        val privacyOptions = Ads.privacyOptionsRequired(requireContext())
        b.adPrivacyRule.isVisible = privacyOptions
        b.rowAdPrivacy.root.isVisible = privacyOptions
        b.rowAdPrivacy.bind(R.drawable.ic_shield_check, R.color.soft, R.color.on_soft, R.string.set_ad_privacy_options, R.string.set_ad_privacy_options_sub, trail = R.drawable.ic_chevron_right)
        b.rowAdPrivacy.root.setOnClickListener { Ads.showPrivacyOptions(requireActivity()) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.state.collect { s ->
                        b.languageName.text = s.languageName
                        val english = s.languageCountry == "us" // the design draws the UK flag for English
                        b.flagImage.isVisible = english
                        b.flagEmoji.isVisible = !english
                        b.flagEmoji.text = flag(s.languageCountry)
                        renderToday(s.today)
                    }
                }
                launch {
                    vm.blocked.collect { list ->
                        b.tileBlockedSub.text = resources.getQuantityString(R.plurals.set_tile_blocked_sub, list.size, list.size)
                    }
                }
                launch {
                    cid.state.collect { s ->
                        val c = s.settings
                        b.rowCallerId.sw.setChecked(c.enabled)
                    }
                }
                launch { vm.theme.collect(::renderTheme) }
            }
        }
    }

    /** Data Deletion: removes the contacts this app uploaded and stops further uploads, after a confirm. */
    private fun confirmDeletion() {
        val app = requireContext().applicationContext
        Analytics.action(app, "data_delete_show")
        val d = BlkDialogBinding.inflate(layoutInflater)
        d.icon.setImageResource(R.drawable.ic_trash_alt)
        d.title.setText(R.string.data_deletion_dialog_title)
        d.body.setText(R.string.data_deletion_dialog_body)
        d.ok.setText(R.string.data_deletion_confirm)
        val o = Overlay(this, d.root, d.scrim, d.card, sheet = false)
        d.cancel.setOnClickListener { o.close() }
        d.ok.setOnClickListener {
            o.close()
            vm.deleteData { ok ->
                Analytics.action(app, "data_delete_result", "ok" to ok)
                Toast.makeText(app, if (ok) R.string.data_deletion_done else R.string.settings_err_delete, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        syncReminder()
        b.protectedTag.isVisible = CallBlocking.active(requireContext())
        vm.refresh()
        cid.refresh()
    }

    /** Null while loading or without call-log access: "–", and flat bars. */
    private fun renderToday(t: TodayCalls?) {
        fun num(n: Int?) = n?.toString() ?: "–"
        b.statCalls.statNum.text = num(t?.calls); b.statCalls.statLabel.setText(R.string.set_stat_calls)
        b.statMissed.statNum.text = num(t?.missed); b.statMissed.statLabel.setText(R.string.home_missed)
        b.statBlocked.statNum.text = num(t?.blocked); b.statBlocked.statLabel.setText(R.string.home_tab_blocked)
        val d = resources.displayMetrics.density
        val slots = t?.slots ?: List(12) { 0 }
        val max = slots.max().coerceAtLeast(1)
        b.todayBars.removeAllViews()
        slots.forEachIndexed { k, n ->
            b.todayBars.addView(
                BoxView(requireContext()).apply { box.setRadius(3 * d); box.fill = context.col(if (n > 0) R.color.home_bar_now else R.color.home_bar) },
                LinearLayout.LayoutParams(0, ((6 + 21f * n / max) * d).toInt(), 1f).apply { if (k > 0) marginStart = (5 * d).toInt() },
            )
        }
    }

    private fun renderTheme(t: ThemeMode) {
        val c = requireContext()
        listOf(
            Triple(ThemeMode.Light, b.prevLight, b.radioLight) to b.labelLight,
            Triple(ThemeMode.Dark, b.prevDark, b.radioDark) to b.labelDark,
            Triple(ThemeMode.Auto, b.prevAuto, b.radioAuto) to b.labelAuto,
        ).forEach { (v, label) ->
            val on = v.first == t
            v.second.painter()?.stroke = c.col(if (on) R.color.azure else R.color.line)
            v.third.set(on)
            label.typeface = ResourcesCompat.getFont(c, if (on) R.font.inter_bold else R.font.inter_medium)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
