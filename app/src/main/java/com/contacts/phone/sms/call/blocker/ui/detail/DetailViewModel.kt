package com.contacts.phone.sms.call.blocker.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.contacts.phone.sms.call.blocker.data.source.SmsMessage
import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.ContactDetail
import com.contacts.phone.sms.call.blocker.domain.repository.CallLogRepository
import com.contacts.phone.sms.call.blocker.domain.repository.ContactsRepository
import com.contacts.phone.sms.call.blocker.domain.usecase.ToggleFavoriteUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * [calls]: every logged call with the contact's numbers (newest first); [monthCalls]/[monthSeconds]: this calendar month.
 * [texts]: the SMS with them, oldest first; null while SMS access is off, which counts only once [textsLoaded].
 */
data class DetailUiState(
    val loading: Boolean = true, val contact: ContactDetail? = null,
    val calls: List<CallEntry> = emptyList(), val monthCalls: Int = 0, val monthSeconds: Long = 0,
    val texts: List<SmsMessage>? = null, val textsLoaded: Boolean = false,
)

class DetailViewModel(
    handle: SavedStateHandle,
    private val contacts: ContactsRepository,
    private val toggleFavorite: ToggleFavoriteUseCase,
    private val callLog: CallLogRepository,
    private val sameNumber: (String, String) -> Boolean,
    private val textsWith: suspend (List<String>) -> List<SmsMessage>?,
) : ViewModel() {
    private val id: Long = checkNotNull(handle["id"])
    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()
    private var job: Job? = null

    /** On resume: the contact may have been edited in the system editor. The contact shows at once; the histories follow. */
    fun refresh() {
        job?.cancel()
        job = viewModelScope.launch {
            val c = contacts.detail(id)
            _state.update { it.copy(loading = false, contact = c) }
            val numbers = c?.phones.orEmpty().map { it.number }
            launch {
                val texts = if (numbers.isEmpty()) emptyList() else runCatching { textsWith(numbers) }.getOrDefault(emptyList())
                _state.update { it.copy(texts = texts, textsLoaded = true) }
            }
            val all = if (numbers.isEmpty() || !callLog.hasAccess) emptyList() else withContext(Dispatchers.Default) {
                runCatching { callLog.calls(liveNames = false) }.getOrDefault(emptyList()).filter { e -> numbers.any { sameNumber(it, e.number) } }
            }
            val monthStart = Calendar.getInstance().apply {
                set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val month = all.filter { it.date >= monthStart }
            _state.update { it.copy(calls = all, monthCalls = month.size, monthSeconds = month.sumOf { e -> e.duration }) }
        }
    }

    /** Saves [jpeg] as the contact's picture (null: back to initials), then shows what the phone now has. */
    fun setPhoto(jpeg: ByteArray?, done: (Boolean) -> Unit) = viewModelScope.launch {
        val ok = contacts.setPhoto(id, jpeg)
        if (ok) refresh()
        done(ok)
    }

    fun toggleStar() {
        val c = _state.value.contact ?: return
        _state.update { it.copy(contact = c.copy(starred = !c.starred)) }
        viewModelScope.launch { toggleFavorite(c.id, !c.starred) }
    }
}
