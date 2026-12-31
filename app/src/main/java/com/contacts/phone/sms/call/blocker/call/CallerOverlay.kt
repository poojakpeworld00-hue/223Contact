package com.contacts.phone.sms.call.blocker.call

import android.app.KeyguardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Outline
import android.graphics.PixelFormat
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.doOnAttach
import androidx.core.view.doOnDetach
import androidx.core.view.isVisible
import androidx.core.view.marginBottom
import androidx.fragment.app.Fragment
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.databinding.CallOverlayCardBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.model.LookupResult
import com.contacts.phone.sms.call.blocker.domain.model.NumberInfo
import com.contacts.phone.sms.call.blocker.domain.model.RemoteCaller
import com.contacts.phone.sms.call.blocker.domain.model.ThemeMode
import com.contacts.phone.sms.call.blocker.domain.model.spamWarning
import com.contacts.phone.sms.call.blocker.ui.block.Overlay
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
        if (!android.provider.Settings.canDrawOverlays(ctx) || !overKeyguard && locked(ctx)) return lockedCard(ctx, number)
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
        ).apply { gravity = Gravity.CENTER }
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
        val card = LockedCallerActivity.intent(ctx, number)
        if (!CallAlert.show(ctx, CallAlert.RINGING, card, ctx.getString(R.string.caller_locked_title), number)) OverlayStart.start(ctx, card)
    }

    fun locked(ctx: Context) = ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    fun hide(ctx: Context) {
        LockedCallerActivity.close()
        CallAlert.cancel(ctx, CallAlert.RINGING)
        job?.cancel()
        job = null
        val v = view ?: return
        view = null
        runCatching { ctx.getSystemService(WindowManager::class.java)?.removeViewImmediate(v) }
    }

    /**
     * Wires a card (window or lock-screen activity): buttons, the entrance, then offline number info and the caller-ID lookup.
     * [alive] is false once the card is gone. [sample]: a preview under this name, with no lookup, no ad and nothing saved.
     */
    internal fun present(ctx: Context, c: Context, b: CallOverlayCardBinding, number: String, close: () -> Unit, alive: () -> Boolean, sample: String? = null): Job {
        fun preview(i: NumberInfo) = LookupResult(i, null, RemoteCaller(sample, false, null, null))
        bind(c, b, number, null, sample?.let { preview(NumberInfo(number, number, "", "", "")) }, waiting = sample == null)
        b.close.setOnClickListener { close() }
        b.dismiss.setOnClickListener { close() }
        // Only where blocking really works: a ringing phone is no place to ask for the caller ID role.
        b.block.isVisible = com.contacts.phone.sms.call.blocker.ui.block.CallBlocking.active(ctx)
        b.block.setOnClickListener {
            val done = ctx.container.blocks.block(number)
            Toast.makeText(ctx, if (done) R.string.call_blocked_toast else R.string.call_cant_block, Toast.LENGTH_SHORT).show()
            close()
        }
        enter(b)
        if (sample == null) com.contacts.phone.sms.call.blocker.ads.AdSlots.callerCard(b.ad)
        val app = ctx.container
        return CoroutineScope(Dispatchers.Main).launch {
            val info = runCatching { app.numberInfo(number) }.getOrNull()
            if (!alive()) return@launch
            bind(c, b, number, info, info?.takeIf { sample != null }?.let(::preview), waiting = sample == null)
            if (sample != null) return@launch
            val r = runCatching { app.lookupNumber(number)?.spamWarning(app.settings.callerId.warnSpam) }.getOrNull()
            if (alive()) bind(c, b, number, r?.info ?: info, r)
        }
    }

    private fun enter(b: CallOverlayCardBinding) {
        pill(b.bar, b.avatar, b.texts, b.ring, 16, b.head) { b.ad.isVisible && b.ad.marginBottom == 0 } // a banner reaches the edges
        b.ad.kf(1100) { ease = Ease.easeOut; repeat = false; alpha(0f to 0f, .4f to 0f, 1f to 1f); ty(0f to 12f, .4f to 12f, 1f to 0f) }
    }

    /**
     * The avatar pops in, the bar opens out of it, then the text; only the ring around the avatar keeps going. Also the call-back
     * screen's. [head]: the caller's row, when [bar] holds more below it. [flat]: no curve at the bottom once open.
     */
    internal fun pill(bar: View, avatar: View, texts: View, ring: View, radius: Int = 38, head: View = bar, flat: () -> Boolean = { false }) {
        val d = bar.resources.displayMetrics.density
        var open = 0f
        bar.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                val w = (head.height + (v.width - head.height) * open).toInt()
                val h = (head.height + (v.height - head.height) * open).toInt()
                val left = if (v.layoutDirection == View.LAYOUT_DIRECTION_RTL) v.width - w else 0
                // flat: the lower corners fall outside the view
                o.setRoundRect(left, 0, left + w, if (open == 1f && flat()) h + (radius * d).toInt() else h, radius * d)
            }
        }
        bar.clipToOutline = true
        bar.kf(700) { ease = Ease.out; repeat = false; custom(0f to 0f, .36f to 0f, 1f to 1f) { open = it; bar.invalidateOutline() } }
        avatar.kf(450) { ease = Ease.easeOut; repeat = false; alpha(0f to 0f, .67f to 1f); scale(0f to .2f, .67f to 1.12f, 1f to 1f) }
        texts.kf(800) { ease = Ease.easeOut; repeat = false; alpha(0f to 0f, .56f to 0f, 1f to 1f); tx(0f to -12f, .56f to -12f, 1f to 0f) }
        ring.alpha = 0f
        ring.kf(1250) { ease = Ease.easeOut; delay = 450; alpha(0f to .6f, .8f to 0f); scale(0f to 1f, .8f to 1.38f) }
    }

    /** [waiting]: the name is still being looked up, so a shimmer stands in for it above the number. */
    private fun bind(c: Context, b: CallOverlayCardBinding, number: String, info: NumberInfo?, r: LookupResult?, waiting: Boolean = false) {
        val formatted = info?.formatted ?: number
        val name = r?.name
        val spam = r?.spam == true
        b.name.text = name ?: if (spam) c.getString(R.string.call_spam_title) else formatted
        b.name.isVisible = !waiting
        b.nameWait.isVisible = waiting
        b.number.text = formatted
        b.number.isVisible = name != null || spam || waiting
        b.avatar.text = if (spam && name == null) "!" else initials(name ?: "")
        b.avatar.photo(r?.contact?.photo)
        b.avatar.setTextColor(ContextCompat.getColor(c, if (spam) R.color.call_av_spam else R.color.call_av_fg))
        b.bar.painter()?.gradient = c.getString(if (spam) R.string.call_grad_spam else R.string.call_grad_bar)
        b.spamActions.isVisible = spam
        val unknown = c.getString(R.string.info_unknown)
        val line = if (spam) c.getString(R.string.call_spam_reports)
        else listOfNotNull((r?.location ?: info?.location)?.substringBefore(','), r?.carrier ?: info?.carrier)
            .map { it.trim() }.filter { it.isNotEmpty() && it != unknown }.joinToString(" · ")
        b.info.isVisible = line.isNotEmpty()
        b.infoText.text = line
        b.infoIcon.setImageResource(if (spam) R.drawable.ic_alert else R.drawable.ic_map_pin)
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
