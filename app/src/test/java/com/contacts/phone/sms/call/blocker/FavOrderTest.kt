package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.inOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class FavOrderTest {
    private fun people(vararg ids: Long) = ids.map { Contact(it, "P$it", "$it", "Mobile", true) }
    private fun List<Contact>.ids() = map { it.id }

    @Test fun savedOrderFirstThenNewOnes() {
        val p = people(1, 2, 3, 4)
        assertEquals(listOf(1L, 2, 3, 4), p.inOrder(emptyList()).ids())
        // 9 is no longer a favourite; 2 and 4 were added after the last drag
        assertEquals(listOf(3L, 1, 2, 4), p.inOrder(listOf(3, 9, 1)).ids())
    }
}
