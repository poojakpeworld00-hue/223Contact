package com.contacts.phone.sms.call.blocker.ui.detail

import android.view.View
import androidx.core.view.isVisible
import com.contacts.phone.sms.call.blocker.databinding.DetFragmentBinding

/**
 * The contact's header stays on top while the page scrolls: the picture shrinks to the start side and the name, company and
 * chips move beside it, sideways in the first half and up all the way. A page too short to finish that just scrolls.
 */
internal class DetHeader(private val b: DetFragmentBinding) {
    init {
        b.scroll.setOnScrollChangeListener { _: View, _: Int, _: Int, _: Int, _: Int -> place() }
        b.content.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place() }
        b.scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place() }
    }

    private fun place() {
        val d = b.root.resources.displayMetrics.density
        val pad = 20 * d
        val top = b.headBar.bottom + 8 * d
        val beside = pad + b.photoBox.width * SMALL + 14 * d
        val room = b.head.width - beside - pad
        if (room <= 0 || b.head.height == 0) return
        fun fit(v: View, scale: Float) = if (v.width * scale > room) room / v.width else scale
        val nameScale = fit(b.name, 20 / 27f)
        val subScale = fit(b.sub, .93f)
        val chipScale = fit(b.chips, 1f)
        val nameH = b.name.height * nameScale
        val subH = if (b.sub.isVisible) b.sub.height * subScale else 0f
        val textH = nameH + subH + 5 * d + b.chips.height * chipScale
        val photoH = b.photoBox.height * SMALL
        val tall = maxOf(photoH, textH)

        val shrink = b.head.height - (top + tall + 12 * d)
        val scroll = b.scroll.scrollY.coerceAtLeast(0).toFloat()
        val pinned = shrink > 0 && b.content.height + b.scroll.paddingTop + b.scroll.paddingBottom - b.scroll.height >= shrink
        val p = if (pinned) (scroll / shrink).coerceAtMost(1f) else 0f

        b.head.translationY = if (pinned) scroll else 0f
        b.headBg.translationY = -p * shrink
        b.headLine.alpha = (p * 2 - 1).coerceAtLeast(0f)
        val y = top + (tall - textH) / 2
        // The picture is small by the time the name comes up beside it.
        val side = (p * 2).coerceAtMost(1f)
        move(b.photoBox, p, SMALL, pad, top + (tall - photoH) / 2, resize = side)
        move(b.name, p, nameScale, beside, y)
        move(b.sub, p, subScale, beside, y + nameH)
        move(b.chips, p, chipScale, beside, y + nameH + subH + 5 * d)
    }

    /** [start] and [top]: where [v] ends up in the header, [start] counted from the start side. */
    private fun move(v: View, p: Float, scale: Float, start: Float, top: Float, resize: Float = p) {
        val rtl = b.root.layoutDirection == View.LAYOUT_DIRECTION_RTL
        v.pivotX = if (rtl) v.width.toFloat() else 0f
        v.pivotY = 0f
        v.scaleX = 1 + (scale - 1) * resize
        v.scaleY = v.scaleX
        val dx = if (rtl) b.head.width - start - v.right else start - v.left
        v.translationX = dx * (p * 2).coerceAtMost(1f)
        v.translationY = (top - b.who.top - v.top) * p
    }

    private companion object { const val SMALL = 72 / 106f }
}
