package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.ui.home.KeypadSize
import org.junit.Assert.assertEquals
import org.junit.Test

class KeypadSizeTest {
    @Test fun dragSnapsToTheNearestSize() {
        assertEquals(KeypadSize.Small, KeypadSize.nearest(55f, false, 999f))
        assertEquals(KeypadSize.Normal, KeypadSize.nearest(64f, false, 999f))
        assertEquals(KeypadSize.Large, KeypadSize.nearest(70f, true, 999f))
    }

    @Test fun shortScreensCapTheKeysButNeverBelowSmall() {
        assertEquals(74f, KeypadSize.Large.key(false, 74f), 0f)
        assertEquals(50f, KeypadSize.Large.key(false, 20f), 0f)
    }

    @Test fun tapCyclesAndBadStoredValueIsNormal() {
        assertEquals(KeypadSize.Small, KeypadSize.Large.next())
        assertEquals(KeypadSize.Normal, KeypadSize.of(7))
    }
}
