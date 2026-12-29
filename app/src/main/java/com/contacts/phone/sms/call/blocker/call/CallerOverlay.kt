package com.contacts.phone.sms.call.blocker.call

import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.view.doOnAttach
import androidx.core.view.doOnDetach
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.databinding.CallChipBinding
import com.contacts.phone.sms.call.blocker.databinding.CallOverlayCardBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.model.LookupResult
import com.contacts.phone.sms.call.blocker.domain.model.NumberInfo
import com.contacts.phone.sms.call.blocker.domain.model.RemoteCaller
import com.contacts.phone.sms.call.blocker.domain.model.ThemeMode
import com.contacts.phone.sms.call.blocker.domain.model.spamWarning
import com.contacts.phone.sms.call.blocker.ui.block.Overlay
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.common.photo
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** CallerCard artboard: the caller-ID card drawn over the incoming-call screen ("Display over other apps"). */
object CallerOverlay {
    private var view: View? = null
    private var job: Job? = null

    /**
     * [overKeyguard]: the phone is locked but its call screen already covers the lock screen (a moment after ringing), so the
     * window shows above it like on an unlocked phone. Otherwise a locked phone gets the lock-screen activity instead.
     */
    fun show(ctx: Context, number: String, overKeyguard: Boolean = false) {
        hide(ctx)
        AfterCallConfig.markPopupShown(ctx)
        if (!overKeyguard && locked(ctx)) return lockedCard(ctx, number)
        val wm = ctx.getSystemService(WindowManager::class.java) ?: return
        val c = themed(ctx)
        val b = CallOverlayCardBinding.inflate(LayoutInflater.from(c))
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // SHOW_WHEN_LOCKED: without it the keyguard hides the window even while the call screen covers the lock screen.
            @Suppress("DEPRECATION")
            (WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED),
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.CENTER } // the design centres the card (top:50%; translateY(-50%))
        try {
            wm.addView(b.root, lp)
        } catch (_: RuntimeException) {
            // Overlay permission revoked meanwhile; on a locked phone the lock-screen card is still worth a try.
            if (overKeyguard) lockedCard(ctx, number)
            return
        }
        com.contacts.phone.sms.call.blocker.Analytics.log(ctx, "caller_popup_show", "locked" to overKeyguard)
        view = b.root
        job = present(ctx, c, b, number, close = { hide(ctx) }, alive = { view === b.root })
    }

    /** The sample card on the Caller ID page: a dialog on a dimmed page, so no overlay permission and no directory request. */
    internal fun preview(f: Fragment, number: String) {
        val c = f.requireContext()
        val b = CallOverlayCardBinding.inflate(LayoutInflater.from(c))
        b.card.isClickable = true // a tap on the card stays on it; anywhere else closes
        val scrim = View(c).apply { setBackgroundColor(ContextCompat.getColor(c, R.color.blk_scrim)) }
        val page = FrameLayout(c).apply { addView(b.root, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER)) }
        val root = FrameLayout(c).apply { addView(scrim, -1, -1); addView(page, -1, -1) }
        val o = Overlay(f, root, scrim, b.root, sheet = false)
        val job = present(c, c, b, number, close = { o.close() }, alive = { b.root.isAttachedToWindow }, sample = c.getString(R.string.set_cid_sample_name))
        // Not doOnDetach: the dialog attaches its views a moment later, and that would cancel at once.
        b.root.doOnAttach { it.doOnDetach { job.cancel() } }
    }

    /** Full-screen notification first (a screen-off phone refuses a background start), else the overlay start. */
    private fun lockedCard(ctx: Context, number: String) {
        if (!LockedCallerActivity.alert(ctx, number)) OverlayStart.start(ctx, LockedCallerActivity.intent(ctx, number))
    }

    fun locked(ctx: Context) = ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    fun hide(ctx: Context) {
        LockedCallerActivity.close()
        LockedCallerActivity.cancelAlert(ctx)
        job?.cancel()
        job = null
        val v = view ?: return
        view = null
        runCatching { ctx.getSystemService(WindowManager::class.java)?.removeViewImmediate(v) }
    }

    /**
     * Wires a card (window or lock-screen activity): buttons, the pcCard entrance (up from 110% of its height, a 4dp
     * overshoot, then rest), then offline number info and the caller-ID lookup. [alive] is false once the card is gone.
     * [sample]: a preview under this name, with no lookup and nothing saved.
     */
    internal fun present(ctx: Context, c: Context, b: CallOverlayCardBinding, number: String, close: () -> Unit, alive: () -> Boolean, sample: String? = null): Job {
        fun preview(i: NumberInfo) = LookupResult(i, null, RemoteCaller(sample, false, null, null))
        bind(c, b, number, null, sample?.let { preview(NumberInfo(number, number, "", "", "")) })
        b.close.setOnClickListener { close() }
        b.dismiss.setOnClickListener { close() }
        b.save.setOnClickListener { close(); if (sample == null) Intents.save(ctx, number) }
        b.card.alpha = 0f
        b.card.doOnLayout { card ->
            val h = card.height * 1.1f / card.resources.displayMetrics.density
            card.kf(1080) { ease = Ease.out; repeat = false; alpha(0f to 0f, .667f to 1f); ty(0f to h, .667f to -4f, 1f to 0f) }
        }
        val app = ctx.container
        return CoroutineScope(Dispatchers.Main).launch {
            val info = runCatching { app.numberInfo(number) }.getOrNull()
            if (!alive()) return@launch
            bind(c, b, number, info, info?.takeIf { sample != null }?.let(::preview))
            if (sample != null) return@launch
            val r = runCatching { app.lookupNumber(number)?.spamWarning(app.settings.callerId.warnSpam) }.getOrNull() ?: return@launch
            if (alive()) bind(c, b, number, r.info, r)
        }
    }

    private fun bind(c: Context, b: CallOverlayCardBinding, number: String, info: NumberInfo?, r: LookupResult?) {
        val formatted = info?.formatted ?: number
        val name = r?.name
        b.name.text = name ?: formatted
        b.number.text = formatted
        b.number.isVisible = name != null
        b.avatar.text = initials(name ?: "")
        b.avatar.photo(r?.contact?.photo)
        b.verified.isVisible = name != null && r?.spam != true
        val unknown = c.getString(R.string.info_unknown)
        chip(b.chipPlace, R.drawable.ic_map_pin, (r?.location ?: info?.location)?.substringBefore(','), unknown)
        chip(b.chipCarrier, R.drawable.ic_signal, r?.carrier ?: info?.carrier, unknown)
        chip(b.chipType, R.drawable.ic_building, info?.lineType, unknown)
        b.chips.isVisible = b.chipPlace.root.isVisible || b.chipCarrier.root.isVisible || b.chipType.root.isVisible
        val spam = r?.spam == true
        b.verdictCircle.painter()?.fill = ContextCompat.getColor(c, if (spam) R.color.danger_soft else R.color.soft)
        b.verdictIcon.setImageResource(if (spam) R.drawable.ic_alert else R.drawable.ic_shield_check)
        b.verdictIcon.imageTintList = ContextCompat.getColorStateList(c, if (spam) R.color.on_danger_soft else R.color.on_soft)
        b.verdictTitle.setText(if (spam) R.string.call_spam_title else R.string.call_safe_title)
        b.verdictSub.setText(if (spam) R.string.call_spam_sub else R.string.call_safe_sub)
        b.save.isVisible = r?.contact == null
    }

    private fun chip(ch: CallChipBinding, icon: Int, text: String?, unknown: String) {
        val t = text?.trim()
        ch.root.isVisible = !t.isNullOrEmpty() && t != unknown
        ch.icon.setImageResource(icon)
        ch.label.text = t
    }

    /** An app context ignores the in-app theme (AppCompat applies it per activity), so the card gets its night mode here. */
    internal fun themed(ctx: Context): Context {
        val cfg = Configuration(ctx.resources.configuration)
        val night = when (ctx.container.settings.theme.value) {
            ThemeMode.Dark -> Configuration.UI_MODE_NIGHT_YES
            ThemeMode.Light -> Configuration.UI_MODE_NIGHT_NO
            ThemeMode.Auto -> cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK
        }
        cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        return ContextThemeWrapper(ctx.createConfigurationContext(cfg), R.style.Theme_Contacts)
    }
}
