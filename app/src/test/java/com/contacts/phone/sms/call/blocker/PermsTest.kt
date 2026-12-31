package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.navigation.FirstRunSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermsTest {
    @Test fun placesUseDefaultsWhenBlank() {
        assertEquals(setOf("splash", "language", "onboarding", "home"), Perms.places(null, "notification"))
        assertEquals(setOf("home"), Perms.places("", "contacts"))
        assertEquals(emptySet<String>(), Perms.places(null, "sms"))
    }

    @Test fun placesParseRcAndOff() {
        assertEquals(setOf("splash", "home"), Perms.places(" Splash , home ,", "phone_state"))
        assertEquals(emptySet<String>(), Perms.places("home,off", "contacts"))
    }

    @Test fun mayAskOncePerPlaceAndTwiceInAll() {
        assertTrue(Perms.mayAsk(0, emptySet(), "home"))
        assertFalse(Perms.mayAsk(1, setOf("home"), "home"))
        assertTrue(Perms.mayAsk(1, setOf("splash"), "home"))
        assertFalse(Perms.mayAsk(Perms.MAX_ASKS, setOf("splash", "language"), "home"))
    }

    @Test fun specialAccessAsksEveryOpen() {
        assertTrue(Perms.mayAskSpecial(500, 0, false))
        assertFalse(Perms.mayAskSpecial(0, 0, true))
        assertTrue(Perms.mayAskSpecial(2, 3, false))
        assertFalse(Perms.mayAskSpecial(3, 3, false))
    }

    @Test fun allowOrderDefaultsAndRc() {
        assertEquals(listOf(Perms.P.CALL_LOG, Perms.P.CONTACTS, Perms.P.SMS, Perms.P.OVERLAY), Perms.allowOrder(null, "recents"))
        assertEquals(listOf(Perms.P.SMS, Perms.P.CONTACTS, Perms.P.CALL_LOG, Perms.P.OVERLAY), Perms.allowOrder("", "sms"))
        assertEquals(listOf(Perms.P.CONTACTS, Perms.P.CALL_LOG), Perms.allowOrder("contacts, nope, call_log, contacts", "contacts"))
        assertEquals(emptyList<Perms.P>(), Perms.allowOrder("off", "recents"))
    }

    @Test fun firstRunOrderNames() {
        assertEquals(listOf("language", "fsi", "intro", "overlay", "default_caller", "sms"), FirstRunSteps.names(null))
        assertEquals(listOf("intro", "language"), FirstRunSteps.names("Intro, bogus, language, intro"))
    }

    @Test fun introPagesFromRc() {
        assertEquals(listOf(0, 1, 2, 3), FirstRunSteps.introNumbers(null))
        assertEquals(listOf(2, 0), FirstRunSteps.introNumbers("ONB_3, onb_9, onb_1, onb_3"))
        assertEquals(emptyList<Int>(), FirstRunSteps.introNumbers("off"))
    }

    @Test fun autoNextNeedsBothKeys() {
        assertEquals(5000L, FirstRunSteps.autoNextMs(true, 5))
        assertEquals(0L, FirstRunSteps.autoNextMs(true, 0))
        assertEquals(0L, FirstRunSteps.autoNextMs(false, 5))
    }
}
