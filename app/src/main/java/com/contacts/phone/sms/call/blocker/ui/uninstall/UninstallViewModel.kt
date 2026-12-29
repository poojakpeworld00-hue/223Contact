package com.contacts.phone.sms.call.blocker.ui.uninstall

import com.contacts.phone.sms.call.blocker.R
import androidx.lifecycle.ViewModel
import com.contacts.phone.sms.call.blocker.domain.model.CallerIdSettings
import com.contacts.phone.sms.call.blocker.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

val UNINSTALL_REASONS = listOf(
    R.string.uninstall_reason_ads, R.string.uninstall_reason_callers, R.string.uninstall_reason_battery,
    R.string.uninstall_reason_switching, R.string.uninstall_reason_once, R.string.uninstall_reason_else,
)

data class UninstallUiState(val callerId: CallerIdSettings, val reason: Int? = 0, val details: String = "") {
    val asksDetails get() = reason == UNINSTALL_REASONS.lastIndex
}

/** Uninstall funnel state: the optional reason, and what uninstalling loses. */
class UninstallViewModel(
    private val settings: SettingsRepository,
    /** What uninstalling loses, for the confirm screen. */
    val blockedCount: Int = 0,
    val lookupCount: Int = 0,
) : ViewModel() {
    private val _state = MutableStateFlow(UninstallUiState(settings.callerId))
    val state: StateFlow<UninstallUiState> = _state.asStateFlow()

    fun pickReason(i: Int) = _state.update { it.copy(reason = i) }
    fun setDetails(t: String) = _state.update { it.copy(details = t) }
}
