package com.contacts.phone.sms.call.blocker.ui.onboarding

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.RenderEffect
import android.graphics.Rect
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnLayout
import androidx.fragment.app.Fragment
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ui.widget.BoxView
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.KFSpec
import com.contacts.phone.sms.call.blocker.ui.widget.kf
import com.contacts.phone.sms.call.blocker.ui.widget.painter

/**
 * The onboarding artboards' CSS classes, read from `android:tag` ("rise d4", "float -1.5", "floaty -2.2"):
 * entrances (obRise/obPop/obSlideL/R/obGrow/obHitR, `backwards` fill) and loops (float, spin, glow, pulse…).
 */
object OnbAnim {
    private val popEase = PathInterpolator(.3f, 1.45f, .5f, 1f)
    private val DELAY = mapOf("d1" to 80L, "d2" to 180L, "d3" to 300L, "d4" to 420L, "d5" to 550L, "d6" to 680L,
        "d7" to 820L, "d8" to 960L, "d9" to 1100L, "d10" to 1250L)
    private val ENTRANCES = setOf("rise", "pop", "sl", "sr", "grow", "hitR")

    private fun walk(v: View, f: (View, List<String>) -> Unit) {
        (v.tag as? String)?.split(' ')?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }?.let { f(v, it) }
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), f)
    }

    /** Entrance views wait hidden (CSS `backwards`) until [entrances] plays them. */
    fun hide(root: View) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        walk(root) { v, w ->
            when (w[0]) {
                "grow" -> v.scaleY = 0f
                in ENTRANCES -> v.alpha = 0f
            }
        }
    }

    /** Plays (or replays) every entrance under [root] from its first frame. */
    fun entrances(root: View) = walk(root) { v, w ->
        if (w[0] !in ENTRANCES) return@walk
        val delay = w.firstNotNullOfOrNull { DELAY[it] } ?: 0L
        (v.getTag(R.id.onb_anim) as? ValueAnimator)?.cancel()
        val spec: Pair<Long, KFSpec.() -> Unit> = when (w[0]) {
            "rise" -> 900L to { ease = Ease.out; alpha(0f to 0f, 1f to 1f); ty(0f to 26f, 1f to 0f) }
            "sl" -> 900L to { ease = Ease.out; alpha(0f to 0f, 1f to 1f); tx(0f to -40f, 1f to 0f) }
            "sr" -> 900L to { ease = Ease.out; alpha(0f to 0f, 1f to 1f); tx(0f to 40f, 1f to 0f) }
            "pop" -> 750L to { ease = popEase; custom(0f to 0f, 1f to 1f) { v.alpha = it.coerceIn(0f, 1f) }; scale(0f to .55f, 1f to 1f) }
            "grow" -> 900L to { ease = Ease.out; sy(0f to 0f, 1f to 1f) }
            "hitR" -> 1400L to {
                ease = Ease.out
                alpha(0f to 0f, .25f to 1f, 1f to 1f)
                tx(0f to -70f, .45f to -14f, .55f to 0f, 1f to 0f); ty(0f to 40f, .45f to 8f, .55f to 0f, 1f to 0f)
                scale(0f to .8f, .45f to 1f, 1f to 1f)
            }
            else -> return@walk
        }
        val start = {
            if (w[0] == "grow") v.pivotY = v.height.toFloat()
            v.setTag(R.id.onb_anim, v.kf(spec.first) { repeat = false; this.delay = delay; spec.second(this) })
        }
        if (w[0] == "grow") v.doOnLayout { start() } else start()
    }

    /** Starts the looping classes under [root] once. */
    fun loops(root: View) = walk(root) { v, w ->
        val seek = w.drop(1).firstNotNullOfOrNull { it.toFloatOrNull() }?.let { (-it * 1000).toLong() } ?: 0L
        val a: ValueAnimator = when (w[0]) {
            "float" -> v.kf(5000) { ease = Ease.easeInOut; ty(0f to 0f, .5f to -8f, 1f to 0f) }
            "floatB" -> v.kf(6000) { ease = Ease.easeInOut; ty(0f to 0f, .5f to -8f, 1f to 0f) }.also { it.currentPlayTime = 2500 }
            "floaty" -> v.kf(5000) { ease = Ease.easeInOut; ty(0f to 0f, .5f to -10f, 1f to 0f); rot(0f to 0f, .5f to -6f, 1f to 0f) }
            "spin" -> v.kf(60000) { ease = Ease.linear; rot(0f to 0f, 1f to 360f) }
            "glow" -> v.kf(4000) { ease = Ease.easeInOut; alpha(0f to .55f, .5f to 1f, 1f to .55f) }
            "pulse", "pulseB" -> v.kf(2400) { ease = Ease.easeOut; if (w[0] == "pulseB") delay = 1200; scale(0f to .9f, 1f to 2f); alpha(0f to .55f, 1f to 0f) }
            "blink" -> v.kf(1000) { ease = Ease.linear; alpha(0f to 1f, .4999f to 1f, .5f to 0f, 1f to 0f) }
            "nudge" -> v.kf(1400) { ease = Ease.easeInOut; tx(0f to 0f, .5f to 3f, 1f to 0f) }
            "bounce" -> v.kf(2200) {
                ease = Ease.easeInOut
                ty(0f to 0f, .1f to -6f, .2f to 0f, .3f to -4f, .4f to 0f, 1f to 0f)
                scale(0f to 1f, .1f to 1.06f, .2f to 1f, .3f to 1.04f, .4f to 1f, 1f to 1f)
            }
            "shake" -> v.kf(3000) {
                ease = Ease.easeInOut
                rot(0f to 0f, .4f to 0f, .44f to -8f, .48f to 6f, .52f to 0f, 1f to 0f)
                scale(0f to 1f, .4f to 1f, .44f to 1.06f, .48f to 1f, 1f to 1f)
            }
            "hi" -> {
                val c = ContextCompat.getColor(v.context, R.color.soft); val clear = c and 0x00FFFFFF
                v.kf(4000) { ease = Ease.easeInOut; bg(0f to clear, .3f to clear, .45f to c, .85f to c, 1f to clear) }
            }
            // Intro pages: rings hop one after another, the caller pill opens from its avatar, bars grow, the hidden name clears.
            "hop" -> v.kf(4000) { ease = Ease.easeInOut; delay = after(w); ty(0f to 0f, .1f to -10f, .2f to 0f, .26f to -3f, .32f to 0f, 1f to 0f) }
            "fillup" -> { v.doOnLayout { v.pivotY = v.height.toFloat() }; v.kf(5000) { ease = Ease.out; delay = after(w); sy(0f to .1f, .14f to 1f, .92f to 1f, 1f to .1f) } }
            "tap" -> v.kf(2500) { ease = Ease.easeInOut; scale(0f to 1f, .6f to 1f, .7f to .94f, .8f to 1.04f, 1f to 1f) }
            "open" -> v.kf(5000) { ease = Ease.out; custom(0f to 0f, .06f to 0f, .2f to 1f, 1f to 1f) { open(v, it) } }
            "reveal" -> v.kf(5000) { ease = Ease.easeInOut; custom(0f to 0f, .18f to 0f, .32f to 1f, .94f to 1f, 1f to 0f) { reveal(v, it) } }
            else -> return@walk
        }
        if (seek > 0) a.currentPlayTime = seek
    }

    /** "hop 0.15": starts that many seconds later. */
    private fun after(w: List<String>) = ((w.getOrNull(1)?.toFloatOrNull() ?: 0f) * 1000).toLong()

    /** Shows [f] of the view from its start edge, never less than the avatar; fully open it is unclipped, so its shadow shows. */
    private fun open(v: View, f: Float) {
        if (f >= 1f || v.width == 0) { v.clipBounds = null; return }
        val least = 76 * v.resources.displayMetrics.density
        val w = (least + (v.width - least) * f).toInt()
        v.clipBounds = if (v.layoutDirection == View.LAYOUT_DIRECTION_RTL) Rect(v.width - w, 0, v.width, v.height) else Rect(0, 0, w, v.height)
    }

    /** Blurred at 0, clear at 1; faded instead of blurred before Android 12. */
    private fun reveal(v: View, f: Float) {
        if (Build.VERSION.SDK_INT < 31) { v.alpha = .15f + .85f * f; return }
        val r = (1 - f) * 7 * v.resources.displayMetrics.density
        v.setRenderEffect(if (r > .1f) RenderEffect.createBlurEffect(r, r, Shader.TileMode.DECAL) else null)
    }
}

/** Page dots: past = soft_line, current = 28px primary bar, future = line. */
fun LinearLayout.onbDots(index: Int, count: Int) {
    removeAllViews()
    val d = resources.displayMetrics.density
    repeat(count) { i ->
        val dot = BoxView(context)
        dot.painter()?.apply { pill = true; fill = ContextCompat.getColor(context, if (i == index) R.color.primary else if (i < index) R.color.soft_line else R.color.line) }
        addView(dot, LinearLayout.LayoutParams(((if (i == index) 28 else 8) * d).toInt(), (8 * d).toInt()).apply { if (i > 0) marginStart = (6 * d).toInt() })
    }
}

/** Heroes are blue: light status-bar icons while the screen is showing. Call from onResume / onPause. */
fun Fragment.onbLightIcons(on: Boolean) {
    val w = activity?.window ?: return
    val dark = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
    WindowInsetsControllerCompat(w, w.decorView).isAppearanceLightStatusBars = if (on) false else !dark
}

/** `radial-gradient(rgba(255,255,255,.10) 1px, transparent 1.5px)` tiled every 20px. */
class OnbDotGrid @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1AFFFFFF }
    private val d = resources.displayMetrics.density
    override fun onDraw(c: Canvas) {
        val step = 20 * d
        var y = step / 2
        while (y < height) {
            var x = step / 2
            while (x < width) { c.drawCircle(x, y, 1.25f * d, p); x += step }
            y += step
        }
    }
}

/** The next button's progress ring: r30, 3px, line track, link arc from 12 o'clock, round cap. */
class OnbRing @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * d; color = ContextCompat.getColor(ctx, R.color.line) }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * d; strokeCap = Paint.Cap.ROUND; color = ContextCompat.getColor(ctx, R.color.link) }
    private val r = RectF()
    var progress = 0f; set(v) { field = v; invalidate() }
    private var anim: ValueAnimator? = null

    /** obRing: 1.2s cubic-bezier(.2,.8,.2,1) after .4s, from the previous page's share. */
    fun play(from: Float, to: Float) {
        anim?.cancel()
        progress = from
        if (!ValueAnimator.areAnimatorsEnabled()) { progress = to; return }
        anim = ValueAnimator.ofFloat(from, to).apply {
            duration = 1200; startDelay = 400; interpolator = Ease.out
            addUpdateListener { progress = it.animatedValue as Float }
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val rad = 30 * d
        r.set(cx - rad, cy - rad, cx + rad, cy + rad)
        c.drawCircle(cx, cy, rad, track)
        if (progress > 0f) c.drawArc(r, -90f, 360f * progress, false, arc)
    }
}

/** `.shine`: a 30%-wide white band, skewX(-20deg), blur(6px), sweeping across the CTA every 3.8s. */
class OnbShine @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x59FFFFFF; maskFilter = BlurMaskFilter(6 * d / .577f, BlurMaskFilter.Blur.NORMAL) }
    private val path = Path()
    private var pos = -1.6f

    init {
        if (Build.VERSION.SDK_INT < 28) setLayerType(LAYER_TYPE_SOFTWARE, null)
        kf(3800) { ease = Ease.easeInOut; custom(0f to -1.6f, .6f to -1.6f, 1f to 3.2f) { pos = it; invalidate() } }
    }

    /** Never widens a wrap_content button: the label sets the size, then FrameLayout measures this again at exactly that. */
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(exact(w), exact(h))
    private fun exact(spec: Int) = if (MeasureSpec.getMode(spec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(spec) else 0

    override fun onDraw(c: Canvas) {
        val bw = width * .3f; val h = height.toFloat(); val k = .364f * h / 2 // tan(20deg) * h/2
        val x0 = pos * bw; val x1 = x0 + bw
        path.reset()
        path.moveTo(x0 + k, 0f); path.lineTo(x1 + k, 0f); path.lineTo(x1 - k, h); path.lineTo(x0 - k, h); path.close()
        c.drawPath(path, p)
    }
}

/** The tap hand: moves past its own bounds, so the parents must draw it uncut. */
class OnbHand @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : AppCompatImageView(ctx, attrs) {
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        var p = parent
        repeat(2) { (p as? android.view.ViewGroup)?.let { it.clipChildren = false; it.clipToPadding = false }; p = p?.parent }
    }
}

/**
 * `overflow:hidden` with only the bottom (or [top]) corners rounded: the outline rect reaches past the other edge
 * so those corners stay square (the blue heroes, the caller card's header).
 */
fun View.onbRoundBottom(rDp: Float, top: Boolean = false) {
    val r = rDp * resources.displayMetrics.density
    outlineProvider = object : android.view.ViewOutlineProvider() {
        override fun getOutline(v: View, o: android.graphics.Outline) =
            if (top) o.setRoundRect(0, 0, v.width, v.height + r.toInt(), r) else o.setRoundRect(0, -r.toInt(), v.width, v.height, r)
    }
    clipToOutline = true
}
