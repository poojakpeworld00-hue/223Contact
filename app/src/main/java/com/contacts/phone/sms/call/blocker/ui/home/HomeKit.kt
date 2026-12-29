package com.contacts.phone.sms.call.blocker.ui.home

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.format.DateUtils
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.viewbinding.ViewBinding
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.HomeAvatarBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeChipBinding
import com.contacts.phone.sms.call.blocker.databinding.HomePermBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeSkelRowBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeSkeletonBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeStateEmptyBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.ui.block.BlockUi
import com.contacts.phone.sms.call.blocker.ui.common.Avatar
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/** The Home shell that hosts this tab (its ViewModel is shared by all tabs). */
internal val Fragment.home get() = requireParentFragment() as HomeFragment

internal fun Context.col(id: Int) = ContextCompat.getColor(this, id)

internal fun greeting(c: Context): String = c.getString(
    when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 0..11 -> R.string.home_good_morning
        in 12..16 -> R.string.home_good_afternoon
        else -> R.string.home_good_evening
    },
)

internal fun dayLabel(c: Context, t: Long): String = when {
    DateUtils.isToday(t) -> c.getString(R.string.home_today)
    DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS) -> c.getString(R.string.home_yesterday)
    else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(t))
}

/** Initials avatar tinted per name; [unknown] shows the user glyph on the neutral chip instead. */
internal fun HomeAvatarBinding.bind(name: String, unknown: Boolean = false) {
    val c = root.context
    avIcon.isVisible = unknown
    avText.isVisible = !unknown
    if (unknown) {
        root.painter()?.fill = c.col(R.color.raised)
    } else {
        val (bg, fg) = Avatar.tint(c, name)
        root.painter()?.fill = bg
        avText.setTextColor(fg)
        avText.text = initials(name)
    }
}

internal fun com.contacts.phone.sms.call.blocker.ui.widget.BoxText.avatar(name: String) {
    val (bg, fg) = Avatar.tint(context, name)
    box.fill = bg
    setTextColor(fg)
    text = initials(name)
}

/**
 * Keeps [count] child rows of binding type [B] in this group, reusing the ones already there
 * (grouped cards rebuild cheaply on every state change).
 */
internal inline fun <reified B : ViewBinding> ViewGroup.rows(
    count: Int,
    crossinline make: (LayoutInflater, ViewGroup) -> B,
    bind: (B, Int) -> Unit,
) {
    val inf = LayoutInflater.from(context)
    for (i in 0 until count) {
        val existing = getChildAt(i)?.tag as? B
        val b = existing ?: make(inf, this).also { nb ->
            nb.root.tag = nb
            if (getChildAt(i) != null) removeViewAt(i)
            addView(nb.root, i)
        }
        bind(b, i)
    }
    while (childCount > count) removeViewAt(childCount - 1)
}

/** Block a number through the shared confirm dialog; the list updates from the block store. */
internal fun Fragment.confirmBlock(name: String?, number: String) {
    val f = parentFragment ?: this
    BlockUi.confirmBlock(f, name, number) { requireContext().container.blocks.block(number) }
}

/** Filter chip look: selected = primary fill; else surface with a hairline (or the band's translucent pair). */
internal fun HomeChipBinding.style(selected: Boolean, onBand: Boolean) {
    val c = root.context
    val p = root.painter() ?: return
    if (onBand) {
        p.fill = c.col(if (selected) R.color.white else R.color.home_on_hero)
        p.stroke = android.graphics.Color.TRANSPARENT
        val fg = c.col(if (selected) R.color.home_fixed_blue else R.color.white)
        chipLabel.setTextColor(fg); chipCount.setTextColor(fg)
    } else {
        p.fill = c.col(if (selected) R.color.primary else R.color.surface)
        p.stroke = if (selected) android.graphics.Color.TRANSPARENT else c.col(R.color.line)
        p.strokeW = c.resources.displayMetrics.density
        val fg = c.col(if (selected) R.color.white else R.color.text)
        chipLabel.setTextColor(fg); chipCount.setTextColor(fg)
    }
}

// ---------------- Permission needed (RecentsPerm / ContactsPerm) ----------------

internal fun HomePermBinding.setup(recents: Boolean, onAllow: () -> Unit, onLater: () -> Unit) {
    val c = root.context
    permOn.setText(if (recents) R.string.home_perm_calls_on else R.string.home_perm_contacts_on)
    permDlgIcon.setImageResource(if (recents) R.drawable.ic_clock else R.drawable.ic_users)
    permDlgText.text = c.getText(if (recents) R.string.home_perm_allow_calls else R.string.home_perm_allow_contacts)
    permTitle.setText(if (recents) R.string.home_perm_calls_title else R.string.home_perm_contacts_title)
    permText.setText(if (recents) R.string.home_perm_calls_text else R.string.home_perm_contacts_text)
    permB1Icon.setImageResource(if (recents) R.drawable.ic_clock else R.drawable.ic_users)
    permB1Text.setText(if (recents) R.string.home_perm_calls_b1 else R.string.home_perm_contacts_b1)
    permB2Icon.setImageResource(R.drawable.ic_id_card)
    permB2Text.setText(if (recents) R.string.home_perm_calls_b2 else R.string.home_perm_contacts_b2)
    permB3Icon.setImageResource(R.drawable.ic_lock)
    permB3Text.setText(R.string.home_perm_private)
    permCtaText.setText(if (recents) R.string.home_perm_calls_cta else R.string.home_perm_contacts_cta)
    permCta.setOnClickListener { onAllow() }
    permLater.setOnClickListener { onLater() }
    // Only the call-log mock rows carry a trailing time stub.
    for (i in 0 until permSkel.childCount) (permSkel.getChildAt(i) as? ViewGroup)?.findViewWithTag<View>("permTrail")?.isVisible = recents
    // The hand sits over Allow (28dp right, 14dp down of the button's box, as drawn) but lives outside the clipped card.
    permHero.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        val anchor = permTapPress.parent as View
        val a = IntArray(2).also(anchor::getLocationInWindow); val h = IntArray(2).also(permHero::getLocationInWindow)
        val d = c.resources.displayMetrics.density
        val lp = permTapHand.layoutParams as android.widget.FrameLayout.LayoutParams
        val l = a[0] - h[0] + (28 * d).toInt(); val t = a[1] - h[1] + (14 * d).toInt()
        if (lp.leftMargin != l || lp.topMargin != t) { lp.leftMargin = l; lp.topMargin = t; permTapHand.post { permTapHand.layoutParams = lp } }
    }
    // tapHand / tapRing / tapPress, 1.8 s loops.
    permTapHand.kf(1800) {
        ease = Ease.easeInOut
        tx(0f to 6f, .4f to 0f, .6f to 0f, 1f to 6f)
        ty(0f to 10f, .4f to 0f, .6f to 0f, 1f to 10f)
        scale(0f to 1f, .4f to 1f, .5f to .88f, .6f to 1f, 1f to 1f)
    }
    permTapRing.kf(1800) {
        ease = Ease.easeOut
        scale(0f to .6f, .45f to .6f, 1f to 1.9f)
        alpha(0f to 0f, .45f to 0f, .5f to .55f, 1f to 0f)
    }
    permTapPress.kf(1800) {
        ease = Ease.easeInOut
        scale(0f to 1f, .45f to 1f, .5f to .94f, .6f to 1f, 1f to 1f)
    }
}

// ---------------- State band (States · empty / failed) and loading ----------------

/** The list's own placeholder while it loads, so the page looks the same before and after. */
internal fun skeleton(i: LayoutInflater, p: ViewGroup) = HomeSkeletonBinding.inflate(i, p, false).apply {
    (root as ViewGroup).rows(5, { i, p -> HomeSkelRowBinding.inflate(i, p, false) }) { r, k -> r.skelRule.isVisible = k > 0 }
}

internal fun HomeStateEmptyBinding.set(icon: Int, title: Int, text: Int, btnIcon: Int?, btnText: Int?, onClick: (() -> Unit)?) {
    emptyIcon.setImageResource(icon)
    emptyTitle.setText(title)
    emptyText.setText(text)
    emptyBtn.isVisible = btnText != null
    if (btnText != null) {
        emptyBtnText.setText(btnText)
        emptyBtnIcon.isVisible = btnIcon != null
        btnIcon?.let(emptyBtnIcon::setImageResource)
        emptyBtn.setOnClickListener { onClick?.invoke() }
    }
}

/** The permission mock's `.shim`: raised base, one 320 px raised → hi → raised band (no-repeat) sliding -320 → 320 px, 1.4 s ease-in-out. */
class HomeShimView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val m = Matrix()
    private val rect = RectF()
    private var radius = 0f
    private var pill = false
    private var offset = -320f

    init {
        val a = ctx.obtainStyledAttributes(attrs, R.styleable.Box)
        radius = a.getDimension(R.styleable.Box_radius, 0f)
        pill = a.getBoolean(R.styleable.Box_pill, false)
        a.recycle()
        val lo = ctx.col(R.color.raised); val hi = ctx.col(R.color.home_shim_hi)
        // CLAMP extends the band's end colour (= the base colour) past it: background-repeat:no-repeat over background-color.
        paint.shader = LinearGradient(0f, 0f, 320 * d, 0f, intArrayOf(lo, hi, lo), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        kf(1400) { ease = Ease.easeInOut; custom(0f to -320f, 1f to 320f) { offset = it; invalidate() } }
    }

    override fun onDraw(c: Canvas) {
        m.setTranslate(offset * d, 0f)
        paint.shader.setLocalMatrix(m)
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        val r = if (pill) height / 2f else radius
        c.drawRoundRect(rect, r, r, paint)
    }
}

/** A tinted round icon button colour pair (tray buttons). */
internal fun View.tintPair(bg: Int, fg: Int, icon: android.widget.ImageView, text: android.widget.TextView) {
    val c = context
    painter()?.fill = c.col(bg)
    icon.imageTintList = ColorStateList.valueOf(c.col(fg))
    text.setTextColor(c.col(fg))
}

/**
 * A list row holding [screen]'s native (reference ScreenNative), filled once. The slot sits inside a bare frame because a
 * RecyclerView measures even GONE rows: the frame measures 0 while the slot (with its margins) is gone.
 */
internal fun adRow(p: ViewGroup, owner: androidx.lifecycle.LifecycleOwner, screen: String, type: String, padH: Int, padV: Int): View {
    val d = p.resources.displayMetrics.density
    val slot = android.widget.FrameLayout(p.context)
    AdSlots.screenNative(owner, slot, screen, defaultType = type)
    return android.widget.FrameLayout(p.context).apply {
        layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        addView(slot, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins((padH * d).toInt(), (padV * d).toInt(), (padH * d).toInt(), (padV * d).toInt())
        })
    }
}
