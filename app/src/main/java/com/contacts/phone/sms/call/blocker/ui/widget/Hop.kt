package com.contacts.phone.sms.call.blocker.ui.widget

import android.animation.ValueAnimator
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import androidx.core.animation.doOnEnd
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

const val HOP_MS = 750L

/**
 * Flies [copy] (laid out by the caller, in no parent) above [layer] from [start] to where [end] says, both in [layer]'s
 * coordinates; [end] is read every frame, as the target may move. It rises first, then drops in; it swells mid-air and
 * shrinks to fit. Cancelling drops the flight.
 */
suspend fun hop(layer: ViewGroup, copy: View, start: Rect, end: (Rect) -> Unit) = fly(layer, copy, start, end, HOP_MS, Ease.easeInOut) { u, to, d ->
    val w = 1 - u
    val midX = start.exactCenterX() + (to.exactCenterX() - start.exactCenterX()) * .4f
    val midY = to.exactCenterY() - 24 * d
    copy.at(
        w * w * start.exactCenterX() + 2 * w * u * midX + u * u * to.exactCenterX(),
        w * w * start.exactCenterY() + 2 * w * u * midY + u * u * to.exactCenterY(),
        (w + 1.6f * w * u) * start.width() + u * to.width(),
    )
}

/**
 * [hop], but thrown like a ball: up past the target, slowing to the top, then falling into it at full speed, so the bounce
 * that [landed] starts goes on from there. The copy stays two frames more: [end] may be in another window, drawn on its own.
 */
suspend fun toss(layer: ViewGroup, copy: View, start: Rect, end: (Rect) -> Unit, landed: () -> Unit) =
    fly(layer, copy, start, end, TOSS_MS, LinearInterpolator(), landed) { u, to, d ->
        val top = to.exactCenterY() - 40 * d
        val rise = (u / TOP).coerceAtMost(1f)
        val fall = ((u - TOP) / (1 - TOP)).coerceAtLeast(0f)
        val up = 1 - (1 - rise) * (1 - rise)
        copy.at(
            start.exactCenterX() + (to.exactCenterX() - start.exactCenterX()) * u,
            if (fall > 0) top + (to.exactCenterY() - top) * fall * fall else start.exactCenterY() + (top - start.exactCenterY()) * up,
            if (fall > 0) to.width() * (1.12f - .12f * fall * fall) else start.width() + (1.12f * to.width() - start.width()) * up,
        )
    }

const val TOSS_MS = 800L
private const val TOP = .68f

private fun View.at(x: Float, y: Float, size: Float) {
    translationX = x - width / 2f
    translationY = y - height / 2f
    scaleX = size / width; scaleY = size / width
}

private suspend fun fly(layer: ViewGroup, copy: View, start: Rect, end: (Rect) -> Unit, ms: Long, ease: Interpolator, landed: (() -> Unit)? = null, step: (Float, Rect, Float) -> Unit) {
    val to = Rect()
    layer.overlay.add(copy)
    try {
        suspendCancellableCoroutine { done ->
            val a = ValueAnimator.ofFloat(0f, 1f).setDuration(ms)
            a.interpolator = ease
            a.addUpdateListener {
                end(to)
                step(it.animatedValue as Float, to, layer.resources.displayMetrics.density)
            }
            a.doOnEnd { if (done.isActive) done.resume(Unit) }
            done.invokeOnCancellation { a.cancel() }
            a.start()
        }
        landed?.let { it(); delay(32) }
    } finally { layer.overlay.remove(copy) }
}
