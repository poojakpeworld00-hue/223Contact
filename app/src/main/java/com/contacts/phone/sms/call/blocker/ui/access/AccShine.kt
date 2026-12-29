package com.contacts.phone.sms.call.blocker.ui.access

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf

/**
 * The design's `shine` band: a 90dp clear→[R.color.acc_shine]→clear stripe, skewX(-20deg) about its centre,
 * swept by obShine (3.8 s ease-in-out: held at -160% until 60%, then to 320%).
 */
class AccShine @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    // No height of its own: in the wrap_content banner it would otherwise take the whole screen; the banner then stretches it
    // to the text row (FrameLayout re-measures its match_parent children once it has 2+).
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(
        getDefaultSize(suggestedMinimumWidth, w),
        if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) MeasureSpec.getSize(h) else 0,
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val skew = -Math.tan(Math.toRadians(20.0)).toFloat()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        kf(3800) { ease = Ease.easeInOut; tx(0f to -144f, .6f to -144f, 1f to 288f) }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val c = ContextCompat.getColor(context, R.color.acc_shine)
        paint.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, intArrayOf(c and 0x00FFFFFF, c, c and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        c.save()
        c.translate(0f, height / 2f); c.skew(skew, 0f); c.translate(0f, -height / 2f)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        c.restore()
    }
}
