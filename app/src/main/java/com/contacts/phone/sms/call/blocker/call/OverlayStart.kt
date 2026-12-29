package com.contacts.phone.sms.call.blocker.call

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager

/**
 * Starts a screen from the background. Android 15+ lets a "Display over other apps" holder do that only while one of its
 * overlay windows is up, so a 1px invisible window is shown for the moment of the start.
 */
object OverlayStart {
    private const val SETTLE_MS = 300L

    fun start(c: Context, target: Intent, done: () -> Unit = {}) {
        val wm = c.getSystemService(WindowManager::class.java)
        val pixel = View(c.applicationContext)
        val added = Settings.canDrawOverlays(c) && runCatching {
            wm.addView(
                pixel,
                WindowManager.LayoutParams(
                    1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT,
                ),
            )
        }.isSuccess
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching { c.startActivity(target) }
            if (added) runCatching { wm.removeView(pixel) }
            done()
        }, if (added) SETTLE_MS else 0L)
    }
}
