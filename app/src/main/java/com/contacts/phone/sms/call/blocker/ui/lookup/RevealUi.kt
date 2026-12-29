package com.contacts.phone.sms.call.blocker.ui.lookup

import android.content.Intent
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.databinding.LkxOfflineBinding
import com.contacts.phone.sms.call.blocker.databinding.LkxRevealDialogBinding
import com.contacts.phone.sms.call.blocker.ui.block.Overlay
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.widget.BoxPainter
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** `.pulse` / `.pulseB`: obPulse 2.4s ease-out infinite (B 1.2 s later); scale .9→2, opacity .55→0. */
internal fun pulses(a: View, b: View) = listOf(a to 0L, b to 1200L).forEach { (v, wait) ->
    v.kf(2400) { ease = Ease.easeOut; delay = wait; scale(0f to .9f, 1f to 2f); alpha(0f to .55f, 1f to 0f) }
}

/** Design "RevealDialog": Ad length, You'll unlock 1 name, Free reveals left today; Not now / Watch ad. */
internal fun revealDialog(f: Fragment, onWatch: () -> Unit) {
    val ctx = f.requireContext()
    val d = LkxRevealDialogBinding.inflate(LayoutInflater.from(ctx))
    Analytics.action(ctx, "reveal_dialog_show", "type" to "watch_ad")
    pulses(d.pulseA, d.pulseB)
    d.key1.setText(R.string.lkx_ad_length); d.value1.setText(R.string.lkx_ad_length_value)
    d.key2.setText(R.string.lkx_unlock); d.value2.setText(R.string.lkx_unlock_value)
    val limit = LookupReveal.limit(ctx)
    d.row3.isVisible = limit > 0
    d.key3.setText(R.string.lkx_free_left); d.value3.text = ctx.getString(R.string.lkx_of, LookupReveal.left(ctx) ?: 0, limit)
    // The 3rd row's divider is the View just before it.
    (d.row3.parent as android.view.ViewGroup).let { p -> p.getChildAt(p.indexOfChild(d.row3) - 1).isVisible = limit > 0 }
    val o = Overlay(f, d.root, d.scrim, d.card, sheet = false)
    d.notNow.setOnClickListener { Analytics.action(ctx, "reveal_dialog_close", "type" to "watch_ad"); o.close() }
    d.watch.setOnClickListener { Analytics.action(ctx, "reveal_watch_click"); o.close(onWatch) }
}

/** Design "RevealLimit": Daily limit reached, N of N used, Resets in (until local midnight, kept current), Got it. */
internal fun limitDialog(f: Fragment) {
    val ctx = f.requireContext()
    val d = LkxRevealDialogBinding.inflate(LayoutInflater.from(ctx))
    Analytics.action(ctx, "reveal_dialog_show", "type" to "limit")
    listOf(d.pulseA, d.pulseB).forEach { it.painter()?.fill = ContextCompat.getColor(ctx, R.color.danger_soft) }
    pulses(d.pulseA, d.pulseB)
    d.disc.setImageResource(R.drawable.ic_clock)
    d.disc.painter()?.apply { gradient = ctx.getString(R.string.lkx_grad_limit); shadows = BoxPainter.parseShadows(ctx.getString(R.string.lkx_sh_disc_limit)) }
    val limit = LookupReveal.limit(ctx)
    d.title.setText(R.string.lkx_limit_title)
    d.body.text = ctx.resources.getQuantityString(R.plurals.lkx_limit_body, limit, limit)
    d.key1.setText(R.string.lkx_reveals_today); d.value1.text = ctx.getString(R.string.lkx_used_of, LookupReveal.used(ctx).coerceAtMost(limit), limit)
    d.key2.setText(R.string.lkx_resets_in)
    fun resets() { val m = LookupReveal.msToReset() / 60_000; d.value2.text = ctx.getString(R.string.lkx_hm, (m / 60).toInt(), (m % 60).toInt()) }
    resets()
    (d.row3.parent as android.view.ViewGroup).let { p -> p.getChildAt(p.indexOfChild(d.row3) - 1).isVisible = false }
    d.row3.isVisible = false
    d.buttons.isVisible = false
    d.gotIt.isVisible = true
    val o = Overlay(f, d.root, d.scrim, d.card, sheet = false)
    d.gotIt.setOnClickListener { Analytics.action(ctx, "reveal_dialog_close", "type" to "limit"); o.close() }
    f.viewLifecycleOwner.lifecycleScope.launch { while (true) { delay(15_000); if (!d.root.isAttachedToWindow) break; resets() } }
}

/**
 * Design "Offline" ([v]): Try again re-checks the connection and runs [onOnline] once there is one, else says it's still
 * offline; "Open network settings" opens the wireless settings.
 */
internal fun offline(v: LkxOfflineBinding, f: Fragment, onOnline: () -> Unit) {
    pulses(v.pulseA, v.pulseB)
    v.tryAgain.setOnClickListener {
        val ctx = f.requireContext()
        Analytics.action(ctx, "offline_retry")
        if (Ads.online(ctx)) { v.still.isVisible = false; onOnline() } else v.still.isVisible = true
    }
    v.settings.setOnClickListener { Intents.open(f.requireContext(), Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
}
