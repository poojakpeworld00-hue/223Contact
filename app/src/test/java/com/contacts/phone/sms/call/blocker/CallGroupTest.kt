package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.data.source.callType
import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallFilter
import com.contacts.phone.sms.call.blocker.domain.model.CallType
import com.contacts.phone.sms.call.blocker.domain.usecase.FilterCallsUseCase
import org.junit.Assert.assertEquals
import org.junit.Test

class CallGroupTest {
    private val group = FilterCallsUseCase()
    private val day = 86_400_000L
    private val noon = 1_800_000_000_000L - 1_800_000_000_000L % day + day / 2
    private fun call(n: String, t: CallType, at: Long) = CallEntry(n, null, t, at, 0, null, null)

    @Test fun backToBackMissedBecomeOneRow() {
        val rows = group(List(6) { call("+917046024874", CallType.Missed, noon - it * 60_000L) }, CallFilter.All)
        assertEquals(listOf(6), rows.map { it.count })
        assertEquals(noon, rows[0].date)
    }

    @Test fun otherTypeOrNumberSplitsRun() {
        val rows = group(listOf(
            call("+91 70460 24874", CallType.Missed, noon),
            call("+917046024874", CallType.Missed, noon - 1),
            call("+917046024874", CallType.Incoming, noon - 2),
            call("+917046024874", CallType.Missed, noon - 3),
            call("9824158407", CallType.Missed, noon - 4),
        ), CallFilter.All)
        assertEquals(listOf(2, 1, 1, 1), rows.map { it.count })
    }

    @Test fun missedFilterGroupsAcrossOtherTypes() =
        assertEquals(listOf(3), group(listOf(
            call("1", CallType.Missed, noon), call("1", CallType.Incoming, noon - 1), call("1", CallType.Missed, noon - 2), call("1", CallType.Missed, noon - 3),
        ), CallFilter.Missed).map { it.count })

    /** Call-log types: 1 incoming, 2 outgoing, 3 missed, 5 rejected, 6 blocked. */
    @Test fun declinedAndBlockedAreNotMissed() {
        val calls = listOf(1, 2, 3, 5, 6).mapIndexed { i, t -> call("$i", callType(t), noon - i) }
        assertEquals(listOf("2"), calls.filter { it.missed }.map { it.number })
        assertEquals(listOf("4"), calls.filter { it.blocked }.map { it.number })
        assertEquals(listOf("2"), group(calls, CallFilter.Missed).map { it.number })
        assertEquals(listOf("0", "3", "4"), group(calls, CallFilter.Incoming).map { it.number })
    }

    @Test fun differentDaysStaySeparate() =
        assertEquals(2, group(listOf(call("1", CallType.Missed, noon), call("1", CallType.Missed, noon - day)), CallFilter.All).size)

    @Test fun privateNumbersNeverMerge() =
        assertEquals(2, group(listOf(call("", CallType.Missed, noon), call("", CallType.Missed, noon - 1)), CallFilter.All).size)
}
