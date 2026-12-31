package com.contacts.phone.sms.call.blocker.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.contacts.phone.sms.call.blocker.R

/** A shimmering placeholder for something still loading: an ad, or a caller's name. */
class SkeletonBlock(c: Context, private val radius: Float = 8 * c.resources.displayMetrics.density, private val fraction: Float = 1f, attrs: AttributeSet? = null) : View(c, attrs) {
    /** From a layout: the caller's name on the coloured caller box. */
    constructor(c: Context, attrs: AttributeSet?) : this(c, 8 * c.resources.displayMetrics.density, 1f, attrs) { base = ContextCompat.getColor(c, R.color.call_name_wait) }

    var base = ContextCompat.getColor(c, R.color.line)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val light = (base and 0x00FFFFFF) or (((base ushr 24) * 3 / 10) shl 24)
        val w = width * fraction
        val x = -0.4f + 1.8f * ((SystemClock.uptimeMillis() % 1300) / 1300f)
        val stops = floatArrayOf(0f, (x - 0.25f).coerceIn(0f, 1f), x.coerceIn(0f, 1f), (x + 0.25f).coerceIn(0f, 1f), 1f)
        paint.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(base, base, light, base, base), stops, Shader.TileMode.CLAMP)
        rect.set(0f, 0f, w, height.toFloat())
        canvas.drawRoundRect(rect, radius, radius, paint)
        postInvalidateOnAnimation()
    }
}
