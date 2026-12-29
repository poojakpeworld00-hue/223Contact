package com.contacts.phone.sms.call.blocker.ui.home

import android.animation.ValueAnimator
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.core.animation.doOnEnd
import androidx.recyclerview.widget.RecyclerView
import com.contacts.phone.sms.call.blocker.databinding.HomeSwipeHintBinding
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import kotlin.math.abs

/**
 * Swipe left on a row of a list whose items hold several rows (a day's card), which ItemTouchHelper can't do.
 * The row follows the finger and uncovers its [SwipeBox], then springs back; past the threshold [onSwipe] runs on release.
 * [rowAt] finds the row under a point of the list, with what to pass on; null = nothing to swipe there.
 */
internal class SwipeLeft<T>(private val rowAt: (x: Float, y: Float) -> Pair<View, T>?, private val onSwipe: (T) -> Unit) : RecyclerView.OnItemTouchListener {
    private var row: Pair<View, T>? = null
    private var downX = 0f
    private var downY = 0f
    private var armed = false
    private var box: SwipeBox? = null
    private var settle: ValueAnimator? = null

    override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; armed = false
                row = if (rv.scrollState == RecyclerView.SCROLL_STATE_IDLE) rowAt(e.x, e.y) else null
            }
            MotionEvent.ACTION_POINTER_DOWN -> row = null
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX; val dy = abs(e.y - downY)
                val slop = ViewConfiguration.get(rv.context).scaledTouchSlop
                if (dy > slop || dx > slop) row = null // scrolling, or the other way
                else if (row != null && dx < -slop) { rv.parent.requestDisallowInterceptTouchEvent(true); return true }
            }
        }
        return false
    }

    override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
        val (view, value) = row ?: return
        val d = rv.resources.displayMetrics.density
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val pull = (downX - e.x).coerceAtLeast(0f)
                val box = box ?: run { settle?.cancel(); SwipeBox(view).also { box = it } }
                box.pull(pull)
                val now = pull > 72 * d
                if (now && !armed) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                armed = now
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                row = null
                box?.let { b ->
                    settle = ValueAnimator.ofFloat(-view.translationX, 0f).apply {
                        duration = 220
                        interpolator = Ease.out
                        addUpdateListener { b.pull(it.animatedValue as Float) }
                        doOnEnd { b.remove() } // runs on cancel too
                        start()
                    }
                }
                box = null
                if (armed && e.actionMasked == MotionEvent.ACTION_UP) onSwipe(value)
            }
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallow: Boolean) = Unit
}

/** The "More options" tile at the right end of a [row], uncovered as the row is pulled left. Drawn over the row's card, which clips it. */
internal class SwipeBox(private val row: View) {
    private val card = row.parent as ViewGroup
    private val tile = HomeSwipeHintBinding.inflate(LayoutInflater.from(row.context)).root
    val width = (112 * row.resources.displayMetrics.density).toInt()

    init {
        tile.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(row.height, View.MeasureSpec.EXACTLY))
        tile.layout(row.width, row.top, row.width + width, row.bottom)
        pull(0f)
        card.overlay.add(tile)
    }

    fun pull(px: Float) {
        val x = px.coerceIn(0f, width.toFloat())
        val open = x / width
        row.translationX = -x
        tile.translationX = -x
        tile.alpha = (open * 2).coerceAtMost(1f)
        tile.scaleX = .8f + .2f * open
        tile.scaleY = tile.scaleX
    }

    fun remove() {
        row.translationX = 0f
        card.overlay.remove(tile)
    }
}
