package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallType
import com.contacts.phone.sms.call.blocker.domain.model.TodayCalls
import com.contacts.phone.sms.call.blocker.domain.model.startOfDay
import org.junit.Assert.assertEquals
import org.junit.Test

class TodayCallsTest {
    @Test fun countsOnlyTodayAndSlotsByTwoHours() {
        val day = startOfDay(1_798_000_000_000L)
        val h = 3_600_000L
        fun call(type: CallType, at: Long) = CallEntry("1", null, type, at, 0, null, null)
        val t = TodayCalls.of(
            listOf(call(CallType.Missed, day - 1), call(CallType.Missed, day), call(CallType.Blocked, day + 2 * h), call(CallType.Outgoing, day + 3 * h)),
            day + 12 * h,
        )
        assertEquals(listOf(3, 1, 1), listOf(t.calls, t.missed, t.blocked))
        assertEquals(listOf(1, 2) + List(10) { 0 }, t.slots)
    }
}
