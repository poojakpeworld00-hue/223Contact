package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallType
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.usecase.SearchContactsUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.searchCalls
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchCallsTest {
    private fun c(name: String?, number: String) = CallEntry(number, name, CallType.Incoming, 0L, 0L, null, null)
    private val asha = c("Asha Patel", "+919820012345")
    private val unknown = c(null, "022 5550 100")
    private val all = listOf(asha, unknown)

    @Test fun bestNameFirst() {
        val names = listOf("Ajay", "Ravi Jayesh", "Sanjay", "Jayesh", "\u2764 Jay", "Jay")
        val want = listOf("Jay", "Jayesh", "Ravi Jayesh", "\u2764 Jay", "Ajay", "Sanjay")
        assertEquals(want, searchCalls(names.map { c(it, "1") }, "jay").map { it.name })
        assertEquals(want, SearchContactsUseCase()(names.mapIndexed { i, n -> Contact(i.toLong(), n, "1", "", false) }, "JAY").map { it.name })
    }

    @Test fun findsByNameOrDigits() {
        assertEquals(all, searchCalls(all, " "))
        assertEquals(listOf(asha), searchCalls(all, "patel"))
        assertEquals(listOf(asha), searchCalls(all, "98200 12"))
        assertEquals(listOf(unknown), searchCalls(all, "0225550"))
        assertEquals(emptyList<CallEntry>(), searchCalls(all, "ravi 1")) // the 1 alone must not match numbers
    }
}
