package com.contacts.phone.sms.call.blocker

import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.repository.CallerDirectoryRepository
import com.contacts.phone.sms.call.blocker.domain.repository.ContactsRepository
import com.contacts.phone.sms.call.blocker.domain.repository.SettingsRepository
import com.contacts.phone.sms.call.blocker.domain.usecase.SyncContactsUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

/** The phone book goes to the server once per install. */
class SyncContactsTest {
    private var uploads = 0
    private var serverOk = true
    private var gate: CompletableDeferred<Unit>? = null
    private val started = CompletableDeferred<Unit>()
    private val saved = mutableMapOf<String, Any?>("ShareContacts" to true, "ContactsUploaded" to false)

    private inline fun <reified T> fake(crossinline answer: (String, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, m, a -> answer(m.name, a ?: emptyArray()) } as T

    private val settings = fake<SettingsRepository> { n, a -> if (n.startsWith("set")) { saved[n.drop(3)] = a[0]; Unit } else saved[n.drop(3)] }
    private val contacts = fake<ContactsRepository> { n, _ -> if (n == "getHasAccess") true else listOf(Contact(1, "Sample", "+12025550123", "", false)) }
    private val directory = object : CallerDirectoryRepository {
        override suspend fun lookup(e164: String) = null
        override suspend fun upload(contacts: List<Contact>): Boolean { uploads++; started.complete(Unit); gate?.await(); return serverOk }
        override suspend fun deleteUploaded() = true
    }
    /** A new use case = a new app launch. */
    private fun launchApp() = SyncContactsUseCase(contacts, directory, settings)

    @Test fun uploadsOnceAcrossLaunches() = runBlocking {
        repeat(3) { val sync = launchApp(); repeat(3) { sync() } }
        assertEquals(1, uploads)
    }

    @Test fun failedUploadIsTriedOncePerLaunchUntilItWorks() = runBlocking {
        serverOk = false
        launchApp().let { it(); it() }
        assertEquals(1, uploads)
        serverOk = true
        launchApp()(); launchApp()()
        assertEquals(2, uploads)
    }

    @Test fun leavingHomeMidwayDoesNotUploadAgain() = runBlocking {
        gate = CompletableDeferred()
        val home = launch { launchApp()() }
        started.await()
        val leave = launch { home.cancelAndJoin() }
        kotlinx.coroutines.yield()
        gate!!.complete(Unit)
        leave.join()
        launchApp()()
        assertEquals(1, uploads)
    }
}
