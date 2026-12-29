package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.domain.model.AccountKind
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.ContactAccount
import com.contacts.phone.sms.call.blocker.domain.model.accountKind
import com.contacts.phone.sms.call.blocker.domain.usecase.accountsOf
import org.junit.Assert.assertEquals
import org.junit.Test

class ContactAccountTest {
    @Test fun phoneMakersNamesAreRecognised() {
        assertEquals(AccountKind.Google, accountKind("com.google"))
        listOf(null, "Local Phone Account", "vnd.sec.contact.phone", "com.android.huawei.phone", "com.oplus.contacts.device").forEach { assertEquals(it, AccountKind.Phone, accountKind(it)) }
        listOf("SIM Account", "USIM Account", "vnd.sec.contact.sim", "vnd.sec.contact.sim2", "com.android.contacts.sim", "com.oplus.contacts.sim").forEach { assertEquals(it, AccountKind.Sim, accountKind(it)) }
        assertEquals(AccountKind.WhatsApp, accountKind("com.whatsapp.w4b"))
        listOf("org.telegram.messenger", "com.simplemobiletools.contacts", "com.microsoft.office.outlook").forEach { assertEquals(it, AccountKind.Other, accountKind(it)) }
    }

    @Test fun someoneInTwoAccountsCountsInBoth() {
        val g = ContactAccount(AccountKind.Google, "a@example.com")
        val sim = ContactAccount(AccountKind.Sim, "SIM1")
        fun c(id: Long, vararg a: ContactAccount) = Contact(id, "A", "1", "", false, accounts = a.toList())
        assertEquals(listOf(g to 2, sim to 1), accountsOf(listOf(c(1, sim, g), c(2, g), c(3))))
    }
}
