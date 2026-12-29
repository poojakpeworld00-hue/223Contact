package com.contacts.phone.sms.call.blocker.ui.home

import android.content.Context
import android.content.res.ColorStateList
import android.text.format.DateUtils
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.databinding.HomeCallRowBinding
import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallType
import com.contacts.phone.sms.call.blocker.ui.common.callTime
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// A call as Recents and its search page draw it.

internal fun Context.callMeta(c: CallEntry): String {
    val parts = mutableListOf<String>()
    when (c.type) {
        CallType.Missed -> parts += getString(R.string.home_missed)
        CallType.Rejected -> parts += getString(R.string.home_declined)
        CallType.Blocked -> parts += getString(R.string.home_tab_blocked)
        else -> c.label?.takeIf { it.isNotBlank() }?.let(parts::add)
    }
    if (c.name == null) c.location?.takeIf { it.isNotBlank() }?.let(parts::add)
    if (!c.missed && c.duration > 0) parts += if (c.duration < 60) getString(R.string.home_sec, c.duration.toInt()) else getString(R.string.home_min, (c.duration / 60).toInt())
    return parts.joinToString(getString(R.string.home_meta_sep))
}

/** A row's second line: the time first (with the day when it isn't today), so a long line never cuts it. */
internal fun Context.callTimeAndMeta(c: CallEntry): String {
    val old = System.currentTimeMillis() - c.date >= 6 * DateUtils.DAY_IN_MILLIS
    val time = if (old) SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date(c.date)) else callTime(c.date)
    return listOf(time, callMeta(c)).filter { it.isNotBlank() }.joinToString(getString(R.string.home_meta_sep))
}

/** Everything but the taps. */
internal fun HomeCallRowBinding.bindCall(c: CallEntry, rule: Boolean) {
    val ctx = root.context
    val red = ctx.col(R.color.danger)
    rowRule.isVisible = rule
    rowAvatar.bind(c.name ?: c.number, unknown = c.name == null, c.photo)
    rowName.text = c.name ?: c.number
    rowName.setTextColor(if (c.missed) red else ctx.col(R.color.text))
    rowCount.isVisible = c.count > 1
    rowCount.text = " (${c.count})"
    // Design "HomeRecents": weight 500; grey on a normal row, the name's red at 75% on a missed one.
    rowCount.setTextColor(if (c.missed) ColorUtils.setAlphaComponent(red, 191) else ctx.col(R.color.text2))
    rowTypeIcon.setImageResource(if (c.outgoing) R.drawable.ic_call_out_w22 else R.drawable.ic_call_in_w22)
    rowTypeIcon.imageTintList = ColorStateList.valueOf(if (c.missed) red else ctx.col(R.color.text2))
    rowMeta.text = ctx.callTimeAndMeta(c)
    rowCall.contentDescription = ctx.getString(R.string.home_call_person, c.name ?: c.number)
}
