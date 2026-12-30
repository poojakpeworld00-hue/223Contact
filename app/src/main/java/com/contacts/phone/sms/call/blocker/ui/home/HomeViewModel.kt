package com.contacts.phone.sms.call.blocker.ui.home

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallFilter
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.ContactAccount
import com.contacts.phone.sms.call.blocker.domain.model.Frequent
import com.contacts.phone.sms.call.blocker.domain.model.NumberInfo
import com.contacts.phone.sms.call.blocker.domain.model.inOrder
import com.contacts.phone.sms.call.blocker.domain.model.startOfDay
import com.contacts.phone.sms.call.blocker.domain.repository.CallLogRepository
import com.contacts.phone.sms.call.blocker.domain.repository.ContactsRepository
import com.contacts.phone.sms.call.blocker.domain.repository.SettingsRepository
import com.contacts.phone.sms.call.blocker.domain.usecase.FilterCallsUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.FindContactUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.FrequentContactsUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.GetCallLogUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.GetContactsUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.GetNumberInfoUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.KeypadMatchUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.SearchContactsUseCase
import com.contacts.phone.sms.call.blocker.domain.usecase.accountsOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the user typed or picked, plus the loaded data. */
private data class HomeInput(
    val tab: Int,
    val contacts: List<Contact> = emptyList(),
    val calls: List<CallEntry> = emptyList(),
    val hasContacts: Boolean = true,
    val hasCalls: Boolean = true,
    /** False until the first load ends: the tabs show a spinner, not "no calls" / "no contacts". */
    val callsLoaded: Boolean = false,
    val contactsLoaded: Boolean = false,
    /** The last load threw: the tab shows the error state with Retry. */
    val callsError: Boolean = false,
    val contactsError: Boolean = false,
    val recentsSeen: Long = 0L,
    val favOrder: List<Long> = emptyList(),
    val filter: CallFilter = CallFilter.All,
    val contactQuery: String = "",
    val account: ContactAccount? = null,
    val dialed: String = "",
    val dialInfo: NumberInfo? = null,
)

data class HomeUiState(
    val tab: Int = 1,
    val hasContacts: Boolean = true,
    val hasCalls: Boolean = true,
    /** False until the first load ends: the tabs show a spinner, not "no calls" / "no contacts". */
    val callsLoaded: Boolean = false,
    val contactsLoaded: Boolean = false,
    val callsError: Boolean = false,
    val contactsError: Boolean = false,
    val missedNew: Int = 0,
    /** Missed calls since midnight, for the Missed filter's badge. */
    val missedToday: Int = 0,
    val allCallsCount: Int = 0,
    val calls: List<CallEntry> = emptyList(),
    val filter: CallFilter = CallFilter.All,
    val contactCount: Int = 0,
    val contacts: List<Contact> = emptyList(),
    val contactQuery: String = "",
    /** Every contact, whatever the Contacts tab is narrowed to. */
    val allContacts: List<Contact> = emptyList(),
    /** Where contacts are stored, with how many each holds; [account]: the one shown, null for all. */
    val accounts: List<Pair<ContactAccount, Int>> = emptyList(),
    val account: ContactAccount? = null,
    val favorites: List<Contact> = emptyList(),
    val frequent: List<Frequent> = emptyList(),
    val dialed: String = "",
    /** Up to three contacts matching the typed digits (number or keypad letters). */
    val dialMatches: List<Contact> = emptyList(),
    /** The saved contact once a full number is typed. */
    val dialExact: Contact? = null,
    /** Offline facts for a full typed number: location and carrier for the status line, E.164 for WhatsApp. */
    val dialInfo: NumberInfo? = null,
    /** Missed calls in the whole log, under the Recents title. */
    val missedCount: Int = 0,
)

class HomeViewModel(
    handle: SavedStateHandle,
    private val getContacts: GetContactsUseCase,
    private val getCallLog: GetCallLogUseCase,
    private val findContact: FindContactUseCase,
    private val contactsRepo: ContactsRepository,
    private val callLogRepo: CallLogRepository,
    private val settings: SettingsRepository,
    private val filterCalls: FilterCallsUseCase,
    private val searchContacts: SearchContactsUseCase,
    private val keypadMatch: KeypadMatchUseCase,
    private val frequentContacts: FrequentContactsUseCase,
    private val numberInfo: GetNumberInfoUseCase,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val input = MutableStateFlow(
        HomeInput(tab = 1, filter = if (handle.get<Boolean>("missed") == true) CallFilter.Missed else CallFilter.All, recentsSeen = settings.recentsSeen),
    )

    /** Keeps the last result while its inputs are the same objects: a key press or tab change must not redo the work over every call and contact. */
    private class Kept<T> {
        private var keys: List<Any?>? = null
        private var value: T? = null
        @Suppress("UNCHECKED_CAST")
        operator fun invoke(vararg k: Any?, make: () -> T): T {
            val old = keys
            if (old == null || k.indices.any { if (k[it] is List<*>) k[it] !== old[it] else k[it] != old[it] }) { value = make(); keys = k.toList() }
            return value as T
        }
    }

    private val missedToday = Kept<Int>()
    private val missedCount = Kept<Int>()
    private val missedNew = Kept<Int>()
    private val shownCalls = Kept<List<CallEntry>>()
    private val foundContacts = Kept<List<Contact>>()
    private val accounts = Kept<List<Pair<ContactAccount, Int>>>()
    private val favorites = Kept<List<Contact>>()
    private val frequent = Kept<List<Frequent>>()

    // After the kept results above: it reads them at once.
    val state: StateFlow<HomeUiState> = input.map(::toUi).stateIn(viewModelScope, SharingStarted.Eagerly, toUi(input.value))

    private fun toUi(i: HomeInput) = toUi(i, startOfDay(now()))

    private fun toUi(i: HomeInput, day: Long) = HomeUiState(
        tab = i.tab,
        hasContacts = i.hasContacts,
        hasCalls = i.hasCalls,
        callsLoaded = i.callsLoaded,
        contactsLoaded = i.contactsLoaded,
        callsError = i.callsError,
        contactsError = i.contactsError,
        missedToday = missedToday(i.calls, day) { i.calls.count { it.missed && it.date >= day } },
        missedNew = missedNew(i.calls, i.recentsSeen) { i.calls.count { it.missed && it.date > i.recentsSeen } },
        allCallsCount = i.calls.size,
        calls = shownCalls(i.calls, i.filter) { filterCalls(i.calls, i.filter) },
        filter = i.filter,
        contactCount = i.contacts.size,
        contacts = foundContacts(i.contacts, i.contactQuery, i.account) { searchContacts(if (i.account == null) i.contacts else i.contacts.filter { i.account in it.accounts }, i.contactQuery) },
        allContacts = i.contacts,
        accounts = accounts(i.contacts) { accountsOf(i.contacts) },
        account = i.account,
        contactQuery = i.contactQuery,
        favorites = favorites(i.contacts, i.favOrder) { i.contacts.filter { it.starred }.inOrder(i.favOrder) },
        frequent = frequent(i.calls, day) { frequentContacts(i.calls, now()) },
        dialed = i.dialed,
        dialMatches = keypadMatch(i.contacts, i.dialed),
        dialExact = keypadMatch.exact(i.contacts, i.dialed),
        dialInfo = i.dialInfo?.takeIf { i.dialed.count(Char::isDigit) >= 10 },
        missedCount = missedCount(i.calls) { i.calls.count { it.missed } },
    )

    init {
        // Looks the typed number up once it is long enough to be a full number; the newest digits win.
        viewModelScope.launch {
            input.map { it.dialed }.distinctUntilChanged().collectLatest { d ->
                val info = if (d.count(Char::isDigit) >= 10) numberInfo(d) else null
                input.update { it.copy(dialInfo = info) }
            }
        }
    }

    /** Call on resume: contacts or calls may have changed in another app, or a permission was just granted. */
    fun refresh() {
        reading?.cancel()
        reading = viewModelScope.launch {
            launch { readCalls() }
            launch { readContacts() }
        }
    }

    private var reading: Job? = null

    private suspend fun readCalls() {
        // Just allowed ("Show my calls"): show the log at once with its cached names, so the permission card goes away now;
        // the live contact names (one lookup per number, about a second) follow below.
        if ((!input.value.hasCalls || !input.value.callsLoaded) && callLogRepo.hasAccess) load { getCallLog(liveNames = false) }?.let { c -> input.update { it.copy(calls = c, hasCalls = true, callsLoaded = true) } }
        val calls = load { getCallLog() }
        input.update { if (calls == null) it.copy(callsError = true, callsLoaded = true) else it.copy(calls = calls, hasCalls = callLogRepo.hasAccess, callsLoaded = true, callsError = false) }
        markSeenIfOnRecents()
    }

    /** Beside the calls, not after them: a long call log must not keep Contacts waiting. */
    private suspend fun readContacts() {
        val contacts = load { getContacts() }
        input.update { if (contacts == null) it.copy(contactsError = true, contactsLoaded = true) else it.copy(contacts = contacts, favOrder = settings.favOrder, account = it.account?.takeIf { a -> contacts.any { c -> a in c.accounts } }, hasContacts = contactsRepo.hasAccess, contactsLoaded = true, contactsError = false) }
    }

    /** The error state's Try again: back to loading, then load again. */
    fun retry() {
        input.update { it.copy(callsError = false, contactsError = false, callsLoaded = !it.callsError && it.callsLoaded, contactsLoaded = !it.contactsError && it.contactsLoaded) }
        refresh()
    }

    /** A failed read becomes null (the error state); cancellation still cancels. */
    private suspend fun <T> load(block: suspend () -> T): T? = try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

    fun selectTab(tab: Int) {
        input.update { it.copy(tab = tab) }
        markSeenIfOnRecents()
    }

    private fun markSeenIfOnRecents() {
        if (input.value.tab != 1) return
        val t = now()
        settings.recentsSeen = t
        input.update { it.copy(recentsSeen = t) }
    }

    fun setFilter(f: CallFilter) = input.update { it.copy(filter = f) }
    fun setAccount(a: ContactAccount?) = input.update { it.copy(account = a) }
    fun onContactQuery(q: String) = input.update { it.copy(contactQuery = q) }

    fun clearDial() = input.update { it.copy(dialed = "") }
    fun setDial(number: String) = input.update { it.copy(dialed = number.filter { c -> c.isDigit() || c in "+*#" }.take(20)) }

    fun toggleFavorite(c: Contact) = viewModelScope.launch {
        contactsRepo.setStarred(c.id, !c.starred)
        refresh()
    }

    fun saveFavOrder(ids: List<Long>) {
        settings.favOrder = ids
        input.update { it.copy(favOrder = ids) }
    }

    /** Stars the saved contact behind a number; numbers that aren't saved are ignored. */
    fun favoriteNumber(number: String) = setFavoriteNumber(number, true)

    /** Stars or unstars the saved contact behind a number (the Recents tray's Favourite toggle); unsaved numbers are ignored. */
    fun setFavoriteNumber(number: String, starred: Boolean) = viewModelScope.launch { findContact(number)?.let { contactsRepo.setStarred(it.id, starred); refresh() } }

    /** Opens the saved contact for a call, or Number Lookup when the number isn't saved. */
    fun openNumber(number: String, onContact: (Long) -> Unit, onUnknown: (String) -> Unit) = viewModelScope.launch {
        val c = findContact(number)
        if (c != null) onContact(c.id) else onUnknown(number)
    }
}
