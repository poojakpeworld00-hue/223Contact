package com.contacts.phone.sms.call.blocker.ui.uninstall

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import androidx.activity.addCallback
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.fragment.app.Fragment
import com.contacts.phone.sms.call.blocker.MainActivity
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdConfig
import com.contacts.phone.sms.call.blocker.ads.AdFlow
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.ads.Step
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav

/**
 * The Uninstall funnel, like the reference app, from RC `uninstall_flow` (`enabled`, `type`, `splash_ad`, `pages.<page>.native|inter`):
 *
 *   simple  → Sorry → Reason → Thanks → system App info page
 *   advance → Sorry → Reason → Progress → Thanks → app closes
 *
 * Back on Sorry and Reason goes on, like their main button; back on Thanks is its Uninstall. The app never uninstalls itself.
 */
object UninstallFlow {
    private const val SHORTCUT_ID = "uninstall"

    private fun cfg(c: Context) = AdConfig.obj(c, "uninstall_flow")

    fun advanced(c: Context) = cfg(c)?.optString("type").equals("advance", ignoreCase = true)

    /** Opens the first page; [reset] clears the back stack (the shortcut's cold start). */
    fun start(f: Fragment, reset: Boolean = false) {
        if (reset) Nav.reset(f, R.id.uninstall) else Nav.open(f, R.id.uninstall)
    }

    /** "Keep Contacts": Home, or onboarding when the shortcut skipped it. */
    fun keep(f: Fragment) = if (f.requireContext().container.settings.onboarded) Nav.reset(f, R.id.home, Nav.home()) else Nav.firstRunNext(f, null)

    fun toReason(f: Fragment) = AdSlots.uninstallNext(f.requireActivity(), "sorry") { if (f.view != null) Nav.open(f, R.id.uninstallReason) }

    fun afterReason(f: Fragment) = AdSlots.uninstallNext(f.requireActivity(), "reason") {
        if (f.view != null) Nav.open(f, if (advanced(f.requireContext())) R.id.uninstallProgress else R.id.uninstallConfirm)
    }

    /** Thanks page's Uninstall (or back): App info with the app's screens closed behind it; on `advance` the app closes. */
    fun finish(activity: Activity) = AdSlots.uninstallNext(activity, "thanks") {
        if (advanced(activity)) closeApp(activity) else { Intents.appInfo(activity); activity.finishAffinity() }
    }

    /** System back on this page runs [go] instead of going back. */
    fun onBack(f: Fragment, go: () -> Unit) = f.requireActivity().onBackPressedDispatcher.addCallback(f.viewLifecycleOwner) { go() }

    /** `splash_ad {show, type: app_open|inter, id}` on a shortcut open, then [then]. A blank id uses the app-wide unit. */
    fun splashAd(activity: Activity, then: () -> Unit) {
        val o = cfg(activity)?.optJSONObject("splash_ad")
        if (o == null || !o.optBoolean("show", true)) return then()
        val type = o.optString("type").trim().lowercase().takeIf { it == "inter" } ?: "app_open"
        Ads.flow(activity, AdFlow(listOf(Step(type, o.optString("id").trim())), false, 1), "uninstall_splash", "uninstall", then)
    }

    /** Adds or removes the launcher shortcut to match `uninstall_flow.enabled` (on by default). */
    fun syncShortcut(c: Context) {
        val app = c.applicationContext
        runCatching {
            if (cfg(app)?.optBoolean("enabled", true) == false) return ShortcutManagerCompat.removeDynamicShortcuts(app, listOf(SHORTCUT_ID))
            ShortcutManagerCompat.pushDynamicShortcut(app, ShortcutInfoCompat.Builder(app, SHORTCUT_ID)
                .setShortLabel(app.getString(R.string.shortcut_uninstall))
                .setIcon(IconCompat.createWithResource(app, R.drawable.ic_shortcut_uninstall))
                .setIntent(Intent(MainActivity.UNINSTALL).setClass(app, MainActivity::class.java))
                .setRank(3)
                .build())
        }
    }

    /** End of `advance`: closes the app's tasks and takes them out of Recents. */
    private fun closeApp(activity: Activity) {
        runCatching { activity.getSystemService(ActivityManager::class.java)?.appTasks?.forEach { it.finishAndRemoveTask() } }
        activity.finishAndRemoveTask()
    }
}
