package com.contacts.phone.sms.call.blocker.ui.common

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.doOnAttach
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

/**
 * Screens draw edge to edge (the design's hero bands reach under the status bar). Pads this view by the system bars
 * (and the keyboard) on top of the padding it already has; [top]/[bottom] false leaves that side to the layout.
 */
fun View.applySystemBars(top: Boolean = true, bottom: Boolean = true) {
    val l = paddingLeft; val t = paddingTop; val r = paddingRight; val b = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val i = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        v.updatePadding(left = l + i.left, top = t + if (top) i.top else 0, right = r + i.right, bottom = b + if (bottom) i.bottom else 0)
        insets
    }
    // Views added later (pager pages, list rows) ask again once attached, or they never get the insets.
    if (isAttachedToWindow) ViewCompat.requestApplyInsets(this) else doOnAttach { ViewCompat.requestApplyInsets(it) }
}
