package com.contacts.phone.sms.call.blocker.ui.callerid

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.contacts.phone.sms.call.blocker.domain.model.CallerIdSettings
import com.contacts.phone.sms.call.blocker.domain.model.LookupResult
import com.contacts.phone.sms.call.blocker.domain.repository.SettingsRepository
import com.contacts.phone.sms.call.blocker.domain.usecase.LookupNumberUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CallerIdUiState(val settings: CallerIdSettings, val preview: LookupResult? = null)

class CallerIdViewModel(private val settings: SettingsRepository, private val lookup: LookupNumberUseCase) : ViewModel() {
    private val _state = MutableStateFlow(CallerIdUiState(settings.callerId))
    val state: StateFlow<CallerIdUiState> = _state.asStateFlow()

    private fun save(f: (CallerIdSettings) -> CallerIdSettings) {
        val next = f(_state.value.settings)
        settings.callerId = next
        _state.update { it.copy(settings = next) }
    }

    /** On resume: another screen (Settings, Uninstall) may have changed the switches. */
    fun refresh() = _state.update { it.copy(settings = settings.callerId) }

    /** Sample number in the user's own country, for the caller-card preview. */
    val sampleNumber get() = lookup.countryCode + "9820012345"

    /** The screen asks for phone permissions first and calls this once they are granted. */
    // The incoming-call popup starts off and follows the Caller ID switch; it can still be changed on its own after.
    fun setEnabled(on: Boolean) = save { it.copy(enabled = on, popup = on) }
    fun setPopup(on: Boolean) = save { it.copy(popup = on) }
    fun setAfterCall(on: Boolean) = save { it.copy(afterCall = on) }
    fun setWarnSpam(on: Boolean) = save { it.copy(warnSpam = on) }
    fun setBlockSpam(on: Boolean) = save { it.copy(blockSpam = on) }

    /** Sample in the user's own country, so location and carrier are real metadata. */
    fun showPreview() = viewModelScope.launch {
        val r = lookup(lookup.countryCode + "9820012345") ?: lookup("+919820012345")
        _state.update { it.copy(preview = r) }
    }

    fun hidePreview() = _state.update { it.copy(preview = null) }
}
