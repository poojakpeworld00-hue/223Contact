package com.contacts.phone.sms.call.blocker.sms

import com.contacts.phone.sms.call.blocker.ui.common.bidi
import com.contacts.phone.sms.call.blocker.ui.common.showOverLock
import com.contacts.phone.sms.call.blocker.ui.common.lockPortrait
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.contacts.phone.sms.call.blocker.MainActivity
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.databinding.SmsAlertActivityBinding
import com.contacts.phone.sms.call.blocker.databinding.SmsChipBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.data.source.isBusiness
import com.contacts.phone.sms.call.blocker.domain.model.ContactRef
import com.contacts.phone.sms.call.blocker.domain.model.LookupResult
import com.contacts.phone.sms.call.blocker.domain.model.spamWarning
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.common.photo
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * SmsAlert / SmsAlertAd / SmsAlertSpam: the card for a new text from anyone, over the lock screen or the app in use
 * (started by [SmsReceiver]), as a bottom sheet. Read only. Tapping the sheet opens the conversation, so on a locked phone it asks for the unlock first.
 * The card's native ad (placement "SmsAlert") follows RC `sms_alert.ad` / `ad_locked`; with no fill the slot stays gone (= SmsAlert).
 */
class SmsAlertActivity : AppCompatActivity() {
    private lateinit var b: SmsAlertActivityBinding
    private var job: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lockPortrait()
        showOverLock()
        onBackPressedDispatcher.addCallback(this) { finish() }
        b = SmsAlertActivityBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.setOnClickListener { finish() }
        b.close.setOnClickListener { finish() }
        b.content.applySystemBars(top = false)
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (SmsAlertConfig.ad(this, locked)) {
            io.lighthouse.push.LightHouse.resolveAttribution { com.contacts.phone.sms.call.blocker.data.local.syncUserSource(this, it); if (!isFinishing && !isDestroyed) Ads.start(this) }
            AdSlots.screenNative(this, b.ad, SmsAlertConfig.SCREEN, defaultType = "nb")
        }
        if (savedInstanceState == null) com.contacts.phone.sms.call.blocker.Analytics.log(this, "sms_alert_show")
        render()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        render()
    }

    override fun onDestroy() { job?.cancel(); super.onDestroy() }

    /** Home and Recents close the card too (the reference app's SmsAlert). */
    override fun onUserLeaveHint() { super.onUserLeaveHint(); if (!isFinishing) finish() }

    /** Its own task: leaves Recents with it. */
    override fun finish() = finishAndRemoveTask()

    private fun render() {
        val address = intent.getStringExtra(EXTRA_ADDRESS).orEmpty()
        if (address.isBlank()) return finish()
        val km = getSystemService(KeyguardManager::class.java)
        // Settings › Lock screen › "Hide sensitive content": the text waits for an unlock.
        val showBody = !km.isKeyguardLocked || Settings.Secure.getInt(contentResolver, "lock_screen_allow_private_notifications", 1) != 0
        b.body.text = if (showBody) intent.getStringExtra(EXTRA_BODY).orEmpty() else getString(R.string.sms_alert_hidden)
        val spam = intent.getBooleanExtra(EXTRA_SPAM, false)
        val saved = intent.getStringExtra(EXTRA_NAME)
        bind(address, spam, null, saved)

        b.card.setOnClickListener { unlocked { open(address) } }

        job?.cancel()
        // The caller-ID server is asked only about unsaved phone numbers.
        if (saved != null || isBusiness(address) || !SmsAlertConfig.lookup(this)) return
        val c = container
        job = lifecycleScope.launch {
            val r = runCatching { c.lookupNumber(address)?.spamWarning(c.settings.callerId.warnSpam) }.getOrNull() ?: return@launch
            bind(address, spam || (r.spam && !SmsNotSpam.has(this@SmsAlertActivity, address)), r, r.contact?.name)
        }
    }

    private fun bind(address: String, spam: Boolean, r: LookupResult?, saved: String?) {
        val formatted = r?.info?.formatted ?: address
        val name = saved ?: r?.name?.takeIf { !spam }
        val business = isBusiness(address)
        fun color(id: Int) = ContextCompat.getColor(this, id)
        b.header.painter()?.fill = color(if (spam) R.color.sms_red else R.color.primary)
        b.headerTitle.setText(if (spam) R.string.sms_alert_spam_now else R.string.sms_alert_new_now)
        b.avatar.painter()?.fill = color(if (spam) R.color.danger_soft else R.color.av_blue_bg)
        b.avatarIcon.isVisible = spam
        b.avatarText.isVisible = !spam
        b.avatarText.text = initials(name ?: if (business) address else "").ifEmpty { "#" }
        b.avatar.photo(intent.getStringExtra(EXTRA_PHOTO).takeIf { !spam })
        b.name.text = name ?: formatted
        b.name.setTextColor(color(if (spam) R.color.danger else R.color.text))
        b.verified.isVisible = saved == null && name != null
        b.sub.text = when {
            spam -> getString(R.string.sms_likely_spam)
            saved != null -> formatted
            business -> getString(R.string.msg_p_business)
            name != null -> getString(R.string.sms_alert_not_in_contacts, bidi(formatted))
            else -> getString(R.string.sms_alert_not_saved)
        }
        chip(b.chipVerdict, if (spam) R.drawable.ic_alert_w22 else R.drawable.ic_check_w22,
            if (spam) getString(R.string.sms_likely_spam) else if (saved == null && name != null) getString(R.string.sms_alert_identified) else null,
            if (spam) R.color.danger_soft else R.color.soft, if (spam) R.color.on_danger_soft else R.color.on_soft)
        val unknown = getString(R.string.info_unknown)
        chip(b.chipType, R.drawable.ic_building_w22, r?.info?.lineType?.takeIf { !spam && it != unknown }, R.color.raised, R.color.text2)
        chip(b.chipPlace, R.drawable.ic_map_pin_w22, r?.location?.substringBefore(',')?.takeIf { it != unknown }, R.color.raised, R.color.text2)
        b.chips.isVisible = b.chipVerdict.root.isVisible || b.chipType.root.isVisible || b.chipPlace.root.isVisible
        b.spamTip.isVisible = spam
    }

    private fun chip(ch: SmsChipBinding, icon: Int, text: String?, bg: Int, fg: Int) {
        ch.root.isVisible = !text.isNullOrBlank()
        ch.root.painter()?.fill = ContextCompat.getColor(this, bg)
        ch.icon.setImageResource(icon)
        ch.icon.imageTintList = ContextCompat.getColorStateList(this, fg)
        ch.label.setTextColor(ContextCompat.getColor(this, fg))
        ch.label.text = text
    }

    /** The app on this sender's conversation (MainActivity routes [ACTION_OPEN_THREAD] to the SmsThread screen). */
    private fun open(address: String) = startActivity(
        Intent(this, MainActivity::class.java).setAction(ACTION_OPEN_THREAD).putExtra(EXTRA_THREAD_ADDRESS, address)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    )

    /** Runs [then] once the phone is unlocked (at once when it is not), then closes the card. */
    private fun unlocked(then: () -> Unit) {
        val km = getSystemService(KeyguardManager::class.java)
        if (!km.isKeyguardLocked) { then(); finish(); return }
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { then(); finish() }
        })
    }

    companion object {
        /** MainActivity action: open the SmsThread screen for [EXTRA_THREAD_ADDRESS] (thread resolved from the address). */
        const val ACTION_OPEN_THREAD = "com.contacts.phone.sms.call.blocker.SMS_THREAD"
        const val EXTRA_THREAD_ADDRESS = "sms_address"
        private const val EXTRA_ADDRESS = "address"
        private const val EXTRA_BODY = "body"
        private const val EXTRA_SPAM = "spam"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_PHOTO = "photo"

        /** [saved]: the contact this sender is saved as, if any. */
        fun intent(c: Context, address: String, body: String, spam: Boolean, saved: ContactRef? = null) = Intent(c, SmsAlertActivity::class.java)
            .putExtra(EXTRA_ADDRESS, address).putExtra(EXTRA_BODY, body).putExtra(EXTRA_SPAM, spam)
            .putExtra(EXTRA_NAME, saved?.name).putExtra(EXTRA_PHOTO, saved?.photo)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    }
}
