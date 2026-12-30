package com.contacts.phone.sms.call.blocker.ui.lookup

import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.databinding.LkItemRecentBinding
import com.contacts.phone.sms.call.blocker.ui.common.bidi
import com.contacts.phone.sms.call.blocker.ui.common.dateFormat
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.geocoding.PhoneNumberOfflineGeocoder
import java.util.Calendar
import java.util.Locale

/**
 * One remembered lookup. The store keeps only name + spam, so the design's tags are derived:
 * Spam = reported spam, Business = a caller-ID name, Safe = neither.
 * shortcut: no business flag from the server yet; "Business" means "has a name", upgrade when the API sends one.
 */
internal data class LkEntry(val number: String, val name: String?, val spam: Boolean, val at: Long?) {
    val verdict get() = when { spam -> Verdict.Spam; name != null -> Verdict.Business; else -> Verdict.Safe }
}

internal enum class Verdict { Safe, Spam, Business }

internal fun entries(c: Context, recent: List<String>) = recent.map { n ->
    val k = LookupStore.kept(c, n)
    LkEntry(n, k?.first?.takeIf { it.isNotBlank() }, k?.second == true, LookupStore.at(c, n))
}

/** "+91 98200 12345". */
internal fun pretty(e164: String): String = runCatching {
    val u = PhoneNumberUtil.getInstance()
    u.format(u.parse(e164, null), PhoneNumberUtil.PhoneNumberFormat.INTERNATIONAL)
}.getOrDefault(e164)

/** "Mumbai", else the country, else "". */
internal fun place(e164: String): String = runCatching {
    val n = PhoneNumberUtil.getInstance().parse(e164, null)
    PhoneNumberOfflineGeocoder.getInstance().getDescriptionForNumber(n, Locale.getDefault())
}.getOrNull().orEmpty().ifBlank { numberFacts(e164).country.takeIf { it != "—" }.orEmpty() }

/** 0 = today, 1 = yesterday, else 2. */
internal fun dayBucket(t: Long?): Int {
    if (t == null) return 2
    val start = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    return when { t >= start -> 0; t >= start - 86_400_000L -> 1; else -> 2 }
}

internal fun LkItemRecentBinding.bind(e: LkEntry, history: Boolean) {
    val c = root.context
    fun col(id: Int) = ContextCompat.getColor(c, id)
    val (icon, tileBg, tileFg) = when (e.verdict) {
        Verdict.Spam -> Triple(R.drawable.ic_alert, R.color.danger_soft, R.color.on_danger_soft)
        Verdict.Business -> Triple(R.drawable.ic_building, R.color.soft, R.color.on_soft)
        Verdict.Safe -> Triple(R.drawable.ic_user, R.color.raised, R.color.text)
    }
    this.icon.setImageResource(icon)
    this.icon.painter()?.fill = col(tileBg)
    this.icon.imageTintList = ColorStateList.valueOf(col(tileFg))
    title.text = e.name ?: if (e.spam) c.getString(R.string.lk_likely_spam) else pretty(e.number)
    // Lookup: tag Spam (red) or Safe (blue); history: Business (blue), Spam (red), Safe (grey).
    val (label, bg, fg) = when {
        e.spam -> Triple(R.string.lk_spam, R.color.danger_soft, R.color.on_danger_soft)
        !history -> Triple(R.string.lk_safe, R.color.soft, R.color.on_soft)
        e.verdict == Verdict.Business -> Triple(R.string.lk_business, R.color.soft, R.color.on_soft)
        else -> Triple(R.string.lk_safe, R.color.raised, R.color.text2)
    }
    tag.setText(label)
    tag.painter()?.fill = col(bg)
    tag.setTextColor(col(fg))
    val at = e.at
    if (history) {
        meta.text = place(e.number).let { if (it.isEmpty()) pretty(e.number) else c.getString(R.string.lk_dot, bidi(pretty(e.number)), it) }
        time.visibility = if (at == null) View.GONE else View.VISIBLE
        if (at != null) time.text = dateFormat(if (dayBucket(at) < 2) "HHmm" else "dMMM").format(java.util.Date(at))
    } else {
        val day = when {
            at == null -> null
            dayBucket(at) == 0 -> c.getString(R.string.lk_today)
            dayBucket(at) == 1 -> c.getString(R.string.lk_yesterday)
            System.currentTimeMillis() - at < 6 * 86_400_000L -> java.text.SimpleDateFormat("EEE", Locale.getDefault()).format(java.util.Date(at))
            else -> dateFormat("dMMM").format(java.util.Date(at))
        }
        meta.text = if (day == null) pretty(e.number) else c.getString(R.string.lk_dot, bidi(pretty(e.number)), day)
    }
}

/** 1dp line divider inset by [startDp]. */
internal fun divider(c: Context, startDp: Int) = View(c).apply {
    setBackgroundColor(ContextCompat.getColor(c, R.color.line))
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.density).toInt().coerceAtLeast(1))
        .apply { marginStart = (startDp * resources.displayMetrics.density).toInt() }
}
