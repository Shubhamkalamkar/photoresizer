package com.shubham.photoresizer.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shubham.photoresizer.core.common.ads.AdsController
import com.shubham.photoresizer.core.common.model.AppLanguage
import com.shubham.photoresizer.core.common.model.KbUnitStandard
import com.shubham.photoresizer.core.common.model.OperationRegistry
import com.shubham.photoresizer.core.common.model.ToolDescriptor
import com.shubham.photoresizer.core.common.model.ToolSection
import com.shubham.photoresizer.core.data.history.HistoryEntry
import com.shubham.photoresizer.core.data.history.HistoryRepository
import com.shubham.photoresizer.core.data.preferences.PreferencesRepository
import com.shubham.photoresizer.core.data.recovery.CrashRecoveryCoordinator
import com.shubham.photoresizer.core.data.recovery.InterruptedJobNotice
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val primaryTool: ToolDescriptor? = null,
    val coreTools: List<ToolDescriptor> = emptyList(),
    val utilityTools: List<ToolDescriptor> = emptyList(),
    val recentEntries: List<HistoryEntry> = emptyList(),
    val interruptedNotice: InterruptedJobNotice? = null,
    val kbUnitStandard: KbUnitStandard = KbUnitStandard.DECIMAL_1000,
    val selectedLanguage: AppLanguage = AppLanguage.ENGLISH,
    val showHomeAdBanner: Boolean = false,
)

class HomeViewModel(
    operationRegistry: OperationRegistry,
    historyRepository: HistoryRepository,
    private val preferencesRepository: PreferencesRepository,
    private val crashRecoveryCoordinator: CrashRecoveryCoordinator,
    adsController: AdsController,
) : ViewModel() {

    private val primaryTool = operationRegistry.availableBySection(ToolSection.PRIMARY).firstOrNull()
    private val coreTools = operationRegistry.availableBySection(ToolSection.CORE)
    private val utilityTools = operationRegistry.availableBySection(ToolSection.UTILITY)

    val uiState: StateFlow<HomeUiState> = combine(
        historyRepository.entries,
        crashRecoveryCoordinator.interruptedNotice,
        preferencesRepository.preferences,
    ) { entries, notice, prefs ->
        HomeUiState(
            primaryTool = primaryTool,
            coreTools = coreTools,
            utilityTools = utilityTools,
            recentEntries = entries.take(3),
            interruptedNotice = notice,
            kbUnitStandard = prefs.kbUnitStandard,
            selectedLanguage = prefs.language,
            showHomeAdBanner = adsController.isBannerEnabledOnHome && prefs.adsEnabled,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState(
            primaryTool = primaryTool,
            coreTools = coreTools,
            utilityTools = utilityTools,
            showHomeAdBanner = false,
        ),
    )

    fun dismissInterruptedNotice() {
        crashRecoveryCoordinator.dismissNotice()
    }

    fun selectLanguage(language: AppLanguage, onApplyLocale: (AppLanguage) -> Unit) {
        viewModelScope.launch {
            preferencesRepository.setLanguage(language)
            onApplyLocale(language)
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            preferencesRepository.setOnboardingComplete(true)
        }
    }
}
