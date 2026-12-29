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

/** "10:42" today, "Mon 14:20" this week, else "12 Dec": the design's time column. */
fun callTime(t: Long, now: Long = System.currentTimeMillis()): String {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
    val that = java.util.Calendar.getInstance().apply { timeInMillis = t }
    val sameDay = cal.get(java.util.Calendar.YEAR) == that.get(java.util.Calendar.YEAR) && cal.get(java.util.Calendar.DAY_OF_YEAR) == that.get(java.util.Calendar.DAY_OF_YEAR)
    val pattern = when {
        sameDay -> "HH:mm"
        now - t < 6 * 24 * 3_600_000L -> "EEE HH:mm"
        else -> "d MMM"
    }
    return java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()).format(java.util.Date(t))
}
