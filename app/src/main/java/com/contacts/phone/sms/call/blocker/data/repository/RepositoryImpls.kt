package com.contacts.phone.sms.call.blocker.data.repository

import android.Manifest
import com.contacts.phone.sms.call.blocker.data.local.SettingsStore
import com.contacts.phone.sms.call.blocker.data.source.NumberInfoSource
import com.contacts.phone.sms.call.blocker.data.source.PhoneDataSource
import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.ContactDetail
import com.contacts.phone.sms.call.blocker.domain.model.ContactRef
import com.contacts.phone.sms.call.blocker.domain.model.NumberInfo
import com.contacts.phone.sms.call.blocker.domain.repository.CallLogRepository
import com.contacts.phone.sms.call.blocker.domain.repository.ContactsRepository
import com.contacts.phone.sms.call.blocker.domain.repository.NumberInfoRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Some phones' contacts and call-log providers throw (access taken away mid-read, provider restarting): that reads as "nothing found". */
private inline fun <T> orNull(read: () -> T): T? = runCatching(read).getOrNull()

class ContactsRepositoryImpl(private val src: PhoneDataSource, private val io: CoroutineDispatcher = Dispatchers.IO) : ContactsRepository {
    override val hasAccess get() = src.has(Manifest.permission.READ_CONTACTS)
    override suspend fun contacts(): List<Contact> = withContext(io) { src.contacts() }
    override suspend fun detail(id: Long): ContactDetail? = withContext(io) { orNull { src.detail(id) } }
    override suspend fun findByNumber(number: String): ContactRef? = withContext(io) { orNull { src.findByNumber(number) } }
    override suspend fun setStarred(id: Long, starred: Boolean) { withContext(io) { orNull { src.setStarred(id, starred) } } }
    override suspend fun setPhoto(id: Long, jpeg: ByteArray?): Boolean = withContext(io) { orNull { src.setPhoto(id, jpeg) } == true }
}

class CallLogRepositoryImpl(private val src: PhoneDataSource, private val io: CoroutineDispatcher = Dispatchers.IO) : CallLogRepository {
    override val hasAccess get() = src.has(Manifest.permission.READ_CALL_LOG)
    override suspend fun calls(liveNames: Boolean, limit: Int): List<CallEntry> = withContext(io) { src.calls(limit, liveNames) }
    override suspend fun latestNumber(): String? = withContext(io) { orNull { src.calls(1).firstOrNull()?.number?.takeIf { it.isNotBlank() } } }
}

class NumberInfoRepositoryImpl(
    private val src: NumberInfoSource,
    private val store: SettingsStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : NumberInfoRepository {
    override val countryCode: String by lazy { src.countryCode() }
    override suspend fun info(raw: String): NumberInfo? = withContext(io) { src.info(raw) }
    override var recentLookups: List<String>
        get() = store.lookups
        set(v) { store.lookups = v }
}
