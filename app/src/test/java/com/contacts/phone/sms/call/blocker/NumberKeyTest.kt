package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.data.local.NumberKey
import org.junit.Assert.assertEquals
import org.junit.Test

class NumberKeyTest {
    private fun same(a: String, b: String) = NumberKey(a, "IN").same(NumberKey(b, "IN"))

    @Test fun oneNumberInAnyFormat() {
        assertEquals(true, same("+91 98201 77310", "098201 77310"))
        assertEquals(true, same("9820177310", "+919820177310"))
        assertEquals(true, same("57575", "575-75"))
    }

    @Test fun otherNumbersStayApart() {
        assertEquals(false, same("+91 98201 77310", "+91 98201 77311"))
        assertEquals(false, same("+1 98201 77310", "+91 98201 77310"))
        assertEquals(false, same("", ""))
        assertEquals(false, same("AD-HDFCBK", "9820177310"))
    }
}
