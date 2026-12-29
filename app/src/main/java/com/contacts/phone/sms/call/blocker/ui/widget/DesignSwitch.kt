package com.contacts.phone.sms.call.blocker.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Checkable
import androidx.core.content.ContextCompat
import com.contacts.phone.sms.call.blocker.R

/**
 * The design's switch: 50×30 pill, primary when on / line colour when off, 24dp white thumb inset 3dp with a soft shadow.
 * The thumb slides in 180 ms (cubic-bezier .2,.8,.2,1). Tap toggles; [onChange] gets the new state.
 */
class DesignSwitch @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs), Checkable {
    private val d = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); setShadowLayer(1.5f * d, 0f, 1f * d, 0x40000000) }
    private val rect = RectF()
    private var pos = 0f // 0 off … 1 on
    private var anim: ValueAnimator? = null
    private var on = false
    var onChange: ((Boolean) -> Unit)? = null

    init {
        isClickable = true
        isFocusable = true
        setLayerType(LAYER_TYPE_SOFTWARE, null) // shadowLayer on a circle needs software before API 28
        setOnClickListener { toggle(); onChange?.invoke(on) }
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((50 * d).toInt(), (30 * d).toInt())

    override fun isChecked() = on
    override fun toggle() = setChecked(!on)
    override fun setChecked(checked: Boolean) = setChecked(checked, isLaidOut)

    fun setChecked(checked: Boolean, animate: Boolean) {
        if (on == checked && anim == null) { pos = if (on) 1f else 0f; invalidate(); return }
        on = checked
        anim?.cancel()
        if (!animate || !ValueAnimator.areAnimatorsEnabled()) { pos = if (on) 1f else 0f; invalidate(); return }
        anim = ValueAnimator.ofFloat(pos, if (on) 1f else 0f).apply {
            duration = 180; interpolator = Ease.out
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }
            doOnEndCompat { anim = null }
            start()
        }
        sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED)
    }

    override fun onDraw(c: Canvas) {
        val off = ContextCompat.getColor(context, R.color.line)
        val onC = ContextCompat.getColor(context, R.color.primary)
        track.color = androidx.core.graphics.ColorUtils.blendARGB(off, onC, pos)
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        c.drawRoundRect(rect, height / 2f, height / 2f, track)
        val r = 12 * d
        val cx = 3 * d + r + pos * (width - 6 * d - 2 * r)
        c.drawCircle(cx, height / 2f, r, thumb)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = android.widget.Switch::class.java.name
        info.isCheckable = true
        info.isChecked = on
    }
}

private fun ValueAnimator.doOnEndCompat(f: () -> Unit) = addListener(object : android.animation.AnimatorListenerAdapter() {
    override fun onAnimationEnd(animation: android.animation.Animator) = f()
})
