package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.usecase.KeypadMatchUseCase
import org.junit.Assert.assertEquals
import org.junit.Test

class KeypadMatchTest {
    private fun list(vararg p: Pair<String, String>) = p.mapIndexed { i, (n, d) -> Contact(i.toLong(), n, d, "Mobile", false) }

    @Test fun matchesNameDigitsAndFullNumberAndFollowsANewList() {
        val m = KeypadMatchUseCase()
        val a = list("Asha Rao" to "+91 98765 43210", "Ravi" to "12345")
        assertEquals(listOf("Asha Rao"), m(a, "726").map { it.name })
        assertEquals(listOf("Ravi"), m(a, "234").map { it.name })
        assertEquals("Asha Rao", m.exact(a, "09876543210")?.name)
        assertEquals(listOf("Sam"), m(list("Sam" to "555"), "726").map { it.name })
    }
}
