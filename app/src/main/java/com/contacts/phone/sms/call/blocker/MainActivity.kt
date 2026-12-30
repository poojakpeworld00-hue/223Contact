package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.ui.common.hideNavigationBar
import android.content.Intent
import com.contacts.phone.sms.call.blocker.data.local.syncUserSource
import io.lighthouse.push.LightHouse
import io.lighthouse.push.extended.LightHouseRichPush
import com.contacts.phone.sms.call.blocker.ads.Ads
import android.graphics.Rect
import android.os.Bundle
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.navigation.fragment.NavHostFragment
import com.contacts.phone.sms.call.blocker.databinding.ActivityMainBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import kotlin.math.abs

/** One activity; every screen is a fragment in res/navigation/nav_graph.xml. */
class MainActivity : AppCompatActivity() {
    /** Launcher shortcut / after-call link waiting for Home ([Nav.runAction]). */
    var action: String? = null
    /** Sender whose conversation [action] SmsAlertActivity.ACTION_OPEN_THREAD opens. */
    var smsAddress: String? = null

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.hideNavigationBar()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val dark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val bars = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        window.hideNavigationBar()
        super.onCreate(savedInstanceState)
        if (LightHouseRichPush.handleFromSplash(this, findViewById(android.R.id.content))) {
            LightHouse.resolveAttribution { syncUserSource(this, it) }
            return
        }
        // Installs that picked a language before it was always pinned: pin it now so dates and labels follow it.
        if (container.settings.onboarded && androidx.appcompat.app.AppCompatDelegate.getApplicationLocales().isEmpty)
            androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags(container.settings.language))
        window.decorView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        val b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        // Screens draw edge to edge; each pads its own content by the system bars (Insets.applySystemBars).
        if (savedInstanceState == null) { action = intent.action; smsAddress = intent.getStringExtra(com.contacts.phone.sms.call.blocker.sms.SmsAlertActivity.EXTRA_THREAD_ADDRESS) }
        if (savedInstanceState == null) { com.contacts.phone.sms.call.blocker.ui.common.Perms.newOpen(); Ads.onColdStart(this); logNotifOpen(intent) }
        val host = supportFragmentManager.findFragmentById(R.id.nav_host) as NavHostFragment
        // Set on every create: after a recreate (language change, theme, process death) setGraph restores the saved back stack;
        // without it the restored screens' next navigate() crashes with "You must call setGraph()".
        val graph = host.navController.navInflater.inflate(R.navigation.nav_graph)
        // After onboarding the splash is skipped.
        // The Uninstall shortcut's cold start keeps the splash (its uninstall look), like the reference.
        val uninstallStart = savedInstanceState == null && intent.action == UNINSTALL
        if (container.settings.onboarded && !uninstallStart) graph.setStartDestination(R.id.home)
        host.navController.setGraph(graph, null)
        // `<label>_open` for every screen of the graph; Home has no label, its tabs log their own. A recreate replays the current one: skipped.
        var replay = savedInstanceState != null
        host.navController.addOnDestinationChangedListener { _, to, _ -> if (!replay) to.label?.let { Analytics.log(this, "${it}_open") }; replay = false }
        // Splash skipped: its start-up work (Remote Config, consent, MobileAds) runs behind Home, like the reference quietStart.
        // On a recreate too: one that lands before the install source is known would leave the whole session without ads (each call runs once).
        if (container.settings.onboarded && !uninstallStart) {
            if (savedInstanceState == null) Analytics.log(this, "app_start", "cold" to true, "splash" to false, "ms" to (android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()))
            Ads.prefetch(this)
            LightHouse.resolveAttribution {
                syncUserSource(this, it)
                if (!isFinishing && !isDestroyed) { Ads.start(this); Ads.whenReadyOnce { com.contacts.phone.sms.call.blocker.ui.uninstall.UninstallFlow.syncShortcut(this) } }
            }
        }
    }

    private val taps = com.contacts.phone.sms.call.blocker.ui.common.TapLog { window.decorView }
    private var downY = 0f
    private var dragHides = false

    /** On every page: scrolling puts the keyboard away. A drag inside the text field itself moves its cursor, so it doesn't. */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        taps.on(e)
        val field = currentFocus as? EditText
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            downY = e.rawY
            val r = Rect()
            dragHides = field != null && ViewCompat.getRootWindowInsets(field)?.isVisible(WindowInsetsCompat.Type.ime()) == true &&
                !(field.getGlobalVisibleRect(r) && r.contains(e.x.toInt(), e.y.toInt()))
        } else if (dragHides && e.actionMasked == MotionEvent.ACTION_MOVE && abs(e.rawY - downY) > ViewConfiguration.get(this).scaledTouchSlop) {
            dragHides = false
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(window.decorView.windowToken, 0)
        }
        return super.dispatchTouchEvent(e)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        com.contacts.phone.sms.call.blocker.ui.common.Intents.onPermissionResult(this, requestCode)
    }

    /** The first-run splash is up: it shows its own ad. */
    val onSplash get() = (supportFragmentManager.primaryNavigationFragment as? NavHostFragment)?.navController?.currentDestination?.id == R.id.splash

    /** Every launch passes here, pickers and system pages too: leaving for another app is our own trip, no App Open on the way back. */
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        if (intent.component?.packageName != packageName) com.contacts.phone.sms.call.blocker.notify.OwnTrip.mark()
        super.startActivityForResult(intent, requestCode, options)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        action = intent.action
        smsAddress = intent.getStringExtra(com.contacts.phone.sms.call.blocker.sms.SmsAlertActivity.EXTRA_THREAD_ADDRESS)
        logNotifOpen(intent)
        Nav.runAction(this)
    }

    private fun logNotifOpen(i: Intent) {
        i.getStringExtra(EXTRA_NOTIF)?.let { Analytics.log(this, "notification_open", "type" to it, "channel" to "comeback") }
        i.removeExtra(EXTRA_NOTIF)
    }

    override fun onResume() {
        super.onResume()
        if (com.contacts.phone.sms.call.blocker.ui.block.CallBlocking.active(this)) Analytics.once(this, "default_app_set")
        Nav.runAction(this)
    }

    companion object {
        const val EXTRA_NOTIF = "notif_type"
        const val LOOKUP = "com.contacts.phone.sms.call.blocker.LOOKUP"
        const val NEW_CONTACT = "com.contacts.phone.sms.call.blocker.NEW_CONTACT"
        const val MISSED = "com.contacts.phone.sms.call.blocker.MISSED"
        const val UNINSTALL = "com.contacts.phone.sms.call.blocker.UNINSTALL"
        const val CALLER_ID = "com.contacts.phone.sms.call.blocker.CALLER_ID"
    }
}
