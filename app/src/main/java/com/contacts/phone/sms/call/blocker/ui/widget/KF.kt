package com.contacts.phone.sms.call.blocker.ui.widget

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.view.View
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.TextView
import androidx.core.view.doOnAttach
import androidx.core.view.doOnDetach

/**
 * CSS @keyframes for views. A loop runs [ms] long (the design's animation duration), forever unless [repeat] is
 * false; each track lists (fraction 0..1 → value) stops, eased per segment like CSS. Example, the design's
 * `@keyframes rowIn{0%{opacity:0;transform:translateX(-24px)}8%,100%{opacity:1;transform:none}}`:
 * ```
 * row.kf(6000) { alpha(0f to 0f, .08f to 1f); tx(0f to -24f, .08f to 0f) }
 * ```
 * Translations are in dp. Stops not given at 0 or 1 hold the nearest value (CSS fills the same way).
 * The loop pauses while the view is detached and is skipped when the system turned animations off.
 */
class KFSpec(val view: View) {
    internal val tracks = mutableListOf<Track>()
    var ease: Interpolator = Ease.ease
    var delay = 0L
    var repeat = true
    var reverse = false // CSS `alternate`

    class Track(val stops: List<Pair<Float, Float>>, val apply: (Float) -> Unit, val color: Boolean = false)

    private val d = view.resources.displayMetrics.density
    fun alpha(vararg s: Pair<Float, Float>) = add(s) { view.alpha = it }
    fun tx(vararg s: Pair<Float, Float>) = add(s) { view.translationX = it * d }
    fun ty(vararg s: Pair<Float, Float>) = add(s) { view.translationY = it * d }
    fun scale(vararg s: Pair<Float, Float>) = add(s) { view.scaleX = it; view.scaleY = it }
    fun sx(vararg s: Pair<Float, Float>) = add(s) { view.scaleX = it }
    fun sy(vararg s: Pair<Float, Float>) = add(s) { view.scaleY = it }
    fun rot(vararg s: Pair<Float, Float>) = add(s) { view.rotation = it }
    fun custom(vararg s: Pair<Float, Float>, apply: (Float) -> Unit) = add(s, apply)
    /** Colour stops as ARGB ints (stored in the float slot by bits). */
    fun color(vararg s: Pair<Float, Int>, apply: (Int) -> Unit) {
        tracks += Track(s.map { it.first to java.lang.Float.intBitsToFloat(it.second) }, { apply(java.lang.Float.floatToRawIntBits(it)) }, true)
    }
    fun bg(vararg s: Pair<Float, Int>) = color(*s) { c -> view.painter()?.fill = c }
    fun textColor(vararg s: Pair<Float, Int>) = color(*s) { (view as TextView).setTextColor(it) }

    private fun add(s: Array<out Pair<Float, Float>>, f: (Float) -> Unit) { tracks += Track(s.toList(), f) }

    internal fun frame(t: Float) {
        for (tr in tracks) {
            val st = tr.stops
            val v: Float = when {
                t <= st.first().first -> st.first().second
                t >= st.last().first -> st.last().second
                else -> {
                    val i = st.indexOfLast { it.first <= t }
                    val a = st[i]; val b = st[i + 1]
                    val f = ease.getInterpolation((t - a.first) / (b.first - a.first))
                    if (tr.color) java.lang.Float.intBitsToFloat(argb.evaluate(f, java.lang.Float.floatToRawIntBits(a.second), java.lang.Float.floatToRawIntBits(b.second)) as Int)
                    else a.second + (b.second - a.second) * f
                }
            }
            tr.apply(v)
        }
    }

    private companion object { val argb = ArgbEvaluator() }
}

fun View.kf(ms: Long, block: KFSpec.() -> Unit): ValueAnimator {
    val spec = KFSpec(this).apply(block)
    spec.frame(0f)
    val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = ms
        interpolator = LinearInterpolator()
        startDelay = spec.delay
        if (spec.repeat) { repeatCount = ValueAnimator.INFINITE; repeatMode = if (spec.reverse) ValueAnimator.REVERSE else ValueAnimator.RESTART }
        // Home hides its tabs without detaching them: a loop there must not keep redrawing. One-shots still reach their end.
        addUpdateListener { if (!spec.repeat || isShown) spec.frame(it.animatedValue as Float) }
    }
    if (!ValueAnimator.areAnimatorsEnabled()) { spec.frame(if (spec.repeat) spec.tracks.firstOrNull()?.let { restFraction(it) } ?: 0f else 1f); return anim }
    doOnAttach { anim.start(); doOnDetach { anim.cancel() } }
    return anim
}

/** With animations off, show the loop's settled state (where the content is fully visible). */
private fun restFraction(t: KFSpec.Track) = t.stops.maxByOrNull { if (t.color) 0f else it.second }?.first ?: 0f

/** The design's easing curves. */
object Ease {
    val ease: Interpolator = PathInterpolator(.25f, .1f, .25f, 1f)
    val easeIn: Interpolator = PathInterpolator(.42f, 0f, 1f, 1f)
    val easeOut: Interpolator = PathInterpolator(0f, 0f, .58f, 1f)
    val easeInOut: Interpolator = PathInterpolator(.42f, 0f, .58f, 1f)
    val linear: Interpolator = LinearInterpolator()
    /** cubic-bezier(.2,.8,.2,1): the design's "up" entrance and most UI motion. */
    val out: Interpolator = PathInterpolator(.2f, .8f, .2f, 1f)
    /** cubic-bezier(.2,.9,.3,1.1) / (.2,.9,.3,1.2): small overshoot used by cards and stamps. */
    val pop: Interpolator = PathInterpolator(.2f, .9f, .3f, 1.1f)
    val pop2: Interpolator = PathInterpolator(.2f, .9f, .3f, 1.2f)
    /** Material 3 emphasized-decelerate, for screen transitions. */
    val emphasized: Interpolator = PathInterpolator(.05f, .7f, .1f, 1f)
}

/** CSS `.up` entrance: fade in from 10dp below over 420 ms, after [delayMs]. */
fun View.up(delayMs: Long = 0, dy: Float = 10f, ms: Long = 420) {
    if (!ValueAnimator.areAnimatorsEnabled()) return
    alpha = 0f; translationY = dy * resources.displayMetrics.density
    animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(ms).setInterpolator(Ease.out).start()
}

/** Typing effect: reveals [full] one step at a time inside a [ms] loop between fractions [from]..[to], held until [hold], cleared after. */
fun TextView.typeLoop(full: String, ms: Long, from: Float, to: Float, hold: Float) = kf(ms) {
    ease = Ease.linear
    custom(0f to 0f, 1f to 1f) { t ->
        val n = when {
            t < from -> 0
            t < to -> ((t - from) / (to - from) * full.length).toInt().coerceIn(0, full.length)
            t < hold -> full.length
            else -> 0
        }
        if (text.length != n) text = full.substring(0, n)
    }
}
