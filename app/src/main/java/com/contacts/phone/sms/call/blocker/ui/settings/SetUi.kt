package com.contacts.phone.sms.call.blocker.ui.settings

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.databinding.SetRadioBinding
import com.contacts.phone.sms.call.blocker.databinding.SetRowBinding
import com.contacts.phone.sms.call.blocker.databinding.SetTopbarBinding
import com.contacts.phone.sms.call.blocker.ui.widget.BoxFrame
import com.contacts.phone.sms.call.blocker.ui.widget.painter

/**
 * The design's blue hero card (radius 26, brand gradient, sh_hero) with its two see-through circles:
 * 170dp at right -40 / top -50 (white .10) and 140dp at left -30 / bottom -60 (white .06), clipped to the card
 * (overflow:hidden) while the shadow still falls outside.
 */
class SetHeroCard @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : BoxFrame(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()

    override fun dispatchDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        clip.reset(); clip.addRoundRect(0f, 0f, w, h, 26 * d, 26 * d, Path.Direction.CW)
        c.save(); c.clipPath(clip)
        p.color = 0x1AFFFFFF; c.drawCircle(w + 40 * d - 85 * d, -50 * d + 85 * d, 85 * d, p)
        p.color = 0x0FFFFFFF; c.drawCircle(-30 * d + 70 * d, h + 60 * d - 70 * d, 70 * d, p)
        c.restore()
        super.dispatchDraw(c)
    }
}

fun Context.col(@ColorRes c: Int) = ContextCompat.getColor(this, c)
private fun View.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

/** Fills an included set_row: icon tile colours, texts, and the trailing switch / icon. Sizes default to the 40dp settings row. */
fun SetRowBinding.bind(
    @DrawableRes icon: Int, @ColorRes bg: Int, @ColorRes fg: Int, @StringRes title: Int, @StringRes sub: Int? = null,
    switch: Boolean = false, @DrawableRes trail: Int? = null, trailSize: Int = 18,
    tile: Int = 40, glyph: Int = 20, padV: Int = 12, titleSp: Float = 16f,
) {
    val c = root.context
    this.icon.setImageResource(icon)
    this.icon.imageTintList = ColorStateList.valueOf(c.col(fg))
    this.icon.painter()?.fill = c.col(bg)
    this.icon.updateLayoutParams { width = root.dp(tile); height = root.dp(tile) }
    val pad = root.dp((tile - glyph)) / 2
    this.icon.setPadding(pad, pad, pad, pad)
    root.updatePadding(top = root.dp(padV), bottom = root.dp(padV))
    this.title.setText(title)
    this.title.setTextSize(TypedValue.COMPLEX_UNIT_SP, titleSp)
    this.sub.isVisible = sub != null
    if (sub != null) this.sub.setText(sub)
    sw.isVisible = switch
    if (switch) sw.contentDescription = c.getString(title)
    this.trail.isVisible = trail != null
    if (trail != null) {
        this.trail.setImageResource(trail)
        this.trail.updateLayoutParams { width = root.dp(trailSize); height = root.dp(trailSize) }
    }
}

/** Radio state: primary ring + dot when picked, text3 ring otherwise. */
fun SetRadioBinding.set(on: Boolean) {
    root.painter()?.stroke = root.context.col(if (on) R.color.primary else R.color.text3)
    dot.isVisible = on
}

/** Top-row eyebrow + screen title beside the back button. */
fun SetTopbarBinding.titles(@StringRes eyebrow: Int, @StringRes title: Int) {
    this.eyebrow.setText(eyebrow)
    this.title.setText(title)
    titleBlock.isVisible = true
}
