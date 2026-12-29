package com.contacts.phone.sms.call.blocker.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewOutlineProvider
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.contacts.phone.sms.call.blocker.R

/** A list row's place in its card. [top]: space above the card in dp, for the first row. */
data class CardPlace(val first: Boolean, val last: Boolean, val top: Int = 0)

private const val RADIUS = 22f

/**
 * Draws the grouped card behind each run of rows. The rows stay list items of their own, so only those on screen are ever
 * built: one item holding a whole card froze the list for people with thousands of calls, contacts or messages.
 */
class CardRows(ctx: Context, private val endDp: Int = 16, private val place: (Int) -> CardPlace?) : RecyclerView.ItemDecoration() {
    private val d = ctx.resources.displayMetrics.density
    private val line = d.toInt().coerceAtLeast(1)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(ctx, R.color.surface) }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(ctx, R.color.card_stroke); style = Paint.Style.STROKE; strokeWidth = line.toFloat()
    }
    private val rect = RectF()

    override fun getItemOffsets(out: Rect, v: View, parent: RecyclerView, s: RecyclerView.State) {
        val p = place(parent.getChildAdapterPosition(v)) ?: return
        val start = (16 * d).toInt() + line
        val end = (endDp * d).toInt() + line
        val rtl = parent.layoutDirection == View.LAYOUT_DIRECTION_RTL
        out.set(if (rtl) end else start, if (p.first) (p.top * d).toInt() + line else 0, if (rtl) start else end, if (p.last) line else 0)
    }

    override fun onDraw(c: Canvas, parent: RecyclerView, s: RecyclerView.State) {
        val over = 2 * RADIUS * d // a card running off screen reaches past the edge, so its corners stay hidden
        var i = 0
        while (i < parent.childCount) {
            val top = parent.getChildAt(i)
            val a = place(parent.getChildAdapterPosition(top))
            if (a == null) { i++; continue }
            var end = top
            var z = a
            while (!z!!.last && i + 1 < parent.childCount) {
                val v = parent.getChildAt(i + 1)
                z = place(parent.getChildAdapterPosition(v))?.takeIf { !it.first } ?: break
                end = v; i++
            }
            val h = line / 2f
            rect.set(top.left - h, if (a.first) top.top - h else -over, top.right + h, if (z?.last == true) end.bottom + h else parent.height + over)
            c.drawRoundRect(rect, RADIUS * d, RADIUS * d, fill)
            c.drawRoundRect(rect, RADIUS * d, RADIUS * d, stroke)
            i++
        }
    }
}

/** Keeps a row's own background and ripple inside its card's round corners. */
fun View.clipToCard(p: CardPlace) {
    val r = (RADIUS * resources.displayMetrics.density).toInt()
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(v: View, o: Outline) {
            if (p.first || p.last) o.setRoundRect(0, if (p.first) 0 else -r, v.width, v.height + if (p.last) 0 else r, r.toFloat())
            else o.setRect(0, 0, v.width, v.height)
        }
    }
    clipToOutline = true
}
