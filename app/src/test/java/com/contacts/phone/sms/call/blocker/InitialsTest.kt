package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.ui.common.initials
import org.junit.Assert.assertEquals
import org.junit.Test

class InitialsTest {
    @Test fun names() {
        assertEquals("AS", initials("Ananya Shah"))
        assertEquals("A", initials("❤️❤️ AP ❤️❤️"))
        assertEquals("A", initials("❤️AP"))
        assertEquals("P", initials("Pu🐵❤️Ju"))
        assertEquals("#", initials("+91 98765 43210"))
        assertEquals("#", initials("❤️"))
        assertEquals("#", initials(""))
    }
}
