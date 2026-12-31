package com.contacts.phone.sms.call.blocker.domain.usecase

import com.contacts.phone.sms.call.blocker.domain.model.QuickSlot
import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallFilter
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.ContactAccount
import com.contacts.phone.sms.call.blocker.domain.model.Frequent
import com.contacts.phone.sms.call.blocker.domain.model.LookupResult
import com.contacts.phone.sms.call.blocker.domain.repository.CallLogRepository
import com.contacts.phone.sms.call.blocker.domain.repository.CallerDirectoryRepository
import com.contacts.phone.sms.call.blocker.domain.repository.ContactsRepository
import com.contacts.phone.sms.call.blocker.domain.repository.NumberInfoRepository
import com.contacts.phone.sms.call.blocker.domain.repository.SettingsRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class GetContactsUseCase(private val repo: ContactsRepository) {
    suspend operator fun invoke(): List<Contact> = repo.contacts()
}

/** The accounts the contacts are stored in, with how many each holds; someone kept in two counts in both. */
fun accountsOf(contacts: List<Contact>): List<Pair<ContactAccount, Int>> =
    contacts.flatMap { it.accounts }.groupingBy { it }.eachCount().toList().sortedWith(compareBy({ it.first.kind }, { it.first.name }))

class GetCallLogUseCase(private val repo: CallLogRepository) {
    suspend operator fun invoke(liveNames: Boolean = true): List<CallEntry> = repo.calls(liveNames)
}

/** The quick-dial keys in use, with their contacts' current names. */
class GetQuickDialUseCase(private val settings: SettingsRepository, private val contacts: ContactsRepository) {
    suspend operator fun invoke(): List<QuickSlot> =
        settings.quickDial.toSortedMap().map { (key, number) -> contacts.findByNumber(number).let { QuickSlot(key, number, it?.name, it?.photo) } }
}

class ToggleFavoriteUseCase(private val repo: ContactsRepository) {
    suspend operator fun invoke(id: Long, starred: Boolean) = repo.setStarred(id, starred)
}

/** Contact id for a number if it is saved, for opening a call's contact. */
class FindContactUseCase(private val repo: ContactsRepository) {
    suspend operator fun invoke(number: String) = repo.findByNumber(number)
}

/** Offline facts, the saved contact that owns the number, else the caller-ID server's name and spam flag. */
class LookupNumberUseCase(
    private val info: NumberInfoRepository,
    private val contacts: ContactsRepository,
    private val directory: CallerDirectoryRepository,
) {
    val countryCode get() = info.countryCode
    val recent get() = info.recentLookups

    /** Adds the country code ([code], default the SIM's) when the user typed a local number. */
    fun normalize(input: String, code: String = info.countryCode): String =
        input.trim().let { if (it.startsWith("+")) it else code + it.filter(Char::isDigit).trimStart('0') }

    fun clearRecent() { info.recentLookups = emptyList() }
    fun removeRecent(n: String) { info.recentLookups = info.recentLookups.filter { it != n } }

    /** [alwaysRemote]: ask the server even for a saved number (Number Lookup shows the names others saved it under); calls skip it. */
    suspend operator fun invoke(raw: String, remember: Boolean = false, alwaysRemote: Boolean = false): LookupResult? {
        val i = info.info(raw) ?: return null
        val saved = contacts.findByNumber(i.e164) ?: contacts.findByNumber(raw)
        val r = LookupResult(i, saved, if (saved == null || alwaysRemote) directory.lookup(i.e164) else null)
        if (remember) info.recentLookups = listOf(r.raw) + info.recentLookups.filter { it != r.raw }
        return r
    }
}

/**
 * Uploads the phone book once, only after the user agreed to share it. Keep ONE instance per process:
 * the lock makes concurrent callers wait and then see `contactsUploaded`, so the request is never sent twice.
 * A failed upload is retried at most once per app launch, or when the user turns sharing on again ([force]).
 */
class SyncContactsUseCase(
    private val contacts: ContactsRepository,
    private val directory: CallerDirectoryRepository,
    private val settings: SettingsRepository,
) {
    private val lock = Mutex()
    private var triedThisLaunch = false

    suspend operator fun invoke(force: Boolean = false): Boolean = lock.withLock {
        if (settings.shareContacts != true || settings.contactsUploaded || !contacts.hasAccess) return false
        if (triedThisLaunch && !force) return false
        triedThisLaunch = true
        val list = contacts.contacts()
        if (list.isEmpty()) return false
        // Not cancelled when Home closes midway: the server could have the contacts with nothing saved here, and they would go again.
        withContext(NonCancellable) { directory.upload(list).also { if (it) settings.contactsUploaded = true } }
    }
}

/** On: remember consent and upload. Off: stop future uploads and delete what the server holds. Returns false if the server call failed. */
class SetContactSharingUseCase(
    private val settings: SettingsRepository,
    private val directory: CallerDirectoryRepository,
    private val sync: SyncContactsUseCase,
) {
    suspend operator fun invoke(on: Boolean): Boolean {
        settings.shareContacts = on
        if (on) return sync(force = true) || settings.contactsUploaded
        // Always ask the server: an upload can land after the app died before saving `contactsUploaded`. Nothing stored is still a 2xx.
        return directory.deleteUploaded().also { if (it) settings.contactsUploaded = false }
    }
}

// ---- Pure rules (no repository): kept here so they are tested without Android ----

private val WORD_GAP = Regex("[^\\p{L}\\p{M}\\p{N}]+")

/** How well [name] answers [q], best first: 0 is exactly it, 1 starts with it, 2 has a word starting with it ("Ravi Jay"), 3 contains it ("Ajay"); null: not at all. */
fun nameRank(name: String, q: String): Int? = when {
    !name.contains(q, true) -> null
    name.equals(q, true) -> 0
    name.startsWith(q, true) -> 1
    name.split(WORD_GAP).any { it.startsWith(q, true) } -> 2
    else -> 3
}

/** Calls whose name contains [query], best match first ([nameRank]), or, for a query without letters, whose number contains its digits; newest first within each. */
fun searchCalls(calls: List<CallEntry>, query: String): List<CallEntry> {
    val q = query.trim()
    if (q.isEmpty()) return calls
    val digits = if (q.any(Char::isLetter)) "" else q.filter(Char::isDigit)
    return calls.mapNotNull { c ->
        val rank = c.name?.let { nameRank(it, q) } ?: if (digits.isNotEmpty() && c.number.filter(Char::isDigit).contains(digits)) 4 else null
        rank?.let { c to it }
    }.sortedBy { it.second }.map { it.first }
}

class FilterCallsUseCase {
    operator fun invoke(calls: List<CallEntry>, filter: CallFilter): List<CallEntry> = calls.filter {
        when (filter) {
            CallFilter.Missed -> it.missed
            CallFilter.Incoming -> it.incoming
            CallFilter.Outgoing -> it.outgoing
            CallFilter.All -> true
        }
    }.fold(ArrayList<CallEntry>()) { rows, c ->
        // Back-to-back calls from one number, of one type, on one day, become one row "(n)", like the stock dialer.
        val last = rows.lastOrNull()
        if (last != null && last.type == c.type && digits(last.number).let { it.isNotEmpty() && it == digits(c.number) } && sameDay(last.date, c.date))
            rows[rows.lastIndex] = last.copy(count = last.count + c.count)
        else rows += c
        rows
    }

    private fun digits(n: String) = n.filter(Char::isDigit)
    private fun sameDay(a: Long, b: Long): Boolean {
        val x = java.util.Calendar.getInstance().apply { timeInMillis = a }
        val y = java.util.Calendar.getInstance().apply { timeInMillis = b }
        return x.get(java.util.Calendar.YEAR) == y.get(java.util.Calendar.YEAR) && x.get(java.util.Calendar.DAY_OF_YEAR) == y.get(java.util.Calendar.DAY_OF_YEAR)
    }
}

/** Smart search: names by [nameRank], then number matches. */
class SearchContactsUseCase {
    operator fun invoke(contacts: List<Contact>, query: String): List<Contact> {
        val q = query.trim()
        if (q.isEmpty()) return contacts
        val digits = q.filter(Char::isDigit)
        fun rank(c: Contact): Int? = nameRank(c.name, q) ?: if (digits.isNotEmpty() && c.number.filter(Char::isDigit).contains(digits)) 4 else null
        // Stable sort: each rank keeps the A–Z order the contacts came in.
        return contacts.mapNotNull { c -> rank(c)?.let { c to it } }.sortedBy { it.second }.map { it.first }
    }
}

/** Contacts whose number contains the typed digits, or whose name spells them on a phone keypad. */
class KeypadMatchUseCase {
    private val keys = mapOf('2' to "abc", '3' to "def", '4' to "ghi", '5' to "jkl", '6' to "mno", '7' to "pqrs", '8' to "tuv", '9' to "wxyz")

    private val digitOf = keys.flatMap { (d, letters) -> letters.map { it to d } }.toMap()

    private class Entry(val contact: Contact, val digits: String, val words: List<String>)
    // Spelled once per contact list, so each key press only compares.
    private var source: List<Contact>? = null
    private var entries: List<Entry> = emptyList()

    fun t9(name: String) = name.lowercase().map { digitOf[it] ?: it }.joinToString("")

    private fun entries(contacts: List<Contact>): List<Entry> {
        if (contacts !== source) { entries = contacts.map { Entry(it, it.number.filter(Char::isDigit), t9(it.name).split(' ')) }; source = contacts }
        return entries
    }

    operator fun invoke(contacts: List<Contact>, typed: String, limit: Int = 4): List<Contact> {
        if (typed.isEmpty()) return emptyList()
        return entries(contacts).asSequence()
            .filter { e -> e.digits.contains(typed) || e.words.any { it.startsWith(typed) } }
            .take(limit).map { it.contact }.toList()
    }

    /** The saved contact for a full number (10+ digits), compared on the last 10 digits so "+91" or a leading 0 still match. */
    fun exact(contacts: List<Contact>, typed: String): Contact? {
        val d = typed.filter(Char::isDigit)
        if (d.length < 10) return null
        return entries(contacts).firstOrNull { it.digits.takeLast(10) == d.takeLast(10) }?.contact
    }
}

/** Offline location, carrier and line type of a number, without asking the caller-ID server. */
class GetNumberInfoUseCase(private val info: NumberInfoRepository) {
    suspend operator fun invoke(raw: String) = info.info(raw)
}

/** Saved people called most in the last week. */
class FrequentContactsUseCase {
    operator fun invoke(calls: List<CallEntry>, now: Long, limit: Int = 8): List<Frequent> {
        val weekAgo = now - 7 * 24 * 60 * 60 * 1000L
        return calls.filter { it.date > weekAgo && it.name != null }.groupBy { it.name!! }
            .map { (name, list) -> Frequent(name, list.first().number, list.size, list.first().photo) }
            .sortedByDescending { it.calls }.take(limit)
    }
}
