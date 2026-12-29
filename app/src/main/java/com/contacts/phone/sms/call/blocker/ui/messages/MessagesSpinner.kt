package com.contacts.phone.sms.call.blocker.ui.messages

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf

/** MessagesLoading's `.spin` ring: 2px line border with an azure top, turning once per 60 s (obSpin). */
class MessagesSpinner @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val w = 2 * resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = w; color = ContextCompat.getColor(ctx, R.color.line) }
    private val top = Paint(track).apply { color = ContextCompat.getColor(ctx, R.color.azure) }
    private val r = RectF()

    init { kf(60_000) { ease = Ease.linear; rot(0f to 0f, 1f to 360f) } }

    override fun onDraw(c: Canvas) {
        r.set(w / 2, w / 2, width - w / 2, height - w / 2)
        c.drawOval(r, track)
        c.drawArc(r, -135f, 90f, false, top) // CSS border-top on a circle: the quarter between the 45° corner joins
    }
}
