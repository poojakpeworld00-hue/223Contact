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
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.lifecycleScope
import com.contacts.phone.sms.call.blocker.MainActivity
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.databinding.CallActionBinding
import com.contacts.phone.sms.call.blocker.databinding.CallActivityAfterBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeCallRowBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.model.CallFilter
import com.contacts.phone.sms.call.blocker.domain.model.LookupResult
import com.contacts.phone.sms.call.blocker.domain.model.NumberInfo
import com.contacts.phone.sms.call.blocker.domain.model.spamWarning
import com.contacts.phone.sms.call.blocker.domain.usecase.FilterCallsUseCase
import com.contacts.phone.sms.call.blocker.ui.block.BlockUi
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.common.photo
import com.contacts.phone.sms.call.blocker.ui.lookup.numberFacts
import com.contacts.phone.sms.call.blocker.ui.home.bindCall
import com.contacts.phone.sms.call.blocker.ui.home.rows
import com.contacts.phone.sms.call.blocker.ui.widget.BoxFrame
import com.contacts.phone.sms.call.blocker.ui.widget.BoxView
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import com.contacts.phone.sms.call.blocker.ui.widget.up
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Thoughts with their author; null = a proverb. */
private val QUOTES = listOf(
    R.string.call_quote_1 to "Benjamin Franklin",
    R.string.call_quote_2 to "Nelson Mandela",
    R.string.call_quote_3 to "Robert Frost",
    R.string.call_quote_4 to "Theodore Roosevelt",
    R.string.call_quote_5 to "Leonardo da Vinci",
    R.string.call_quote_6 to "Lao Tzu",
    R.string.call_quote_7 to "Virgil",
    R.string.call_quote_8 to "Cicero",
    R.string.call_quote_9 to "Benjamin Franklin",
    R.string.call_quote_10 to "Benjamin Franklin",
    R.string.call_quote_11 to "Aesop",
    R.string.call_quote_12 to "Aesop",
    R.string.call_quote_13 to "Francis Bacon",
    R.string.call_quote_14 to "Ralph Waldo Emerson",
    R.string.call_quote_15 to "John Keats",
    R.string.call_quote_16 to "Percy Shelley",
    R.string.call_quote_17 to "Franklin D. Roosevelt",
    R.string.call_quote_18 to null,
    R.string.call_quote_19 to null,
    R.string.call_quote_20 to null,
    R.string.call_quote_21 to null,
    R.string.call_quote_22 to null,
    R.string.call_quote_23 to null,
    R.string.call_quote_24 to null,
    R.string.call_quote_25 to null,
    R.string.call_quote_26 to null,
    R.string.call_quote_27 to null,
    R.string.call_quote_28 to null,
    R.string.call_quote_29 to null,
    R.string.call_quote_30 to null,
    R.string.call_quote_31 to null,
    R.string.call_quote_32 to null,
    R.string.call_quote_33 to null,
    R.string.call_quote_34 to null,
    R.string.call_quote_35 to null,
    R.string.call_quote_36 to null,
    R.string.call_quote_37 to null,
    R.string.call_quote_38 to null,
    R.string.call_quote_39 to null,
    R.string.call_quote_40 to null,
    R.string.call_quote_41 to null,
    R.string.call_quote_42 to null,
    R.string.call_quote_43 to null,
    R.string.call_quote_44 to null,
    R.string.call_quote_45 to null,
    R.string.call_quote_46 to null,
    R.string.call_quote_47 to null,
    R.string.call_quote_48 to null,
    R.string.call_quote_49 to null,
    R.string.call_quote_50 to null,
)

private const val HAIR = 0x1F0B1B2E

/** AppCallSameUpar artboard: the call-back screen shown when a call ends (opened by [CallReceiver]). */
class AfterCallActivity : AppCompatActivity() {
    private lateinit var b: CallActivityAfterBinding
    private lateinit var number: String
    private var result: LookupResult? = null
    private var heroGrad = ""
    private var heroLight = false

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        window.hideNavigationBar()
        if (::b.isInitialized) recents() // also after an unlock, which may bring no onResume
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val bars = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        CallAlert.cancel(this, CallAlert.ENDED)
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
        b.actCall.circle.painter()?.fill = ContextCompat.getColor(this, R.color.primary)
        b.actCall.icon.imageTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
        b.actBlock.circle.painter()?.fill = ContextCompat.getColor(this, R.color.danger_soft)
        b.actBlock.icon.imageTintList = ContextCompat.getColorStateList(this, R.color.on_danger_soft)
        // Open app: the caller card leads into the app (missed calls straight to the Missed filter).
        b.hero.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java).setAction(if (type == CallReceiver.TYPE_MISSED) MainActivity.MISSED else Intent.ACTION_MAIN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        }

        bind(null, null, waiting = true)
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
        Ads.ahead(this, "AfterCallActivity")
        // Back runs RC inapp_flow.AfterCallActivity.on_back (falls back to default.on_back), then closes.
        onBackPressedDispatcher.addCallback(this) { Ads.back(this@AfterCallActivity, "AfterCallActivity") { finish() } }
        thought(fresh = savedInstanceState == null)
        if (savedInstanceState == null) CallerOverlay.pill(b.hero, b.avatar, b.texts, b.ring) else b.ring.alpha = 0f
        if (savedInstanceState == null) { b.card.up(40); b.facts.up(80); b.thought.up(120); b.ad.up(160) }
        val c = container
        lifecycleScope.launch {
            val info = runCatching { c.numberInfo(number) }.getOrNull()
            bind(info, null, waiting = true)
            result = runCatching { c.lookupNumber(number)?.spamWarning(c.settings.callerId.warnSpam) }.getOrNull()
            if (isActive) bind(result?.info ?: info, result)
        }
    }

    /** [waiting]: the name is still being looked up, so a shimmer stands in for it above the number. */
    private fun bind(info: NumberInfo?, r: LookupResult?, waiting: Boolean = false) {
        val formatted = info?.formatted ?: number
        val name = r?.name
        val place = (r?.location ?: info?.location)?.takeIf { it != getString(R.string.info_unknown) }
            ?: info?.e164?.let { numberFacts(it).country }?.takeIf { it != "—" }
        b.name.text = name ?: formatted
        b.name.isVisible = !waiting
        b.nameWait.isVisible = waiting
        val spam = r?.spam == true
        b.avatar.text = if (spam && name == null) "!" else initials(name ?: "")
        b.avatar.photo(r?.contact?.photo)
        b.sub.text = when {
            (name != null || waiting) && place != null -> getString(R.string.call_number_place, bidi(formatted), place)
            name != null || waiting -> formatted
            else -> place.orEmpty()
        }
        b.sub.isVisible = b.sub.text.isNotEmpty()
        b.unsaved.isVisible = r != null && r.contact == null
        b.actSave.root.isVisible = r?.contact == null
        b.avatar.setTextColor(ContextCompat.getColor(this, if (spam) R.color.call_av_spam else R.color.call_av_fg))
        paintHero()
        b.facts.isVisible = spam
    }

    /** The caller box in the theme picked in the Thought card; a spam caller stays red. */
    private fun paintHero() {
        val spam = result?.spam == true
        val light = heroLight && !spam
        val ink = if (light) 0xFF0B1B2E.toInt() else android.graphics.Color.WHITE
        b.hero.painter()?.apply {
            gradient = if (spam) getString(R.string.call_grad_spam) else heroGrad
            stroke = if (light) HAIR else 0
            strokeW = if (light) resources.displayMetrics.density else 0f
        }
        b.avatar.painter()?.apply { stroke = if (light) HAIR else 0; strokeW = if (light) resources.displayMetrics.density else 0f }
        listOf(b.name, b.sub, b.unsavedText).forEach { it.setTextColor(ink) }
        b.nameWait.base = if (light) HAIR else ContextCompat.getColor(this, R.color.call_name_wait)
        b.unsavedIcon.imageTintList = android.content.res.ColorStateList.valueOf(ink)
    }

    private fun action(a: CallActionBinding, icon: Int, label: Int, onClick: () -> Unit) {
        a.icon.setImageResource(icon)
        a.label.setText(label)
        a.root.contentDescription = getString(label)
        a.root.setOnClickListener { onClick() }
    }

    private var recentsJob: Job? = null

    /** The last calls under the Thought card, grouped as in Recents. Never over the lock screen: anyone holding the phone could read them. */
    private fun recents() {
        recentsJob?.cancel()
        if (CallerOverlay.locked(this) || !container.callLogRepo.hasAccess) { b.recents.isVisible = false; return }
        recentsJob = lifecycleScope.launch {
            // 60 newest: enough for 10 rows after repeated calls fold into one.
            val calls = runCatching { FilterCallsUseCase()(container.callLogRepo.calls(limit = 60), CallFilter.All) }.getOrDefault(emptyList())
                .filter { it.number.isNotBlank() }.take(10)
            if (CallerOverlay.locked(this@AfterCallActivity)) return@launch
            val d = resources.displayMetrics.density
            b.recentRows.rows(calls.size, { i, p -> HomeCallRowBinding.inflate(i, p, false).apply {
                // The Recents row, a size smaller for this screen.
                row.background = null
                row.setPadding((12 * d).toInt(), (7 * d).toInt(), (12 * d).toInt(), (7 * d).toInt())
                rowAvatar.root.updateLayoutParams { width = (36 * d).toInt(); height = width }
                rowAvatar.avText.textSize = 13f
                rowRule.updateLayoutParams<LinearLayout.LayoutParams> { marginStart = (62 * d).toInt() }
                rowName.textSize = 14.5f
                rowMeta.textSize = 12f
            } }) { r, i ->
                r.bindCall(calls[i], rule = i > 0)
                r.rowCall.setOnClickListener { Intents.call(this@AfterCallActivity, calls[i].number); finish() }
            }
            val first = !b.recents.isVisible
            b.recents.isVisible = calls.isNotEmpty()
            if (first) b.recents.up()
        }
    }

    private fun toggleBlock() {
        val blocks = container.blocks
        when {
            blocks.isBlocked(number) -> { blocks.unblock(number); toast(R.string.call_unblocked_toast) }
            blocks.problem(number) != null -> toast(R.string.call_cant_block)
            else -> return BlockUi.gate(this, this) { blocks.block(number); toast(R.string.call_blocked_toast); renderBlock() }
        }
        renderBlock()
    }

    private fun renderBlock() {
        val blocked = container.blocks.isBlocked(number)
        BlockUi.paint(blocked, b.actBlock.icon, null, b.actBlock.circle)
        b.actBlock.label.setText(if (blocked) R.string.call_unblock else R.string.call_block)
    }

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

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
     * One quote beside a bar in the picked theme (8 dots; saved, Blue by default), which also colours the caller box. Every call shows the next one ([fresh]) and
     * "Another" steps on, so none comes back before all have been seen.
     */
    private fun thought(fresh: Boolean) {
        val prefs = getSharedPreferences("after_call_ui", Context.MODE_PRIVATE)
        val d = resources.displayMetrics.density
        // name, gradient, light (needs an outline on the card).
        val themes = listOf(
            Triple(R.string.call_theme_blue, "linear:135:#3AA0FF@0,#0A84FF@0.45,#0A5BC0@1", false),
            Triple(R.string.call_theme_emerald, "linear:135:#34D399@0,#059669@0.6,#065F46@1", false),
            Triple(R.string.call_theme_forest, "linear:135:#4D7C0F@0,#166534@0.6,#14532D@1", false),
            Triple(R.string.call_theme_light, "linear:135:#FFFFFF@0,#EEF4FB@1", true),
            Triple(R.string.call_theme_midnight, "linear:135:#1E293B@0,#0B1220@0.7,#0B1220@1", false),
            Triple(R.string.call_theme_mint, "linear:135:#D1FAE5@0,#A7F3D0@1", true),
            Triple(R.string.call_theme_sunset, "linear:135:#FDBA74@0,#EA580C@0.5,#BE185D@1", false),
            Triple(R.string.call_theme_teal, "linear:135:#2DD4BF@0,#0D9488@0.6,#115E59@1", false),
        )
        var pick = prefs.getInt("quote_theme", 0).coerceIn(themes.indices)
        lateinit var paint: () -> Unit
        val rings = themes.mapIndexed { i, (name, grad, _) ->
            val dot = BoxView(this).apply { painter()?.apply { oval = true; gradient = grad; stroke = HAIR; strokeW = d } }
            val ring = BoxFrame(this).apply {
                painter()?.oval = true
                addView(dot, FrameLayout.LayoutParams((20 * d).toInt(), (20 * d).toInt(), Gravity.CENTER))
            }
            val touch = FrameLayout(this).apply {
                contentDescription = getString(name)
                setOnClickListener { pick = i; prefs.edit().putInt("quote_theme", i).apply(); paint() }
                addView(ring, FrameLayout.LayoutParams((28 * d).toInt(), (28 * d).toInt(), Gravity.CENTER))
            }
            b.swatches.addView(touch, LinearLayout.LayoutParams(0, (38 * d).toInt(), 1f))
            ring
        }
        paint = {
            val (_, grad, light) = themes[pick]
            // From the middle colour on: white text is hard to read on a gradient's pale start.
            heroGrad = if (light) grad else "linear:120:" + grad.substringAfter(',').substringBefore('@') + "@0," + grad.substringAfterLast(',')
            heroLight = light
            paintHero()
            b.quoteBar.painter()?.apply { gradient = grad; stroke = if (light) ContextCompat.getColor(this@AfterCallActivity, R.color.text2) else 0; strokeW = if (light) d else 0f }
            rings.forEachIndexed { i, r ->
                val on = i == pick
                r.painter()?.apply { stroke = if (on) ContextCompat.getColor(this@AfterCallActivity, R.color.primary) else 0; strokeW = if (on) 2 * d else 0f }
                (r.parent as View).isSelected = on
            }
        }
        fun at() = prefs.getInt("quote_at", -1)
        fun step() = prefs.edit().putInt("quote_at", (at() + 1) % QUOTES.size).apply()
        fun quote() = QUOTES[at().coerceIn(QUOTES.indices)].let { (text, by) -> getString(text) to (by ?: getString(R.string.call_quote_proverb)) }
        fun showQuote() {
            val (text, by) = quote()
            b.quote.text = getString(R.string.call_quote_display, text)
            b.author.text = getString(R.string.call_quote_author, by)
        }
        b.quoteNext.setOnClickListener { step(); showQuote(); b.quote.up(0, 6f, 280); b.author.up(0, 6f, 280) }
        b.quoteShare.setOnClickListener {
            val (text, by) = quote()
            // Only the quote and author are shared, no call or contact details.
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, getString(R.string.call_share_quote, text, by))
            Intents.open(this, Intent.createChooser(send, null))
            // Shown when the share sheet closes, not under it.
            sharedPending = true
        }
        if (fresh) step()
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

    private val taps = com.contacts.phone.sms.call.blocker.ui.common.TapLog { window.decorView }
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean { taps.on(e); return super.dispatchTouchEvent(e) }

    /** Every close also drops the task, so no Recents card is left behind. */
    override fun finish() = finishAndRemoveTask()

    /** Home or Recents: the call-back screen closes instead of lingering over the launcher. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Our own launches (Share, call, SMS) also give a leave hint: only a real Home / Recents closes the screen.
        if (!openedOther && !isFinishing) finish()
    }

    // Set while this screen opens another app (call, SMS, save, the caller ID popup), so coming back to it still works.
    private var openedOther = false

    /**
     * Every launch passes here, startActivity too. Other apps open in their own task, not in this one (hidden from Recents);
     * a launch that waits for an answer (the caller ID popup) must stay in this task, or Android cancels it.
     */
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        openedOther = true
        if (requestCode < 0) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        super.startActivityForResult(intent, requestCode, options)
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

        @Volatile private var expectUntil = 0L

        /** The screen is about to open (a call just ended): no App Open ad meanwhile, for a minute at most. */
        fun expect() { expectUntil = android.os.SystemClock.elapsedRealtime() + 60_000L }
        val coming get() = isActive || android.os.SystemClock.elapsedRealtime() < expectUntil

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
