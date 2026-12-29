package com.contacts.phone.sms.call.blocker.ui.home

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallFilter
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.Frequent
import com.contacts.phone.sms.call.blocker.domain.model.NumberInfo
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
    val filter: CallFilter = CallFilter.All,
    val contactQuery: String = "",
    val dialed: String = "",
    val dialInfo: NumberInfo? = null,
    /** Recents' "Clear": calls up to this time are hidden (this session only). */
    val clearedAt: Long = 0L,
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
    /** Calls blocked since midnight, by this app or the phone, from the call log (as the Blocked tab counts them). */
    val blockedToday: Int = 0,
    val allCallsCount: Int = 0,
    val calls: List<CallEntry> = emptyList(),
    val filter: CallFilter = CallFilter.All,
    val contactCount: Int = 0,
    val contacts: List<Contact> = emptyList(),
    val contactQuery: String = "",
    val favorites: List<Contact> = emptyList(),
    val frequent: List<Frequent> = emptyList(),
    val dialed: String = "",
    /** Up to three contacts matching the typed digits (number or keypad letters). */
    val dialMatches: List<Contact> = emptyList(),
    /** The saved contact once a full number is typed. */
    val dialExact: Contact? = null,
    /** Offline facts for a full typed number: location and carrier for the status line, E.164 for WhatsApp. */
    val dialInfo: NumberInfo? = null,
    /** Today card: calls since midnight and their count per 2-hour slot (12 bars). */
    val callsToday: Int = 0,
    val todaySlots: List<Int> = List(12) { 0 },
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

    val state: StateFlow<HomeUiState> = input.map(::toUi).stateIn(viewModelScope, SharingStarted.Eagerly, toUi(input.value))

    private fun toUi(i: HomeInput) = HomeUiState(
        tab = i.tab,
        hasContacts = i.hasContacts,
        hasCalls = i.hasCalls,
        callsLoaded = i.callsLoaded,
        contactsLoaded = i.contactsLoaded,
        callsError = i.callsError,
        contactsError = i.contactsError,
        missedToday = startOfDay(now()).let { day -> i.calls.count { it.missed && it.date >= day } },
        blockedToday = startOfDay(now()).let { day -> i.calls.count { it.blocked && it.date >= day } },
        missedNew = i.calls.count { it.missed && it.date > i.recentsSeen },
        allCallsCount = i.calls.size,
        calls = filterCalls(i.calls.filter { it.date > i.clearedAt }, i.filter),
        filter = i.filter,
        contactCount = i.contacts.size,
        contacts = searchContacts(i.contacts, i.contactQuery),
        contactQuery = i.contactQuery,
        favorites = i.contacts.filter { it.starred },
        frequent = frequentContacts(i.calls, now()),
        dialed = i.dialed,
        dialMatches = keypadMatch(i.contacts, i.dialed),
        dialExact = keypadMatch.exact(i.contacts, i.dialed),
        dialInfo = i.dialInfo?.takeIf { i.dialed.count(Char::isDigit) >= 10 },
        callsToday = startOfDay(now()).let { day -> i.calls.count { it.date >= day } },
        todaySlots = startOfDay(now()).let { day ->
            List(12) { k -> i.calls.count { it.date >= day + k * 7_200_000L && it.date < day + (k + 1) * 7_200_000L } }
        },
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
    fun refresh() = viewModelScope.launch {
        // Just allowed ("Show my calls"): show the log at once with its cached names, so the permission card goes away now;
        // the live contact names (one lookup per number, about a second) follow below.
        if ((!input.value.hasCalls || !input.value.callsLoaded) && callLogRepo.hasAccess) input.update { it.copy(calls = getCallLog(liveNames = false), hasCalls = true, callsLoaded = true) }
        // Same for Contacts: don't leave its card (the "Open Settings" one, after an earlier refusal) up behind the call-log load.
        if (!input.value.hasContacts && contactsRepo.hasAccess) input.update { it.copy(contacts = getContacts(), hasContacts = true, contactsLoaded = true) }
        val calls = load { getCallLog() }
        input.update { if (calls == null) it.copy(callsError = true, callsLoaded = true) else it.copy(calls = calls, hasCalls = callLogRepo.hasAccess, callsLoaded = true, callsError = false) }
        markSeenIfOnRecents()
        val contacts = load { getContacts() }
        input.update { if (contacts == null) it.copy(contactsError = true, contactsLoaded = true) else it.copy(contacts = contacts, hasContacts = contactsRepo.hasAccess, contactsLoaded = true, contactsError = false) }
    }

    /** The error state's Try again: back to loading, then load again. */
    fun retry() {
        input.update { it.copy(callsError = false, contactsError = false, callsLoaded = !it.callsError && it.callsLoaded, contactsLoaded = !it.contactsError && it.contactsLoaded) }
        refresh()
    }

    /** A failed read becomes null (the error state); cancellation still cancels. */
    private suspend fun <T> load(block: suspend () -> T): T? = try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

    private fun startOfDay(t: Long) = java.util.Calendar.getInstance().apply {
        timeInMillis = t; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis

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

    /** Hides the calls shown now (Recents' "Clear"); new calls show again. */
    fun clearCalls() = input.update { it.copy(clearedAt = now()) }

    fun setFilter(f: CallFilter) = input.update { it.copy(filter = f) }
    fun onContactQuery(q: String) = input.update { it.copy(contactQuery = q) }

    fun clearDial() = input.update { it.copy(dialed = "") }
    fun setDial(number: String) = input.update { it.copy(dialed = number.filter { c -> c.isDigit() || c in "+*#" }.take(20)) }

    fun toggleFavorite(c: Contact) = viewModelScope.launch {
        contactsRepo.setStarred(c.id, !c.starred)
        refresh()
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
