package com.contacts.phone.sms.call.blocker.ui.onboarding

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import android.view.animation.OvershootInterpolator
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The splash picture (design "Splash 1"): people and the app's five actions burst out of the app icon, once, then the
 * people drift and the actions circle the icon. One view and ready-made bitmaps, so a frame stays cheap while start-up
 * keeps the main thread busy. Sizes are in design units from the centre.
 */
class SplashOrbit @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    /** One picture on a ring: [angle] in degrees, [r] from the centre, [size] across, on its way out from [at] ms. */
    private class Item(@DrawableRes val res: Int, val angle: Float, val r: Float, val size: Float, val at: Float, val color: Int = 0, val heart: Boolean = false) {
        var bmp: Bitmap? = null
    }

    private val people = listOf(
        Item(R.drawable.face_grandma, -92f, 150f, 64f, 200f, heart = true),
        Item(R.drawable.face_man, -38f, 142f, 72f, 290f),
        Item(R.drawable.face_girl, 18f, 136f, 60f, 380f),
        Item(R.drawable.face_doctor, 66f, 142f, 60f, 470f),
        Item(R.drawable.face_loved, 113f, 146f, 72f, 560f, heart = true),
        Item(R.drawable.face_student, 161f, 143f, 58f, 650f),
        Item(R.drawable.face_woman, -146f, 142f, 70f, 740f),
    )
    private val actions = listOf(
        Item(R.drawable.ic_phone, -90f, 81f, 40f, 650f, 0xFF17A35B.toInt()),
        Item(R.drawable.ic_message, -18f, 81f, 40f, 740f, 0xFF0A6CDB.toInt()),
        Item(R.drawable.ic_whatsapp, 54f, 81f, 40f, 830f, 0xFF0FA14E.toInt()),
        Item(R.drawable.ic_search_w22, 126f, 81f, 40f, 920f, 0xFF6A3FD0.toInt()),
        Item(R.drawable.ic_block_w22, 198f, 81f, 40f, 1010f, 0xFFD63242.toInt()),
    )
    private val heart = Item(R.drawable.ic_heart_fill, 0f, 0f, 24f, 0f, 0xFFE5344E.toInt())
    private var icon: Bitmap? = null

    /** x, y from the centre, size, period in seconds, colour. */
    private val stars = listOf(
        floatArrayOf(-133f, -167f, 14f, 2.6f) to 0xFF0A84FF.toInt(), floatArrayOf(141f, -151f, 18f, 3.4f) to 0xFFFFB020.toInt(),
        floatArrayOf(-148f, 112f, 16f, 3f) to 0xFF7A4FE0.toInt(), floatArrayOf(152f, 120f, 13f, 2.2f) to 0xFF0A84FF.toInt(),
        floatArrayOf(-78f, 204f, 11f, 2.8f) to 0xFFFFB020.toInt(), floatArrayOf(89f, 219f, 14f, 3.2f) to 0xFF7A4FE0.toInt(),
    )
    private val star = Path().apply {
        moveTo(0f, -.5f)
        cubicTo(.042f, -.188f, .188f, -.042f, .5f, 0f); cubicTo(.188f, .042f, .042f, .188f, 0f, .5f)
        cubicTo(-.042f, .188f, -.188f, .042f, -.5f, 0f); cubicTo(-.188f, -.042f, -.042f, -.188f, 0f, -.5f)
        close()
    }

    private val ground = ContextCompat.getColor(ctx, R.color.onb_splash_bg)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = ContextCompat.getColor(ctx, R.color.primary) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint().apply { shader = RadialGradient(0f, 0f, 88f, 0x420A84FF, 0x000A84FF, Shader.TileMode.CLAMP) }
    private val pic = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val burst = OvershootInterpolator(1.6f)
    private var u = 0f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val d = resources.displayMetrics.density
        u = min(min(w / 428f, h / 460f), 1.2f * d)
        if (u <= 0f) return
        (people + actions + heart).forEach { it.bmp = disc(it) }
        icon = appIcon()
    }

    /** A picture (or a white glyph on its colour) in a circle with an edge in the ground's colour. */
    private fun disc(i: Item): Bitmap = draw(i.size) { c, px ->
        val edge = (if (i.color == 0) 3f else 2.5f) * u
        dot.color = ground; c.drawCircle(px / 2, px / 2, px / 2, dot)
        val r = px / 2 - edge
        val glyph = AppCompatResources.getDrawable(context, i.res)!!.mutate()
        val half = if (i.color == 0) r else {
            dot.color = i.color; c.drawCircle(px / 2, px / 2, r, dot)
            glyph.setTint(0xFFFFFFFF.toInt()); px * .225f
        }
        c.clipPath(Path().apply { addCircle(px / 2, px / 2, r, Path.Direction.CW) })
        glyph.setBounds((px / 2 - half).toInt(), (px / 2 - half).toInt(), (px / 2 + half).toInt(), (px / 2 + half).toInt())
        glyph.draw(c)
    }

    private fun appIcon(): Bitmap = draw(100f) { c, px ->
        dot.color = ground; c.drawRoundRect(0f, 0f, px, px, 27 * u, 27 * u, dot)
        AppCompatResources.getDrawable(context, R.drawable.app_icon)!!.apply { setBounds((5 * u).toInt(), (5 * u).toInt(), (px - 5 * u).toInt(), (px - 5 * u).toInt()) }.draw(c)
    }

    private inline fun draw(size: Float, block: (Canvas, Float) -> Unit): Bitmap {
        val px = (size * u).toInt().coerceAtLeast(1)
        return createBitmap(px, px).also { block(Canvas(it), px.toFloat()) }
    }

    override fun onDraw(c: Canvas) {
        if (u <= 0f) return
        val moving = ValueAnimator.areAnimatorsEnabled()
        if (startedAt == 0L) startedAt = SystemClock.uptimeMillis()
        // Animations off: everyone in place, nothing moves.
        val t = if (moving) (SystemClock.uptimeMillis() - startedAt).toFloat() else SETTLED
        c.withSave {
            translate(width / 2f, height / 2f); scale(u, u)
            c.withSave { val s = 1.04f - .04f * wave(t, 2600f); scale(s * 1.48f, s * 1.48f); drawCircle(0f, 0f, 88f, glow) }
            line.strokeWidth = 1.5f
            line.alpha = 71; drawCircle(0f, 0f, 146f, line)
            line.alpha = 92; drawCircle(0f, 0f, 81f, line)
            if (moving) {
                for (i in 0..2) {
                    val p = ((t + 3000 - i * 1000) % 3000) / 3000
                    line.strokeWidth = 2f; line.alpha = (140 * (1 - p)).toInt()
                    if (t > i * 1000) drawCircle(0f, 0f, 60 * (.55f + 1.95f * p), line)
                }
                line.strokeWidth = 4f; line.alpha = 255
                drawArc(-146f, -146f, 146f, 146f, t % 3000 * .12f - 90, 60f, false, line)
            }
            for ((s, color) in stars) withSave {
                val k = wave(t, s[3] * 1000)
                translate(s[0], s[1]); scale(s[2] * (.6f + .4f * k), s[2] * (.6f + .4f * k))
                dot.color = color; dot.alpha = (255 * (.15f + .8f * k)).toInt(); drawPath(star, dot); dot.alpha = 255
            }
            val turn = if (moving) t % 24000 * .015f else 0f
            for (a in actions) place(this, a, a.angle + turn, t, 0f)
            for ((i, p) in people.withIndex()) place(this, p, p.angle, t, -9 * wave(t + i * 700, 3000f + i * 350))
            appIcon(this, t)
        }
        if (moving) postInvalidateOnAnimation()
    }

    private fun place(c: Canvas, i: Item, angle: Float, t: Float, dy: Float) {
        val p = ((t - i.at) / 500).coerceIn(0f, 1f)
        if (p == 0f) return
        val o = burst.getInterpolation(p); val a = angle * PI.toFloat() / 180
        val x = i.r * o * cos(a); val y = i.r * o * sin(a) + dy * p
        bitmap(c, i.bmp, x, y, i.size * (.2f + .8f * o), min(1f, p * 4))
        if (i.heart) {
            val h = burst.getInterpolation(((t - i.at - 500) / 350).coerceIn(0f, 1f))
            if (h > 0f) bitmap(c, heart.bmp, x + i.size / 2 - 7, y + i.size / 2 - 9, 24 * h, 1f)
        }
    }

    /** Pops in with a swing, then rings once. */
    private fun appIcon(c: Canvas, t: Float) {
        val p = (t / 450).coerceIn(0f, 1f)
        val ring = ((t - 450) / 500).coerceIn(0f, 1f)
        c.withRotation(-25 * (1 - Ease.out.getInterpolation(p)) + 7 * (1 - ring) * sin(ring * 5 * PI.toFloat())) {
            bitmap(this, icon, 0f, 0f, 100 * (.4f + .6f * burst.getInterpolation(p)), 1f)
        }
    }

    private fun bitmap(c: Canvas, b: Bitmap?, x: Float, y: Float, size: Float, alpha: Float) {
        if (b == null) return
        pic.alpha = (255 * alpha).toInt()
        c.withSave { translate(x - size / 2, y - size / 2); scale(size / b.width, size / b.height); drawBitmap(b, 0f, 0f, pic) }
    }

    /** 0 → 1 → 0 over [ms]. */
    private fun wave(t: Float, ms: Float) = .5f - .5f * cos(t / ms * 2 * PI.toFloat())

    companion object {
        private const val SETTLED = 6000f
        /** The first drawn frame ([SystemClock.uptimeMillis]), 0 for a new burst: a recreated screen carries on. */
        var startedAt = 0L
    }
}
