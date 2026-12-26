package com.shubham.photoresizer.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shubham.photoresizer.core.common.model.AppLanguage
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.model.KbUnitStandard
import com.shubham.photoresizer.core.common.model.ThemeMode
import com.shubham.photoresizer.core.data.preferences.AppPreferences
import com.shubham.photoresizer.core.data.preferences.PreferencesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val preferences: AppPreferences = AppPreferences(),
    val showPrivacySheet: Boolean = false,
    val showLicensesSheet: Boolean = false,
)

class SettingsViewModel(
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {

    private val showPrivacy = MutableStateFlow(false)
    private val showLicenses = MutableStateFlow(false)

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.preferences,
        showPrivacy,
        showLicenses,
    ) { prefs, privacy, licenses ->
        SettingsUiState(
            preferences = prefs,
            showPrivacySheet = privacy,
            showLicensesSheet = licenses,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(),
    )

    fun setLanguage(language: AppLanguage, onApplyLocale: (AppLanguage) -> Unit) {
        viewModelScope.launch {
            preferencesRepository.setLanguage(language)
            onApplyLocale(language)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setDynamicColorEnabled(enabled) }
    }

    fun setDefaultFormat(format: ImageFormat) {
        viewModelScope.launch { preferencesRepository.setDefaultFormat(format) }
    }

    fun setDefaultQuality(quality: Int) {
        viewModelScope.launch { preferencesRepository.setDefaultQuality(quality) }
    }

    fun setKbUnitStandard(standard: KbUnitStandard) {
        viewModelScope.launch { preferencesRepository.setKbUnitStandard(standard) }
    }

    fun setShowPrivacySheet(visible: Boolean) {
        showPrivacy.value = visible
    }

    fun setShowLicensesSheet(visible: Boolean) {
        showLicenses.value = visible
    }
}
