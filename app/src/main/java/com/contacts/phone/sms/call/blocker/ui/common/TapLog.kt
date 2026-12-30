package com.contacts.phone.sms.call.blocker.ui.common

import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.R
import kotlin.math.abs

/**
 * `button_click` (screen, button) for every tap on a button, row or switch of a window: pass it that window's touch events.
 * [button] is the view's id in the layout, never its text (that may be a name or a number); the dial pad's keys are left out.
 * One event name for all of them, as Firebase stops at 500 names per app.
 */
class TapLog(private val root: () -> View) {
    private var x = 0f
    private var y = 0f

    fun on(e: MotionEvent) {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { x = e.x; y = e.y }
        if (e.actionMasked != MotionEvent.ACTION_UP || e.eventTime - e.downTime >= ViewConfiguration.getLongPressTimeout()) return
        val r = root()
        val slop = ViewConfiguration.get(r.context).scaledTouchSlop
        if (abs(e.x - x) > slop || abs(e.y - y) > slop) return
        runCatching { name(target(r, x.toInt(), y.toInt()) ?: return) }.getOrNull()?.let { Analytics.action(r.context, "button_click", "button" to it) }
    }

    /** The topmost clickable view under the finger. */
    private fun target(v: View, x: Int, y: Int): View? {
        val box = Rect()
        if (v.visibility != View.VISIBLE || v.id == R.id.kpPad || !v.getGlobalVisibleRect(box) || !box.contains(x, y)) return null
        if (v is ViewGroup) for (i in v.childCount - 1 downTo 0) target(v.getChildAt(i), x, y)?.let { return it }
        return v.takeIf { it.isClickable && it.isEnabled }
    }

    /** Its id, else that of the nearest parent with one (the rows of a list have none). */
    private fun name(v: View): String? = generateSequence(v) { it.parent as? View }.firstOrNull { it.id != View.NO_ID }?.let { it.resources.getResourceEntryName(it.id) }
}
