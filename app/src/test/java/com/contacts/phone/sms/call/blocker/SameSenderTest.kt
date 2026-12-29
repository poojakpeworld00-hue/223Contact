package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.data.source.sameSender
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SameSenderTest {
    @Test fun senderIdsMatchOnlyThemselves() {
        assertTrue(sameSender("AB-TESTCO-S", "ab-testco-s"))
        assertFalse(sameSender("AB-TESTCO-S", "CD-SAMPLE-S"))
        assertFalse(sameSender("AB-TESTCO-S", "5550100123"))
    }
}
