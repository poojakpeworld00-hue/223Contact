package com.contacts.phone.sms.call.blocker.ads

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.contacts.phone.sms.call.blocker.AppLocale
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.google.android.gms.ads.nativead.NativeAd
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A full-screen ad of our own: a Google native ad (`fullscreen_native` step) or a house ad (interstitial fallback).
 * Close appears after `custom_inter_close_sec` (default 3); Back works only once Close is there.
 */
class AdScreenActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    companion object {
        private var pendingNative: NativeAd? = null
        private var pendingHouse: House? = null
        private var onClosed: ((Boolean) -> Unit)? = null

        fun native(activity: Activity, ad: NativeAd, unit: String, placement: String, done: (Boolean) -> Unit) {
            ad.setOnPaidEventListener { Revenue.paid(activity, it, "native", unit, ad.responseInfo, placement) }
            launch(activity, done) { pendingNative = ad }
        }

        fun house(activity: Activity, done: (Boolean) -> Unit) {
            val h = HouseAds.pick(activity, "fullscreen") ?: return done(false)
            launch(activity, done) { pendingHouse = h }
        }

        private fun launch(activity: Activity, done: (Boolean) -> Unit, set: () -> Unit) {
            onClosed?.invoke(false)
            set()
            onClosed = done
            activity.startActivity(Intent(activity, AdScreenActivity::class.java))
        }
    }

    private var native: NativeAd? = null
    /** "native" or "house" once something is on screen, for `ad_close`. */
    private var shown: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        native = pendingNative.also { pendingNative = null }
        val house = pendingHouse.also { pendingHouse = null }
        // Recreated after the process died: nothing to show.
        if (native == null && house == null) return finish()
        Ads.showing = true
        shown = if (native != null) "native" else "house"
        val closeSec = AdConfig.int(this, "custom_inter_close_sec", 3).coerceIn(0, 15)
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        val countdown = TextView(this).apply {
            textSize = 13f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(context, R.color.text2))
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val close = ImageView(this).apply {
            setImageResource(R.drawable.ic_close)
            imageTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.text))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(ContextCompat.getColor(context, R.color.surface)) }
            setPadding(dp(10), dp(10), dp(10), dp(10))
            contentDescription = getString(R.string.ads_close_ad)
            setOnClickListener { finish() }
            isVisible = false
        }
        val top = LinearLayout(this).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            addView(countdown, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(close, LinearLayout.LayoutParams(dp(44), dp(44)))
        }
        val body = FrameLayout(this)
        val content = native?.let { AdSlots.nativeView(this, it, "big") } ?: AdSlots.houseView(this, house!!, big = true) { HouseAds.open(this, house, "fullscreen") }
        body.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.ground))
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(top, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(body, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
        setContentView(root)
        root.applySystemBars()

        // Back is swallowed until Close shows.
        val block = object : OnBackPressedCallback(closeSec > 0) { override fun handleOnBackPressed() = Unit }
        onBackPressedDispatcher.addCallback(this, block)
        lifecycleScope.launch {
            var left = closeSec
            while (left > 0) {
                countdown.text = getString(R.string.ads_close_in, left)
                delay(1000); left--
            }
            countdown.isVisible = false
            close.isVisible = true
            block.isEnabled = false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!isFinishing) return
        Ads.showing = false
        Ads.lastFullClosedAt = SystemClock.elapsedRealtime()
        shown?.let { Ads.ev(this, "ad_close", it, "fullscreen") }
        native?.destroy()
        onClosed?.invoke(true)
        onClosed = null
    }
}
