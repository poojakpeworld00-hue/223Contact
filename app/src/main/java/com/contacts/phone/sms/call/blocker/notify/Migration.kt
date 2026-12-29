package com.contacts.phone.sms.call.blocker.notify

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentDialog
import androidx.activity.addCallback
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdConfig
import com.contacts.phone.sms.call.blocker.databinding.MigrationDialogBinding
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.common.hideNavigationBar
import com.contacts.phone.sms.call.blocker.ui.widget.painter

/**
 * "We've moved!" from the RC key `migration` (as the reference app):
 * `{"enabled", "force", "prompt_interval" (hours), "app_url", "title", "message", "cta", "style": "dialog|full", "call_end": {"enabled", "option": "link|dialog"}}`.
 * Off when `enabled` is false or `app_url` is not https:// / market://. `force` = no "Later", shown on every open, Back closes the app.
 * Soft mode shows again `prompt_interval` hours after "Later" (0 = every open).
 */
object Migration {
    enum class Where(val key: String) { HOME("home"), CALL_END("call_end") }

    data class Config(
        val url: String, val full: Boolean, val force: Boolean, val intervalHours: Int,
        val title: String, val message: String, val cta: String, val callEndOn: Boolean, val callEndLink: Boolean,
    )

    fun config(c: Context, where: Where): Config? {
        val m = AdConfig.obj(c, "migration") ?: return null
        val ce = m.optJSONObject("call_end")
        val cfg = parse(m.optBoolean("enabled", false), m.optBoolean("force", false), m.optInt("prompt_interval", 0), m.optString("app_url"),
            m.optString("title"), m.optString("message"), m.optString("cta"), m.optString("style"),
            ce?.optBoolean("enabled", false) ?: false, ce?.optString("option").orEmpty()) ?: return null
        return cfg.takeIf { where == Where.HOME || it.callEndOn }
    }

    internal fun parse(
        enabled: Boolean, force: Boolean, interval: Int, url: String, title: String, message: String, cta: String, style: String,
        callEndOn: Boolean = false, callEndOption: String = "",
    ): Config? {
        val link = url.trim()
        if (!enabled || !(link.startsWith("https://") || link.startsWith("market://"))) return null
        return Config(link, style.trim().equals("full", true), force, interval.coerceAtLeast(0), title.trim(), message.trim(), cta.trim(),
            callEndOn, callEndOption.trim().equals("link", true))
    }

    /** The Play Store page as market:// (the Play app), https as the fallback. */
    internal fun storeLinks(url: String): List<String> {
        val id = Regex("[?&]id=([A-Za-z0-9._]+)").find(url)?.groupValues?.get(1)
        return if (url.startsWith("market://") || id == null) listOf(url) else listOf("market://details?id=$id", url)
    }

    private var shownHome = false

    private fun due(c: Context, cfg: Config, now: Long = System.currentTimeMillis()): Boolean {
        if (shownHome) return false
        if (cfg.force) return true
        val laterAt = c.getSharedPreferences("migration", Context.MODE_PRIVATE).getLong("later_at", 0L)
        return now - laterAt >= cfg.intervalHours * 3_600_000L
    }

    fun open(c: Context, url: String, where: Where) {
        Analytics.log(c, "migration_tapped", "where" to where.key)
        OwnTrip.mark()
        for (link in storeLinks(url)) {
            try { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: ActivityNotFoundException) {}
        }
    }

    /** Call end with `option: link`: opens the link and returns true; false when this is not that case. */
    fun openAtCallEnd(activity: Activity): Boolean {
        val cfg = config(activity, Where.CALL_END)?.takeIf { it.callEndLink } ?: return false
        Analytics.log(activity, "migration_shown", "where" to "call_end")
        open(activity, cfg.url, Where.CALL_END)
        return true
    }

    /** Shows the prompt of [where] when it is on and due (Home: once per process, then by the interval). */
    fun prompt(a: Activity, where: Where) {
        val cfg = config(a, where)?.takeIf { !(where == Where.CALL_END && it.callEndLink) } ?: return
        if (where == Where.HOME && !due(a, cfg)) return
        if (where == Where.HOME) shownHome = true
        Analytics.log(a, "migration_shown", "where" to where.key)
        val d = MigrationDialogBinding.inflate(a.layoutInflater)
        val dialog = ComponentDialog(a, R.style.BlkOverlay)
        if (cfg.title.isNotEmpty()) d.title.text = cfg.title
        if (cfg.message.isNotEmpty()) d.body.text = cfg.message
        if (cfg.cta.isNotEmpty()) d.okText.text = cfg.cta
        d.later.isVisible = !cfg.force
        d.forcedNote.isVisible = cfg.force
        if (cfg.full) d.scrim.setBackgroundColor(a.getColor(R.color.ground))
        val later = {
            Analytics.log(a, "migration_closed", "where" to where.key)
            a.getSharedPreferences("migration", Context.MODE_PRIVATE).edit { putLong("later_at", System.currentTimeMillis()) }
            dialog.dismiss()
        }
        d.ok.setOnClickListener { open(a, cfg.url, where) }
        d.later.setOnClickListener { later() }
        dialog.onBackPressedDispatcher.addCallback { if (cfg.force) a.finish() else later() }
        dialog.setCancelable(false)
        dialog.setContentView(d.root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dialog.window?.let { it.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT); WindowCompat.setDecorFitsSystemWindows(it, false) }
        d.frame.applySystemBars(top = true, bottom = true)
        dialog.show()
        dialog.window?.hideNavigationBar()
    }
}
