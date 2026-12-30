package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.domain.model.QuickDial
import com.contacts.phone.sms.call.blocker.domain.model.QuickSlot
import com.contacts.phone.sms.call.blocker.ui.home.QuickLock
import org.junit.Assert.assertEquals
import org.junit.Test

class QuickDialTest {
    @Test fun aPersonHoldsOneKeyAndANewOneReplacesTheOld() {
        val map = mapOf(2 to "111", 3 to "222")
        assertEquals(mapOf(3 to "111"), QuickDial.put(map, 3, "111") { it == "111" })
        assertEquals(map + (4 to "333"), QuickDial.put(map, 4, "333") { it == "333" })
    }

    @Test fun savedKeysComeBackAndDamagedLinesAreSkipped() {
        val map = mapOf(2 to "+91 98200 14523", 9 to "*121#")
        assertEquals(map, QuickDial.decode(QuickDial.encode(map)))
        assertEquals(mapOf(5 to "7"), QuickDial.decode("1=9\n\nx=2\n6=\n5=7"))
    }

    @Test fun theShortNameSkipsEmoji() {
        assertEquals("AP", QuickSlot(2, "1", "❤️❤️ AP ❤️❤️").short)
        assertEquals("❤️", QuickSlot(2, "1", "❤️").short)
        assertEquals("1", QuickSlot(2, "1", null).short)
    }

    @Test fun aLockedKeyOpensAloneAndAUsedOneIsNeverLocked() {
        val keys = (5..9).toSet()
        assertEquals(listOf(5, 7, 8, 9), (2..9).filter { QuickLock.shut(it, used = false, keys, open = setOf("6")) })
        assertEquals(false, QuickLock.shut(5, used = true, keys, open = emptySet()))
    }
}
