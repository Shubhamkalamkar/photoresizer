package com.shubham.photoresizer.feature.presets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shubham.photoresizer.core.common.model.AppLanguage
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.model.KbUnitStandard
import com.shubham.photoresizer.core.common.model.VerificationStatus
import com.shubham.photoresizer.core.common.result.AppResult
import com.shubham.photoresizer.core.data.preferences.PreferencesRepository
import com.shubham.photoresizer.core.data.presets.PresetCatalogEnvelope
import com.shubham.photoresizer.core.data.presets.PresetItem
import com.shubham.photoresizer.core.data.presets.PresetRepository
import com.shubham.photoresizer.core.data.presets.PresetVerificationEvaluator
import com.shubham.photoresizer.core.data.presets.RequirementCheckResult
import com.shubham.photoresizer.core.data.presets.RequirementChecker
import com.shubham.photoresizer.core.media.metadata.MediaMetadataReader
import com.shubham.photoresizer.core.media.model.ImageMetadata
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PresetDisplayItem(
    val preset: PresetItem,
    val localizedTitle: String,
    val verificationStatus: VerificationStatus,
)

data class PresetsUiState(
    val isLoading: Boolean = true,
    val catalogVersion: String? = null,
    val catalogDate: String? = null,
    val language: AppLanguage = AppLanguage.ENGLISH,
    val kbUnitStandard: KbUnitStandard = KbUnitStandard.DECIMAL_1000,
    val searchQuery: String = "",
    val selectedCategory: String = CATEGORY_ALL,
    val allItems: List<PresetDisplayItem> = emptyList(),
    val filteredItems: List<PresetDisplayItem> = emptyList(),
    val checkedImage: ImageMetadata? = null,
    val selectedPresetForCheck: PresetItem? = null,
    val checkResult: RequirementCheckResult? = null,
    val customWidthText: String = "",
    val customHeightText: String = "",
    val customMaxKbText: String = "50",
    val customFormat: ImageFormat? = ImageFormat.JPEG,
    val checkError: Boolean = false,
) {
    companion object {
        const val CATEGORY_ALL = "ALL"
        const val CATEGORY_FORMS = "FORMS"
        const val CATEGORY_DOCUMENTS = "DOCUMENTS"
        const val CATEGORY_SOCIAL = "SOCIAL"
        const val CATEGORY_COMMON = "COMMON"
    }
}

class PresetsViewModel(
    private val presetRepository: PresetRepository,
    private val preferencesRepository: PreferencesRepository,
    private val metadataReader: MediaMetadataReader,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PresetsUiState())
    val uiState: StateFlow<PresetsUiState> = _uiState.asStateFlow()

    init {
        loadCatalog()
    }

    private fun loadCatalog() {
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            val envelope: PresetCatalogEnvelope? = presetRepository.loadCatalogMeta()
            val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val items = envelope?.presets.orEmpty().map { preset ->
                PresetDisplayItem(
                    preset = preset,
                    localizedTitle = preset.labels.forLanguage(prefs.language),
                    verificationStatus = PresetVerificationEvaluator.evaluateStatus(preset, todayIso),
                )
            }
            _uiState.update { state ->
                val filtered = filterItems(items, state.searchQuery, state.selectedCategory)
                state.copy(
                    isLoading = false,
                    catalogVersion = envelope?.catalogVersion,
                    catalogDate = envelope?.generatedAt,
                    language = prefs.language,
                    kbUnitStandard = prefs.kbUnitStandard,
                    allItems = items,
                    filteredItems = filtered,
                )
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                filteredItems = filterItems(state.allItems, query, state.selectedCategory),
            )
        }
    }

    fun onCategorySelected(category: String) {
        _uiState.update { state ->
            state.copy(
                selectedCategory = category,
                filteredItems = filterItems(state.allItems, state.searchQuery, category),
            )
        }
    }

    fun onSelectPresetForCheck(preset: PresetItem?) {
        _uiState.update { state ->
            val result = if (preset != null && state.checkedImage != null) {
                RequirementChecker.evaluatePreset(
                    widthPx = state.checkedImage.orientedWidthPx,
                    heightPx = state.checkedImage.orientedHeightPx,
                    byteSize = state.checkedImage.byteSize,
                    format = state.checkedImage.detectedFormat,
                    preset = preset,
                )
            } else {
                evaluateCustom(state, state.checkedImage)
            }
            state.copy(selectedPresetForCheck = preset, checkResult = result)
        }
    }

    fun onImagePickedForCheck(uriString: String) {
        viewModelScope.launch {
            when (val res = metadataReader.read(uriString)) {
                is AppResult.Error -> _uiState.update { it.copy(checkError = true, checkedImage = null, checkResult = null) }
                is AppResult.Success -> {
                    val meta = res.value
                    _uiState.update { state ->
                        val result = state.selectedPresetForCheck?.let { preset ->
                            RequirementChecker.evaluatePreset(
                                widthPx = meta.orientedWidthPx,
                                heightPx = meta.orientedHeightPx,
                                byteSize = meta.byteSize,
                                format = meta.detectedFormat,
                                preset = preset,
                            )
                        } ?: evaluateCustom(state, meta)
                        state.copy(checkedImage = meta, checkError = false, checkResult = result)
                    }
                }
            }
        }
    }

    fun onCustomWidthChanged(raw: String) = updateCustom { it.copy(customWidthText = raw.filter(Char::isDigit).take(5), selectedPresetForCheck = null) }
    fun onCustomHeightChanged(raw: String) = updateCustom { it.copy(customHeightText = raw.filter(Char::isDigit).take(5), selectedPresetForCheck = null) }
    fun onCustomMaxKbChanged(raw: String) = updateCustom { it.copy(customMaxKbText = raw.filter { c -> c.isDigit() || c == '.' }.take(7), selectedPresetForCheck = null) }
    fun onCustomFormatChanged(format: ImageFormat?) = updateCustom { it.copy(customFormat = format, selectedPresetForCheck = null) }

    private fun updateCustom(block: (PresetsUiState) -> PresetsUiState) {
        _uiState.update { state ->
            val updated = block(state)
            updated.copy(checkResult = evaluateCustom(updated, updated.checkedImage))
        }
    }

    private fun evaluateCustom(state: PresetsUiState, meta: ImageMetadata?): RequirementCheckResult? {
        if (meta == null) return null
        val maxKb = state.customMaxKbText.toDoubleOrNull()
        val maxBytes = maxKb?.let { (it * state.kbUnitStandard.bytesPerKb).toLong() }
        val allowed = state.customFormat?.let { listOf(it) }.orEmpty()
        return RequirementChecker.evaluate(
            widthPx = meta.orientedWidthPx,
            heightPx = meta.orientedHeightPx,
            byteSize = meta.byteSize,
            format = meta.detectedFormat,
            requiredWidthPx = state.customWidthText.toIntOrNull(),
            requiredHeightPx = state.customHeightText.toIntOrNull(),
            maxBytes = maxBytes,
            allowedFormats = allowed,
        )
    }

    private fun filterItems(
        all: List<PresetDisplayItem>,
        query: String,
        category: String,
    ): List<PresetDisplayItem> {
        val trimmed = query.trim().lowercase()
        return all.filter { item ->
            val matchesCat = category == PresetsUiState.CATEGORY_ALL || item.preset.category.equals(category, ignoreCase = true)
            val matchesQuery = trimmed.isEmpty() ||
                item.localizedTitle.lowercase().contains(trimmed) ||
                item.preset.labels.en.lowercase().contains(trimmed) ||
                item.preset.region.lowercase().contains(trimmed)
            matchesCat && matchesQuery
        }
    }
}
