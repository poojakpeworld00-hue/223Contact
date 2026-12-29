package com.contacts.phone.sms.call.blocker.ui.onboarding

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.contacts.phone.sms.call.blocker.domain.model.LANGUAGES
import com.contacts.phone.sms.call.blocker.domain.model.Lang
import com.contacts.phone.sms.call.blocker.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** [taps]: language taps on this visit, the same language again included. Until the first one the title cycles; each one flies the flag. */
data class LanguageUiState(val picked: String, val onboarding: Boolean, val taps: Int = 0) {
    val current: Lang get() = LANGUAGES.firstOrNull { it.code == picked } ?: LANGUAGES.first()
}

class LanguageViewModel(handle: SavedStateHandle, private val settings: SettingsRepository) : ViewModel() {
    private val _state = MutableStateFlow(LanguageUiState(settings.language, onboarding = handle["onboarding"] ?: false))
    val state: StateFlow<LanguageUiState> = _state.asStateFlow()

    fun pick(code: String) = _state.update { it.copy(picked = code, taps = it.taps + 1) }

    var changed = false
        private set

    /** Saves the choice; returns the language tag to apply. */
    fun confirm(): String {
        val s = _state.value
        changed = settings.language != s.picked
        settings.language = s.picked
        return s.picked
    }
}
