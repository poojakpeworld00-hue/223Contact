package com.contacts.phone.sms.call.blocker.ui.common

import android.view.Window
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** The whole app runs without the system navigation bar; a swipe up from the bottom edge shows it for a moment. */
fun Window.hideNavigationBar() = WindowCompat.getInsetsController(this, decorView).run {
    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    hide(WindowInsetsCompat.Type.navigationBars())
}

/**
 * Portrait for a see-through activity. Its manifest says `behind`: Android 8.0 (API 26) crashes a translucent activity
 * that fixes its orientation, so the lock is set here on every other version.
 */
fun android.app.Activity.lockPortrait() {
    if (android.os.Build.VERSION.SDK_INT != android.os.Build.VERSION_CODES.O) requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
}

/** Shows this screen over the lock screen and wakes the phone. The setters are Android 8.1+; 8.0 has only the window flags. */
@Suppress("DEPRECATION")
fun android.app.Activity.showOverLock() {
    if (android.os.Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
    else window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
}
