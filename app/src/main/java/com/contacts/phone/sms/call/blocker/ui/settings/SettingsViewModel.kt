package com.contacts.phone.sms.call.blocker.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.contacts.phone.sms.call.blocker.domain.model.BlockedNumber
import com.contacts.phone.sms.call.blocker.domain.model.LANGUAGES
import com.contacts.phone.sms.call.blocker.domain.model.TodayCalls
import com.contacts.phone.sms.call.blocker.domain.repository.BlockListRepository
import com.contacts.phone.sms.call.blocker.domain.repository.CallLogRepository
import com.contacts.phone.sms.call.blocker.domain.model.ThemeMode
import com.contacts.phone.sms.call.blocker.domain.repository.SettingsRepository
import com.contacts.phone.sms.call.blocker.domain.usecase.SetContactSharingUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SettingsUiState(
    val callerIdOn: Boolean = false,
    val languageName: String = "English",
    /** Flag country of the app language ("us" for English). */
    val languageCountry: String = "us",
    /** Null until read, and without call-log access. */
    val today: TodayCalls? = null,
    /** A data deletion is in flight; the row ignores taps meanwhile. */
    val busy: Boolean = false,
)

class SettingsViewModel(
    private val settings: SettingsRepository,
    private val contactSharing: SetContactSharingUseCase,
    blocks: BlockListRepository,
    private val callLog: CallLogRepository,
) : ViewModel() {
    val blocked: StateFlow<List<BlockedNumber>> = blocks.blocked

    val theme: StateFlow<ThemeMode> = settings.theme

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    /** On resume: Caller ID, language or today's calls may have changed. */
    fun refresh() {
        val lang = LANGUAGES.firstOrNull { l -> l.code == settings.language }
        _state.update {
            it.copy(
                callerIdOn = settings.callerId.enabled,
                languageName = lang?.native ?: "English",
                languageCountry = lang?.country ?: "us",
            )
        }
        viewModelScope.launch {
            val today = try {
                if (callLog.hasAccess) TodayCalls.of(callLog.calls(liveNames = false), System.currentTimeMillis()) else null
            } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            _state.update { it.copy(today = today) }
        }
    }

    /** Settings > Data Deletion: deletes the uploaded contacts and stops further uploads. [done] gets the server's answer. */
    fun deleteData(done: (Boolean) -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val ok = contactSharing(false)
            _state.update { it.copy(busy = false) }
            done(ok)
        }
    }

    fun setTheme(mode: ThemeMode) = settings.setTheme(mode)
}
