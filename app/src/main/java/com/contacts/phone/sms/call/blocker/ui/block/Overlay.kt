package com.contacts.phone.sms.call.blocker.ui.block

import com.contacts.phone.sms.call.blocker.ui.common.hideNavigationBar
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import androidx.activity.ComponentDialog
import androidx.activity.addCallback
import androidx.core.view.WindowCompat
import androidx.core.view.doOnLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.widget.Ease

/**
 * Full-screen window for the design's dialog / bottom sheet: own scrim (fades 200 ms), dialog card scales .94→1 with a fade
 * (240 ms, cubic-bezier .2,.8,.2,1), sheet slides up from below (320 ms, same curve). Scrim tap and Back close it in reverse.
 * Dismissed with its [owner] so it never leaks the window.
 */
internal class Overlay(ctx: Context, private val owner: LifecycleOwner, root: View, private val scrim: View, private val panel: View, private val sheet: Boolean) {
    constructor(f: Fragment, root: View, scrim: View, panel: View, sheet: Boolean) : this(f.requireContext(), f.viewLifecycleOwnerLiveData.value ?: f, root, scrim, panel, sheet)

    private val dialog = object : ComponentDialog(ctx, R.style.BlkOverlay) {
        private val taps = com.contacts.phone.sms.call.blocker.ui.common.TapLog { window!!.decorView }
        override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean { taps.on(e); return super.dispatchTouchEvent(e) }
    }
    private var closing = false
    /** Runs when the user leaves it by the scrim or Back, not by one of its buttons. */
    var onCancel: () -> Unit = {}
    private val watch = object : DefaultLifecycleObserver { override fun onDestroy(owner: LifecycleOwner) = dialog.dismiss() }

    init {
        dialog.setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dialog.window?.let {
            it.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            WindowCompat.setDecorFitsSystemWindows(it, false)
            // Without resize the keyboard's height never reaches the insets and the field sits under the keyboard.
            @Suppress("DEPRECATION") it.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        // Sheet: nav bar (and keyboard) under its bottom padding; dialog: card placed below the status bar.
        (if (sheet) panel else panel.parent as View).applySystemBars(top = !sheet, bottom = true)
        scrim.setOnClickListener { cancel() }
        if (!sheet) (panel.parent as View).apply { // inside the dialog's scroller, which covers the scrim
            setOnClickListener { cancel() }
            // Typing on a small screen: the field and the buttons come up above the keyboard.
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> if (dialog.currentFocus is EditText) v.post { (v.parent as? ScrollView)?.scrollTo(0, v.height) } }
        }
        dialog.onBackPressedDispatcher.addCallback { cancel() }
        dialog.setOnDismissListener { owner.lifecycle.removeObserver(watch) }
        owner.lifecycle.addObserver(watch)
        scrim.alpha = 0f
        panel.alpha = 0f
        dialog.show()
        dialog.window?.hideNavigationBar()
        panel.doOnLayout {
            scrim.animate().alpha(1f).setDuration(200).setInterpolator(Ease.easeOut).start()
            if (sheet) {
                panel.alpha = 1f
                panel.translationY = panel.height.toFloat()
                panel.animate().translationY(0f).setDuration(320).setInterpolator(Ease.out).start()
            } else {
                panel.scaleX = .94f; panel.scaleY = .94f
                panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(Ease.out).start()
            }
        }
    }

    private fun cancel() { if (!closing) { close(); onCancel() } }

    /** Plays the exit, then dismisses and runs [after]. [holdMs]: the empty window stays that much longer, for something still drawn on it. */
    fun close(holdMs: Long = 0, after: () -> Unit = {}) {
        if (closing) return
        closing = true
        scrim.animate().alpha(0f).setDuration(200).setInterpolator(Ease.easeIn).start()
        val a = if (sheet) panel.animate().translationY(panel.height.toFloat()).setDuration(220)
        else panel.animate().alpha(0f).scaleX(.96f).scaleY(.96f).setDuration(160)
        a.setInterpolator(Ease.easeIn).withEndAction { if (holdMs == 0L) { dialog.dismiss(); after() } else scrim.postDelayed({ dialog.dismiss(); after() }, holdMs) }.start()
    }
}
