package com.contacts.phone.sms.call.blocker.ui.lookup

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.contacts.phone.sms.call.blocker.domain.model.LookupResult
import com.contacts.phone.sms.call.blocker.domain.usecase.LookupNumberUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LookupUiState(
    val countryCode: String = "",
    val input: String = "",
    val loading: Boolean = false,
    val result: LookupResult? = null,
    val error: Boolean = false,
    val recent: List<String> = emptyList(),
)

class LookupViewModel(handle: SavedStateHandle, private val lookup: LookupNumberUseCase) : ViewModel() {
    private val _state = MutableStateFlow(LookupUiState(lookup.countryCode, handle["number"] ?: "", recent = lookup.recent))
    val state: StateFlow<LookupUiState> = _state.asStateFlow()

    init {
        if (_state.value.input.isNotBlank()) search()
    }

    /** Another screen (a result, the history) changed the recent lookups. */
    fun reload() = _state.update { it.copy(recent = lookup.recent) }

    fun removeRecent(n: String) { lookup.removeRecent(n); _state.update { it.copy(recent = lookup.recent) } }
    fun clearRecent() { lookup.clearRecent(); _state.update { it.copy(recent = emptyList()) } }

    fun onInput(v: String) = _state.update { it.copy(input = v.take(20)) }

    fun onCountry(code: String) = _state.update { it.copy(countryCode = code) }

    fun search(number: String = _state.value.input) {
        if (number.isBlank()) return
        _state.update { it.copy(input = number, loading = true, error = false) }
        val e164 = lookup.normalize(number, _state.value.countryCode)
        viewModelScope.launch {
            val r = lookup(e164, remember = true, alwaysRemote = true)
            _state.update {
                it.copy(loading = false, result = r, error = r == null, recent = lookup.recent)
            }
        }
    }
}
