package com.contacts.phone.sms.call.blocker.domain.model

import java.util.Calendar

/** Settings' Today numbers: calls since midnight, and their count per 2-hour slot (12 bars). */
data class TodayCalls(val calls: Int, val missed: Int, val blocked: Int, val slots: List<Int>) {
    companion object {
        fun of(all: List<CallEntry>, now: Long): TodayCalls {
            val start = startOfDay(now)
            val today = all.filter { it.date >= start }
            return TodayCalls(
                today.size, today.count { it.missed }, today.count { it.blocked },
                List(12) { k -> today.count { it.date >= start + k * SLOT && it.date < start + (k + 1) * SLOT } },
            )
        }

        private const val SLOT = 7_200_000L
    }
}

fun startOfDay(t: Long): Long = Calendar.getInstance().apply {
    timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis
