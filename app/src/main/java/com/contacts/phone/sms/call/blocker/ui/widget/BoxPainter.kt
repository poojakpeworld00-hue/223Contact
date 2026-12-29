package com.contacts.phone.sms.call.blocker.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import com.contacts.phone.sms.call.blocker.R
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Paints a view the way the design's CSS does: background colour or gradient, border (solid or dashed), corner radii
 * and solid rings (the shadow attribute with blur 0). Shared by [Box], [BoxFrame] and [BoxText]; colours can change at runtime (state).
 */
class BoxPainter(private val view: View) {
    var fill: Int = Color.TRANSPARENT; set(v) { field = v; view.invalidate() }
    var fillList: ColorStateList? = null
    var gradient: String? = null; set(v) { field = v; shader = null; view.invalidate() }
    var stroke: Int = Color.TRANSPARENT; set(v) { field = v; view.invalidate() }
    var strokeW = 0f; set(v) { field = v; view.invalidate() }
    var dash = 0f
    var radii = FloatArray(4) // tl tr br bl, px
    var pill = false
    var oval = false
    var shadows: List<Shadow> = emptyList(); set(v) { field = v; view.invalidate() }
    var clip = false
    private var reachesOut = false // keeps bounce/press animations uncut by the parents

    data class Shadow(val x: Float, val y: Float, val blur: Float, val spread: Float, val color: Int)

    private val d = view.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private var shader: Shader? = null
    private var shaderW = 0
    private var shaderH = 0

    fun read(ctx: Context, attrs: AttributeSet?) {
        val a = ctx.obtainStyledAttributes(attrs, R.styleable.Box)
        fillList = a.getColorStateList(R.styleable.Box_bg)
        fill = fillList?.defaultColor ?: Color.TRANSPARENT
        gradient = a.getString(R.styleable.Box_gradient)?.takeUnless { it.isBlank() }
        val r = a.getDimension(R.styleable.Box_radius, 0f)
        radii = floatArrayOf(r, r, r, r)
        a.getString(R.styleable.Box_radii)?.let { s -> radii = s.trim().split(Regex("\\s+")).map { it.toFloat() * d }.toFloatArray() }
        pill = a.getBoolean(R.styleable.Box_pill, false)
        oval = a.getBoolean(R.styleable.Box_oval, false)
        stroke = a.getColor(R.styleable.Box_stroke, Color.TRANSPARENT)
        strokeW = a.getDimension(R.styleable.Box_strokeW, if (stroke != Color.TRANSPARENT) d else 0f)
        dash = a.getDimension(R.styleable.Box_dash, 0f)
        val shadow = a.getString(R.styleable.Box_shadow)
        reachesOut = !shadow.isNullOrBlank()
        shadows = parseShadows(shadow)
        clip = a.getBoolean(R.styleable.Box_clip, false)
        if (a.getBoolean(R.styleable.Box_press, false)) Press.attach(view)
        a.recycle()
        view.setWillNotDraw(false)
        if (shadows.isNotEmpty() && android.os.Build.VERSION.SDK_INT < 28) view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        if (clip) {
            view.clipToOutline = true
            view.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    val rr = if (pill || oval) min(v.width, v.height) / 2f else radii[0]
                    if (oval) o.setOval(0, 0, v.width, v.height) else o.setRoundRect(0, 0, v.width, v.height, rr)
                }
            }
        }
    }

    fun setRadius(px: Float) { radii = floatArrayOf(px, px, px, px); view.invalidate(); view.invalidateOutline() }

    /** Rings and bounces reach past the view: let the parents draw outside their bounds. */
    fun onAttached() {
        clipScrollers(view)
        if (!reachesOut) return
        var p = view.parent
        repeat(2) {
            val g = p as? ViewGroup ?: return
            if (isScroller(g)) { g.clipChildren = false; return } // row shadows may cross rows; its own edges stay clipped (clipScrollers)
            g.clipChildren = false; g.clipToPadding = false
            p = g.parent
        }
    }

    private fun shape(out: Path, inset: Float) {
        out.reset()
        val w = view.width.toFloat(); val h = view.height.toFloat()
        rect.set(inset, inset, w - inset, h - inset)
        if (oval) { out.addOval(rect, Path.Direction.CW); return }
        val rr = if (pill) min(w, h) / 2f else 0f
        val r = if (pill) floatArrayOf(rr, rr, rr, rr) else radii
        val k = max(0f, -inset) // spread grows the radius too
        val ins = if (inset > 0) inset else 0f
        out.addRoundRect(rect, floatArrayOf(
            max(0f, r[0] + k - ins), max(0f, r[0] + k - ins), max(0f, r[1] + k - ins), max(0f, r[1] + k - ins),
            max(0f, r[2] + k - ins), max(0f, r[2] + k - ins), max(0f, r[3] + k - ins), max(0f, r[3] + k - ins),
        ), Path.Direction.CW)
    }

    fun draw(c: Canvas) {
        if (view.width == 0 || view.height == 0) return
        // Ring: a larger copy of the outline, never under the box itself (so see-through fills stay clean).
        val box = Path()
        if (shadows.isNotEmpty()) shape(box, 0f)
        for (s in shadows) {
            shape(path, -s.spread)
            c.save()
            c.clipOutPath(box)
            c.translate(s.x, s.y)
            shadowPaint.color = s.color
            c.drawPath(path, shadowPaint)
            c.restore()
        }
        val bw = if (stroke != Color.TRANSPARENT) strokeW else 0f
        // Under a solid border the fill stops halfway, so it never shows as a thin edge outside the border's corners.
        shape(path, if (dash == 0f && Color.alpha(stroke) == 255) bw / 2f else 0f)
        if (fill != Color.TRANSPARENT || gradient != null) {
            paint.style = Paint.Style.FILL
            paint.pathEffect = null
            paint.shader = gradientShader()
            paint.color = if (gradient != null) Color.BLACK else fill
            c.drawPath(path, paint)
            paint.shader = null
        }
        if (bw > 0) {
            shape(path, bw / 2f)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = bw
            paint.color = stroke
            paint.pathEffect = if (dash > 0) DashPathEffect(floatArrayOf(dash, dash), 0f) else null
            c.drawPath(path, paint)
            paint.pathEffect = null
        }
    }

    private fun gradientShader(): Shader? {
        val g = gradient ?: return null
        if (shader != null && shaderW == view.width && shaderH == view.height) return shader
        shaderW = view.width; shaderH = view.height
        shader = Gradients.shader(g, view.width.toFloat(), view.height.toFloat())
        return shader
    }

    companion object {
        /** The app is flat: blurred shadows are dropped, only solid rings (blur 0, e.g. around avatars and flags) are drawn. */
        fun parseShadows(s: String?): List<Shadow> {
            if (s.isNullOrBlank()) return emptyList()
            return s.split(';').filter { it.isNotBlank() }.map { one ->
                val p = one.trim().split(Regex("\\s+"))
                val d = android.content.res.Resources.getSystem().displayMetrics.density
                Shadow(p[0].toFloat() * d, p[1].toFloat() * d, p[2].toFloat() * d, p[3].toFloat() * d, Color.parseColor(p[4]))
            }.filter { it.blur == 0f }
        }
    }
}

/** CSS gradients from the mini syntax in attrs.xml. */
object Gradients {
    fun shader(g: String, w: Float, h: Float): Shader {
        val parts = g.split(':')
        val stops = parts.last().split(',').map { it.trim() }
        val colors = stops.map { Color.parseColor(it.substringBefore('@')) }.toIntArray()
        val pos = stops.mapIndexed { i, st -> st.substringAfter('@', "").toFloatOrNull() ?: (i / (stops.size - 1f).coerceAtLeast(1f)) }.toFloatArray()
        return if (parts[0] == "radial") {
            val (cx, cy, r) = parts[1].split(',').map { it.toFloat() }
            RadialGradient(cx * w, cy * h, (r * max(w, h)).coerceAtLeast(1f), colors, pos, Shader.TileMode.CLAMP)
        } else {
            // CSS angle: 0deg points up, 90deg to the right; the line spans the box like CSS does.
            val deg = parts[1].toFloat()
            val rad = Math.toRadians(deg.toDouble())
            val dx = sin(rad).toFloat(); val dy = -cos(rad).toFloat()
            val len = (Math.abs(w * dx) + Math.abs(h * dy)) / 2f
            LinearGradient(w / 2 - dx * len, h / 2 - dy * len, w / 2 + dx * len, h / 2 + dy * len, colors, pos, Shader.TileMode.CLAMP)
        }
    }
}

/** The design's press feedback: scale to .97 in 120 ms, back on release. */
object Press {
    private val ease = PathInterpolator(.2f, .8f, .2f, 1f)
    fun attach(v: View, scale: Float = .97f) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> if (view.isEnabled) view.animate().scaleX(scale).scaleY(scale).setDuration(120).setInterpolator(ease).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(120).setInterpolator(ease).start()
            }
            false
        }
    }
}

internal fun ValueAnimator.safeStart() = if (ValueAnimator.areAnimatorsEnabled()) start() else Unit


private fun isScroller(v: Any?) = v is android.widget.ScrollView || v is androidx.core.widget.NestedScrollView ||
    v is android.widget.HorizontalScrollView || v is androidx.recyclerview.widget.RecyclerView

/**
 * Lists here use clipToPadding=false (rows run under the dock) and sit in parents with clipChildren=false (for card shadows),
 * so nothing stopped their rows drawing past the list's own edges, over headers and the keypad. Clipping each scrolling
 * container to its outline (its own bounds, unaffected by scrolling) cuts content exactly at its edges and nowhere else.
 */
internal fun clipScrollers(from: android.view.View) {
    var p = from.parent
    while (p is ViewGroup) {
        if (isScroller(p) && !p.clipToOutline) {
            p.outlineProvider = android.view.ViewOutlineProvider.BOUNDS
            p.clipToOutline = true
        }
        p = p.parent
    }
}
