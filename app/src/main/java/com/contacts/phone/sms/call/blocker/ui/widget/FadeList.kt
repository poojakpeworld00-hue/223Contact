package com.contacts.phone.sms.call.blocker.ui.widget

import android.content.Context
import android.util.AttributeSet
import androidx.recyclerview.widget.RecyclerView

/**
 * A list whose rows fade out at its top and bottom edges while there is more to scroll, instead of being cut there.
 * The platform's fading edge, moved out to the list's real edges (it stops at the padding, which rows here scroll through)
 * and eased in over the first pixels of scroll.
 */
class FadeList @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : RecyclerView(c, a) {
    init {
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength((24 * resources.displayMetrics.density).toInt())
    }

    override fun isPaddingOffsetRequired() = true
    override fun getTopPaddingOffset() = -paddingTop
    override fun getBottomPaddingOffset() = paddingBottom

    override fun getTopFadingEdgeStrength() = strength(computeVerticalScrollOffset())
    override fun getBottomFadingEdgeStrength() =
        strength(computeVerticalScrollRange() - computeVerticalScrollOffset() - computeVerticalScrollExtent())

    private fun strength(left: Int) = (left / verticalFadingEdgeLength.toFloat()).coerceIn(0f, 1f)
}
