package com.contacts.phone.sms.call.blocker.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import com.contacts.phone.sms.call.blocker.R

/** Flex row/column with the design's box styling and `gap` between children. */
open class Box @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : LinearLayout(ctx, attrs) {
    val box = BoxPainter(this)
    var gap = 0
        set(v) { field = v; requestLayout() }

    init {
        box.read(ctx, attrs)
        val a = ctx.obtainStyledAttributes(attrs, R.styleable.Box)
        gap = a.getDimensionPixelSize(R.styleable.Box_gap, 0)
        a.recycle()
    }

    override fun onMeasure(w: Int, h: Int) {
        // gap = leading margin on every visible child after the first (cheap and exact for static layouts).
        var first = true
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == View.GONE) continue
            val lp = c.layoutParams as LayoutParams
            val m = if (first) 0 else gap
            if (orientation == HORIZONTAL) {
                if (lp.marginStart != m && (lp.marginStart == 0 || lp.marginStart == gapApplied)) {
                    // marginStart alone is ignored once the child's margins are resolved, so set the physical side too.
                    lp.marginStart = m
                    if (layoutDirection == View.LAYOUT_DIRECTION_RTL) lp.rightMargin = m else lp.leftMargin = m
                }
            }
            else if (lp.topMargin != m && (lp.topMargin == 0 || lp.topMargin == gapApplied)) lp.topMargin = m
            first = false
        }
        gapApplied = gap
        super.onMeasure(w, h)
    }
    private var gapApplied = -1

    override fun onAttachedToWindow() { super.onAttachedToWindow(); box.onAttached() }
    override fun draw(c: Canvas) { box.draw(c); super.draw(c) }
}

open class BoxFrame @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : FrameLayout(ctx, attrs) {
    val box = BoxPainter(this)
    init { box.read(ctx, attrs) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); box.onAttached() }
    override fun draw(c: Canvas) { box.draw(c); super.draw(c) }
}

/** A text pill / chip / button label with box styling. */
open class BoxText @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : AppCompatTextView(ctx, attrs) {
    val box = BoxPainter(this)
    init { box.read(ctx, attrs) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); box.onAttached() }
    override fun onDraw(c: Canvas) {
        c.save(); c.translate(scrollX.toFloat(), scrollY.toFloat()); box.draw(c); c.restore() // the box stays while its text scrolls
        super.onDraw(c)
    }
}

/** Plain decorative shape (dots, rings, blobs, skeleton bars). */
open class BoxView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    val box = BoxPainter(this)
    init { box.read(ctx, attrs) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); box.onAttached() }
    override fun onDraw(c: Canvas) { box.draw(c) }
}

/** The [BoxPainter] of any box view, for runtime state (selected pill, chip fill). */
fun View.painter(): BoxPainter? = when (this) {
    is Box -> box
    is BoxFrame -> box
    is BoxText -> box
    is BoxView -> box
    is BoxImage -> box
    else -> null
}

/** Icon on a box (squircle icon buttons and tiles). */
open class BoxImage @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : androidx.appcompat.widget.AppCompatImageView(ctx, attrs) {
    val box = BoxPainter(this)
    init { box.read(ctx, attrs) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); box.onAttached() }
    override fun onDraw(c: Canvas) { box.draw(c); super.onDraw(c) }
}
