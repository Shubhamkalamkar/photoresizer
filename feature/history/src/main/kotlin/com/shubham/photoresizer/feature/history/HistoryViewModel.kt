package com.shubham.photoresizer.feature.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shubham.photoresizer.core.common.model.KbUnitStandard
import com.shubham.photoresizer.core.data.history.HistoryEntry
import com.shubham.photoresizer.core.data.history.HistoryRepository
import com.shubham.photoresizer.core.data.preferences.PreferencesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HistoryUiState(
    val entries: List<HistoryEntry> = emptyList(),
    val kbUnitStandard: KbUnitStandard = KbUnitStandard.DECIMAL_1000,
    val showClearConfirmDialog: Boolean = false,
)

class HistoryViewModel(
    private val historyRepository: HistoryRepository,
    preferencesRepository: PreferencesRepository,
) : ViewModel() {

    private val showClearDialog = MutableStateFlow(false)

    val uiState: StateFlow<HistoryUiState> = combine(
        historyRepository.entries,
        preferencesRepository.preferences,
        showClearDialog,
    ) { entries, prefs, dialog ->
        HistoryUiState(
            entries = entries,
            kbUnitStandard = prefs.kbUnitStandard,
            showClearConfirmDialog = dialog,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HistoryUiState(),
    )

    init {
        viewModelScope.launch { historyRepository.load() }
    }

    fun onClearRequested() {
        showClearDialog.value = true
    }

    fun onDismissClearDialog() {
        showClearDialog.value = false
    }

    fun onConfirmClear() {
        showClearDialog.value = false
        viewModelScope.launch { historyRepository.clearAll() }
    }
}
