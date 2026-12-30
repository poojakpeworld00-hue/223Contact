package com.contacts.phone.sms.call.blocker.call

import com.contacts.phone.sms.call.blocker.ui.common.bidi
import com.contacts.phone.sms.call.blocker.ui.common.showOverLock
import com.contacts.phone.sms.call.blocker.ui.common.hideNavigationBar
import android.content.Context
import android.content.Intent
import com.contacts.phone.sms.call.blocker.data.local.syncUserSource
import io.lighthouse.push.LightHouse
import io.lighthouse.push.extended.HandleOptions
import io.lighthouse.push.extended.LightHouseRichPush
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import androidx.activity.addCallback
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.contacts.phone.sms.call.blocker.MainActivity
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.databinding.CallActionBinding
import com.contacts.phone.sms.call.blocker.databinding.CallActivityAfterBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.model.LookupResult
import com.contacts.phone.sms.call.blocker.domain.model.NumberInfo
import com.contacts.phone.sms.call.blocker.domain.model.spamWarning
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.common.photo
import com.contacts.phone.sms.call.blocker.ui.lookup.numberFacts
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import com.contacts.phone.sms.call.blocker.ui.widget.up
import kotlinx.coroutines.launch

/** AfterCall artboard: the call-back screen shown when a call ends (opened by [CallReceiver]). */
private val QUOTES = listOf(
    R.string.call_quote_1 to "Benjamin Franklin",
    R.string.call_quote_2 to "Nelson Mandela",
    R.string.call_quote_3 to "Robert Frost",
    R.string.call_quote_4 to "Theodore Roosevelt",
    R.string.call_quote_5 to "Leonardo da Vinci",
)

class AfterCallActivity : AppCompatActivity() {
    private lateinit var b: CallActivityAfterBinding
    private lateinit var number: String
    private var result: LookupResult? = null

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.hideNavigationBar()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val bars = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        window.hideNavigationBar()
        super.onCreate(savedInstanceState)
        // Locked phone: shown over the lock screen (and wakes it), so the call-back screen is seen without a notification.
        showOverLock()
        if (handleRichPush()) return
        if (savedInstanceState == null && com.contacts.phone.sms.call.blocker.notify.Migration.openAtCallEnd(this)) return finish()
        number = intent.getStringExtra(EXTRA_NUMBER) ?: return finish()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (savedInstanceState == null) com.contacts.phone.sms.call.blocker.Analytics.log(this, "aftercall_open", "type" to intent.getStringExtra(EXTRA_TYPE))

        b = CallActivityAfterBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBars()
        if (savedInstanceState == null) com.contacts.phone.sms.call.blocker.notify.Migration.prompt(this, com.contacts.phone.sms.call.blocker.notify.Migration.Where.CALL_END)
        val type = intent.getStringExtra(EXTRA_TYPE).orEmpty()

        action(b.actCall, R.drawable.ic_phone, R.string.call_back) { Intents.call(this, number); finish() }
        action(b.actMessage, R.drawable.ic_message, R.string.call_message) { Intents.sms(this, number) }
        action(b.actSave, R.drawable.ic_user_plus, R.string.call_save) { Intents.save(this, number) }
        action(b.actBlock, R.drawable.ic_block, R.string.call_block) { toggleBlock() }
        b.actBlock.circle.painter()?.fill = ContextCompat.getColor(this, R.color.danger_soft)
        b.actBlock.icon.imageTintList = ContextCompat.getColorStateList(this, R.color.on_danger_soft)
        b.report.setOnClickListener {
            if (container.blocks.block(number)) toast(R.string.call_reported) else toast(R.string.call_cant_block)
            renderBlock()
        }
        // Open app: the caller card leads into the app (missed calls straight to the Missed filter).
        b.hero.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java).setAction(if (type == CallReceiver.TYPE_MISSED) MainActivity.MISSED else Intent.ACTION_MAIN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        }

        bind(null, null)
        renderBlock()
        // The screen's one ad (reference AfterCallAd): native and banner take turns per RC after_call.type.
        AfterCallConfig.markShown(this)
        val adKind = AfterCallConfig.nextAd(this).also { AfterCallConfig.markAd(this, it) }
        if (adKind == "n") {
            val d = resources.displayMetrics.density
            b.ad.background = LayerDrawable(arrayOf(ColorDrawable(ContextCompat.getColor(this, R.color.line)), ColorDrawable(ContextCompat.getColor(this, R.color.surface))))
                .apply { setLayerInset(1, 0, d.toInt().coerceAtLeast(1), 0, 0) }
            b.ad.setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (14 * d).toInt())
        }
        LightHouse.resolveAttribution { syncUserSource(this, it); if (!isFinishing && !isDestroyed) Ads.start(this) }
        AdSlots.afterCallAd(this, b.ad, adKind, "", "", AfterCallConfig.bannerMaxH(this))
        // Back runs RC inapp_flow.AfterCallActivity.on_back (falls back to default.on_back), then closes.
        onBackPressedDispatcher.addCallback(this) { Ads.back(this@AfterCallActivity, "AfterCallActivity") { finish() } }
        thought()
        if (savedInstanceState == null) { b.card.up(0); b.facts.up(80); b.thought.up(120); b.ad.up(160) }
        val c = container
        lifecycleScope.launch {
            val info = runCatching { c.numberInfo(number) }.getOrNull()
            bind(info, null)
            result = runCatching { c.lookupNumber(number)?.spamWarning(c.settings.callerId.warnSpam) }.getOrNull()
            result?.let { bind(it.info, it) }
        }
    }

    private fun bind(info: NumberInfo?, r: LookupResult?) {
        val formatted = info?.formatted ?: number
        val name = r?.name
        val place = (r?.location ?: info?.location)?.takeIf { it != getString(R.string.info_unknown) }
            ?: info?.e164?.let { numberFacts(it).country }?.takeIf { it != "—" }
        b.name.text = name ?: formatted
        b.avatar.text = initials(name ?: "")
        b.avatar.photo(r?.contact?.photo)
        b.sub.text = when {
            name != null && place != null -> getString(R.string.call_number_place, bidi(formatted), place)
            name != null -> formatted
            else -> place.orEmpty()
        }
        b.sub.isVisible = b.sub.text.isNotEmpty()
        b.unsaved.isVisible = r != null && r.contact == null
        b.actSave.root.isVisible = r?.contact == null
        val spam = r?.spam == true
        b.verdictCircle.painter()?.fill = ContextCompat.getColor(this, if (spam) R.color.danger_soft else R.color.soft)
        b.verdictIcon.setImageResource(if (spam) R.drawable.ic_alert else R.drawable.ic_shield_check)
        b.verdictIcon.imageTintList = ContextCompat.getColorStateList(this, if (spam) R.color.on_danger_soft else R.color.on_soft)
        b.verdictTitle.setText(if (spam) R.string.call_spam_reports else R.string.call_no_spam)
    }

    private fun action(a: CallActionBinding, icon: Int, label: Int, onClick: () -> Unit) {
        a.icon.setImageResource(icon)
        a.label.setText(label)
        a.root.contentDescription = getString(label)
        a.root.setOnClickListener { onClick() }
    }

    private fun toggleBlock() {
        val blocks = container.blocks
        when {
            blocks.isBlocked(number) -> { blocks.unblock(number); toast(R.string.call_unblocked_toast) }
            blocks.block(number) -> toast(R.string.call_blocked_toast)
            else -> toast(R.string.call_cant_block)
        }
        renderBlock()
    }

    private fun renderBlock() {
        val blocked = container.blocks.isBlocked(number)
        b.actBlock.label.setText(if (blocked) R.string.call_unblock else R.string.call_block)
        b.report.isVisible = !blocked
    }

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

    private var quoteShift = 0
    private var sharedPending = false

    /** Design "ThoughtShared": the dark note fades in at the bottom for 3.5 s. */
    private fun sharedNote() {
        val n = b.sharedNote
        n.animate().cancel()
        n.isVisible = true
        n.animate().alpha(1f).setDuration(200).withEndAction {
            n.animate().alpha(0f).setStartDelay(3500).setDuration(250).withEndAction { n.isVisible = false }
        }
    }

    /**
     * Designs "AfterCallThought" / "AfterCallThemes": one quote a day ("Another" steps on) on the picked theme's gradient,
     * 8 theme dots (saved, Blue by default); hidden if it would sit under the ad.
     */
    private fun thought() {
        val prefs = getSharedPreferences("after_call_ui", Context.MODE_PRIVATE)
        val d = resources.displayMetrics.density
        // name, gradient, dark text (light themes).
        val themes = listOf(
            Triple(R.string.call_theme_blue, "linear:135:#3AA0FF@0,#0A84FF@0.45,#0A5BC0@1", false),
            Triple(R.string.call_theme_emerald, "linear:135:#34D399@0,#059669@0.6,#065F46@1", false),
            Triple(R.string.call_theme_forest, "linear:135:#4D7C0F@0,#166534@0.6,#14532D@1", false),
            Triple(R.string.call_theme_light, "linear:135:#FFFFFF@0,#EEF4FB@1", true),
            Triple(R.string.call_theme_midnight, "linear:135:#1E293B@0,#0B1220@0.7,#0B1220@1", false),
            Triple(R.string.call_theme_mint, "linear:135:#D1FAE5@0,#A7F3D0@1", true),
            Triple(R.string.call_theme_sunset, "linear:135:#FDBA74@0,#F97316@0.5,#BE185D@1", false),
            Triple(R.string.call_theme_teal, "linear:135:#2DD4BF@0,#0D9488@0.6,#115E59@1", false),
        )
        var pick = prefs.getInt("quote_theme", 0).coerceIn(themes.indices)
        val ring = 0xFF0A84FF.toInt()
        val hair = 0x1F0B1B2E
        val dots = themes.mapIndexed { i, (name, grad, _) ->
            if (i > 0) b.swatches.addView(android.view.View(this), android.widget.LinearLayout.LayoutParams(0, 1, 1f))
            com.contacts.phone.sms.call.blocker.ui.widget.BoxFrame(this).also { f ->
                f.painter()?.oval = true
                f.contentDescription = getString(name)
                val dot = com.contacts.phone.sms.call.blocker.ui.widget.BoxView(this).apply { painter()?.apply { oval = true; gradient = grad } }
                f.addView(dot, android.widget.FrameLayout.LayoutParams((30 * d).toInt(), (30 * d).toInt(), android.view.Gravity.CENTER))
                b.swatches.addView(f, android.widget.LinearLayout.LayoutParams((38 * d).toInt(), (38 * d).toInt()))
            }
        }
        fun paint() {
            val (_, grad, light) = themes[pick]
            b.quotePanel.painter()?.gradient = grad
            b.quotePanel.painter()?.stroke = if (light) ContextCompat.getColor(this, R.color.line) else 0
            b.quotePanel.painter()?.strokeW = if (light) d else 0f
            val fg = if (light) ContextCompat.getColor(this, R.color.text) else android.graphics.Color.WHITE
            b.thoughtIcon.imageTintList = android.content.res.ColorStateList.valueOf(fg)
            listOf(b.thoughtTitle, b.quote, b.author).forEach { it.setTextColor(fg) }
            dots.forEachIndexed { i, f ->
                val on = i == pick
                f.painter()?.stroke = if (on) ring else 0
                f.painter()?.strokeW = if (on) 2 * d else 0f
                (f.getChildAt(0) as com.contacts.phone.sms.call.blocker.ui.widget.BoxView).painter()?.apply { stroke = if (on) 0 else hair; strokeW = if (on) 0f else d }
                f.isSelected = on
            }
        }
        fun quote(): Pair<String, String> {
            val q = QUOTES[((System.currentTimeMillis() / 86_400_000L + quoteShift) % QUOTES.size).toInt()]
            return getString(q.first) to q.second
        }
        fun showQuote() {
            val (text, by) = quote()
            b.quote.text = getString(R.string.call_quote_display, text)
            b.author.text = getString(R.string.call_quote_author, by)
        }
        dots.forEachIndexed { i, v -> v.setOnClickListener { pick = i; prefs.edit().putInt("quote_theme", i).apply(); paint() } }
        b.quoteNext.setOnClickListener { quoteShift++; showQuote(); b.quote.up(0, 6f, 280); b.author.up(0, 6f, 280) }
        b.quoteShare.setOnClickListener {
            val (text, by) = quote()
            // Only the quote and author are shared, no call or contact details.
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, getString(R.string.call_share_quote, text, by))
            Intents.open(this, Intent.createChooser(send, null))
            // Shown when the share sheet closes, not under it.
            sharedPending = true
        }
        paint()
        showQuote()
        // The ad sits at the bottom over the screen: the page scrolls above it instead of hiding the card.
        b.ad.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val pad = if (b.ad.isVisible) bottom - top else 0
            if (b.scroll.paddingBottom != pad) b.scroll.post { b.scroll.setPadding(0, 0, 0, pad) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleRichPush()
    }

    private fun handleRichPush(): Boolean {
        val handle = LightHouseRichPush.handle(
            this,
            HandleOptions(
                hideViews = listOf(findViewById(android.R.id.content)),
                finishHostOnClose = true
            )
        ) ?: return LightHouseRichPush.shouldHandle(intent)
        if (!handle.isShowing) finish()
        return true
    }

    override fun onResume() { super.onResume(); isActive = true; openedOther = false; if (sharedPending) { sharedPending = false; sharedNote() } }
    override fun onPause() { super.onPause(); isActive = false }

    /** Every close also drops the task, so no Recents card is left behind. */
    override fun finish() = finishAndRemoveTask()

    /** Home or Recents: the call-back screen closes instead of lingering over the launcher. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Our own launches (Share, call, SMS) also give a leave hint: only a real Home / Recents closes the screen.
        if (!openedOther && !isFinishing) finish()
    }

    // Set while this screen opens another app (call, SMS, save), so coming back to it still works.
    private var openedOther = false

    override fun startActivity(intent: Intent, options: Bundle?) {
        openedOther = true
        super.startActivity(intent, options)
    }

    /** Recents on some phones (Samsung) gives no leave hint: hidden by anything but our own launch, it closes too. */
    override fun onStop() {
        super.onStop()
        if (!openedOther && !isFinishing && !isChangingConfigurations) finish()
        openedOther = false
    }

    companion object {
        @Volatile var isActive = false
        private const val EXTRA_NUMBER = "number"
        private const val EXTRA_TYPE = "type"
        private const val EXTRA_SECONDS = "seconds"

        /** The screen is about to open. The reference app held App Open ads meanwhile; this app has none. */
        fun expect() = Unit

        fun intent(ctx: Context, number: String, type: String, seconds: Int): Intent =
            Intent(ctx, AfterCallActivity::class.java).putExtra(EXTRA_NUMBER, number).putExtra(EXTRA_TYPE, type).putExtra(EXTRA_SECONDS, seconds)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

        /** "Missed call", "Call ended · 4:12" (the design's pill), "Call ended". */
        fun label(ctx: Context, type: String, seconds: Int): String = when {
            type == CallReceiver.TYPE_MISSED -> ctx.getString(R.string.call_missed)
            seconds > 0 -> ctx.getString(R.string.call_ended_with_duration, "%d:%02d".format(seconds / 60, seconds % 60))
            else -> ctx.getString(R.string.call_ended)
        }
    }
}
