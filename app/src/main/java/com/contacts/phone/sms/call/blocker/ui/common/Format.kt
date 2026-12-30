package com.contacts.phone.sms.call.blocker.ui.common

/** "AS" from "Ananya Shah", "A" from "❤️ AP"; "#" for bare numbers. */
fun initials(name: String): String {
    val t = name.trim()
    return t.split(Regex("\\s+")).filter { it.isNotEmpty() && it.first().isLetter() }.take(2)
        .joinToString("") { it.first().uppercase() }.ifEmpty { t.firstOrNull { it.isLetter() }?.uppercase() ?: "#" }
}

fun duration(res: android.content.res.Resources, sec: Long): String = when {
    sec <= 0 -> ""
    sec < 60 -> res.getString(com.contacts.phone.sms.call.blocker.R.string.common_duration_sec, sec.toInt())
    else -> res.getString(com.contacts.phone.sms.call.blocker.R.string.common_duration_min_sec, (sec / 60).toInt(), (sec % 60).toInt())
}

/** Regional-indicator emoji flag for an ISO country code ("IN" → 🇮🇳); empty when unknown. */
fun flag(region: String): String = if (region.length != 2 || !region.all { it.isLetter() }) "" else
    region.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")

/** A number or name inside translated text: in Arabic, Urdu and Persian it keeps its own direction ("+91 98…", not "98… 91+"). */
fun bidi(s: CharSequence): CharSequence = androidx.core.text.BidiFormatter.getInstance().unicodeWrap(s)

/** [skeleton] ("dMMM") in the app language's own order: "12 Dec", "12月12日". */
fun dateFormat(skeleton: String): java.text.SimpleDateFormat = java.util.Locale.getDefault().let { java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(it, skeleton), it) }

/** "10:42" today, "Mon 14:20" this week, else "12 Dec": the design's time column. */
fun callTime(t: Long, now: Long = System.currentTimeMillis()): String {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
    val that = java.util.Calendar.getInstance().apply { timeInMillis = t }
    val sameDay = cal.get(java.util.Calendar.YEAR) == that.get(java.util.Calendar.YEAR) && cal.get(java.util.Calendar.DAY_OF_YEAR) == that.get(java.util.Calendar.DAY_OF_YEAR)
    val skeleton = when {
        sameDay -> "HHmm"
        now - t < 6 * 24 * 3_600_000L -> "EEEHHmm"
        else -> "dMMM"
    }
    return dateFormat(skeleton).format(java.util.Date(t))
}

/** A one-line label beside an icon shrinks (not below 10sp) when its translation is wider than the button; autoSize needs a fixed width. */
fun android.widget.TextView.shrinkToFit() = addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
    val room = width - compoundPaddingLeft - compoundPaddingRight
    val need = paint.measureText(text.toString())
    val min = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 10f, resources.displayMetrics)
    if (room > 0 && need > room + 1 && textSize > min) post { setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, maxOf(min, textSize * room / need * .98f)) }
}
