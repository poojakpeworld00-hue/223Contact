package com.contacts.phone.sms.call.blocker.domain.repository

import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallerIdSettings
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.ContactDetail
import com.contacts.phone.sms.call.blocker.domain.model.ContactRef
import com.contacts.phone.sms.call.blocker.domain.model.NumberInfo
import com.contacts.phone.sms.call.blocker.domain.model.RemoteCaller
import com.contacts.phone.sms.call.blocker.domain.model.ThemeMode
import kotlinx.coroutines.flow.StateFlow

/** Contracts the domain needs; the data layer implements them. */

interface ContactsRepository {
    val hasAccess: Boolean
    suspend fun contacts(): List<Contact>
    suspend fun detail(id: Long): ContactDetail?
    suspend fun findByNumber(number: String): ContactRef?
    suspend fun setStarred(id: Long, starred: Boolean)
    /** Saves [jpeg] as the contact's picture in the phone; null removes it. False when the phone refused. */
    suspend fun setPhoto(id: Long, jpeg: ByteArray?): Boolean
}

interface CallLogRepository {
    val hasAccess: Boolean
    /** [liveNames] false: the call log's own cached names, without a contacts lookup per number (fast, possibly stale). [limit]: only the newest ones. */
    suspend fun calls(liveNames: Boolean = true, limit: Int = Int.MAX_VALUE): List<CallEntry>
    suspend fun latestNumber(): String?
}

interface NumberInfoRepository {
    /** "+91" for the phone's SIM or network country. */
    val countryCode: String
    suspend fun info(raw: String): NumberInfo?
    var recentLookups: List<String>
}

/** The caller-ID server: names numbers, and stores the contacts users chose to share. */
interface CallerDirectoryRepository {
    /** Null when offline, timed out or unknown. */
    suspend fun lookup(e164: String): RemoteCaller?
    suspend fun upload(contacts: List<Contact>): Boolean
    suspend fun deleteUploaded(): Boolean
}

interface SettingsRepository {
    val theme: StateFlow<ThemeMode>
    fun setTheme(mode: ThemeMode)
    var onboarded: Boolean
    var language: String
    var callerId: CallerIdSettings
    var recentsSeen: Long
    /** Null until the user answers the share prompt. */
    var shareContacts: Boolean?
    /** The server holds this install's contacts. */
    var contactsUploaded: Boolean
    var marketingUser: Boolean
    /** App opens that showed the Recents swipe hint; jumps to the limit once the user swipes a call. */
    var swipeHints: Int
    /** Contact ids of the favourites, in the order the user dragged them to. */
    var favOrder: List<Long>
    /** The first Reorder tap on Favourites showed how to drag. */
    var reorderHinted: Boolean
    /** Keypad key → number called by a long press (QuickDial). */
    var quickDial: Map<Int, String>
}

/** Short-lived state between phone-state broadcasts. */
interface CallSessionRepository {
    var inCall: Boolean
    var lastNumber: String?
    /** The phone rang for this call (incoming or missed). */
    var rang: Boolean
    /** When the call was picked up or dialled; 0 = not answered. */
    var answeredAt: Long
}

enum class NumberProblem { EMPTY, INVALID, EMERGENCY }

/** The in-app block list. Matching ignores format: "+91 98201 77310" and "098201 77310" are the same number. */
interface BlockListRepository {
    val blocked: kotlinx.coroutines.flow.StateFlow<List<com.contacts.phone.sms.call.blocker.domain.model.BlockedNumber>>
    fun isBlocked(number: String): Boolean
    /** Why a typed [number] can't be blocked, or null when it can. */
    fun problem(number: String): NumberProblem?
    /** False (nothing stored) when [problem] finds the number empty, invalid or an emergency number. */
    fun block(number: String): Boolean
    fun unblock(number: String)
    /** A call from [number] was turned away. */
    fun stopped(number: String)
}
