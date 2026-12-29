package com.contacts.phone.sms.call.blocker.ui.home

import android.animation.ValueAnimator
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.core.animation.doOnEnd
import androidx.core.view.children
import androidx.recyclerview.widget.RecyclerView
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.databinding.HomeSwipeHintBinding
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import kotlin.math.abs

/**
 * Swipe left on a list row.
 * The [SwipeBox] follows the finger in from the right, then springs back; past the threshold [onSwipe] runs on release.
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
                    settle = ValueAnimator.ofFloat(b.pulled, 0f).apply {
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

/**
 * The "More" tile that slides in over the right end of a [row], where its call button fades out; name and time stay readable.
 * An unknown missed call has more buttons there, so that row moves aside instead. Drawn over the row, which clips it to its card.
 */
internal class SwipeBox(view: View) {
    private val row = view as ViewGroup
    private val tile = HomeSwipeHintBinding.inflate(LayoutInflater.from(row.context)).root
    private val call: View? = row.findViewById(R.id.rowCall)
    val width = (85 * row.resources.displayMetrics.density).toInt()

    var pulled = 0f
        private set

    init {
        tile.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(row.height, View.MeasureSpec.EXACTLY))
        tile.layout(row.width, 0, row.width + width, row.height)
        pull(0f)
        row.overlay.add(tile)
    }

    fun pull(px: Float) {
        val x = px.coerceIn(0f, width.toFloat())
        val open = x / width
        pulled = x
        if (call != null) call.alpha = 1f - open else row.children.forEach { it.translationX = -x }
        tile.translationX = -x
        tile.alpha = (open * 2).coerceAtMost(1f)
        tile.scaleX = .8f + .2f * open
        tile.scaleY = tile.scaleX
    }

    fun remove() {
        pull(0f)
        row.overlay.remove(tile)
    }
}
