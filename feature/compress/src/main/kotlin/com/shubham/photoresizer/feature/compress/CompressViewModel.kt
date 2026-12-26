package com.shubham.photoresizer.feature.compress

import android.content.Intent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shubham.photoresizer.core.common.format.UnitFormatter
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.model.KbUnitStandard
import com.shubham.photoresizer.core.common.model.OperationType
import com.shubham.photoresizer.core.common.model.ProcessingStatus
import com.shubham.photoresizer.core.common.result.AppResult
import com.shubham.photoresizer.core.common.result.MediaError
import com.shubham.photoresizer.core.common.result.ProcessingError
import com.shubham.photoresizer.core.common.validation.InputValidators
import com.shubham.photoresizer.core.data.history.HistoryEntry
import com.shubham.photoresizer.core.data.history.HistoryRepository
import com.shubham.photoresizer.core.data.preferences.PreferencesRepository
import com.shubham.photoresizer.core.image.compress.CompressionMode
import com.shubham.photoresizer.core.image.compress.CompressionPlanConfig
import com.shubham.photoresizer.core.image.compress.CompressionProgress
import com.shubham.photoresizer.core.image.compress.CompressionRequest
import com.shubham.photoresizer.core.image.compress.CompressionResult
import com.shubham.photoresizer.core.image.compress.CompressionStage
import com.shubham.photoresizer.core.image.compress.ImageCompressionEngine
import com.shubham.photoresizer.core.image.model.ResizeConfig
import com.shubham.photoresizer.core.image.resize.ImageResizeEngine
import com.shubham.photoresizer.core.media.metadata.MediaMetadataReader
import com.shubham.photoresizer.core.media.model.ImageMetadata
import com.shubham.photoresizer.core.media.model.SaveDestination
import com.shubham.photoresizer.core.media.storage.MediaOutputWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CompressUiMode {
    TARGET_SIZE,
    QUALITY_PERCENT,
}

sealed interface CompressPhase {
    data object Idle : CompressPhase
    data object LoadingMetadata : CompressPhase
    data object Configuring : CompressPhase
    data class Processing(val progress: CompressionProgress) : CompressPhase
    data object Cancelling : CompressPhase
    data class VerifiedResult(
        val result: CompressionResult,
        val isSaved: Boolean = false,
    ) : CompressPhase
    data class Error(val errorKey: CompressErrorKey) : CompressPhase
}

enum class CompressErrorKey {
    PERMISSION_REVOKED,
    UNSUPPORTED_FORMAT,
    CORRUPTED_FILE,
    EMPTY_FILE,
    INSUFFICIENT_STORAGE,
    OUT_OF_MEMORY,
    VERIFICATION_FAILED,
    GENERIC,
}

sealed interface CompressEffect {
    data class LaunchSafSave(val suggestedName: String, val mimeType: String) : CompressEffect
    data class LaunchShareSheet(val intent: Intent) : CompressEffect
    data class ShowMessage(val key: CompressToastKey) : CompressEffect
    data object NavigateBack : CompressEffect
}

enum class CompressToastKey {
    SAVED_TO_GALLERY,
    SAVED_VIA_SAF,
    SAVE_FAILED,
    SHARE_FAILED,
    CANCELLED,
}

data class CompressUiState(
    val phase: CompressPhase = CompressPhase.Idle,
    val sourceMetadata: ImageMetadata? = null,
    val sourceThumbnail: ImageBitmap? = null,
    val previewOriginal: ImageBitmap? = null,
    val previewOutput: ImageBitmap? = null,
    val mode: CompressUiMode = CompressUiMode.TARGET_SIZE,
    val targetValueText: String = "50",
    val isMegabytes: Boolean = false,
    val targetError: InputValidators.ValidationReason? = null,
    val qualityPercent: Int = 80,
    val minQuality: Int = CompressionPlanConfig.DEFAULT_MIN_QUALITY,
    val allowDimensionReduction: Boolean = true,
    val outputFormat: ImageFormat = ImageFormat.JPEG,
    val jpegBackgroundColorArgb: Int = ResizeConfig.WHITE_ARGB,
    val kbUnitStandard: KbUnitStandard = KbUnitStandard.DECIMAL_1000,
    val supportsDirectGallerySave: Boolean = true,
    val isSavingOrSharing: Boolean = false,
    val showDiscardDialog: Boolean = false,
    val showKbInfoSheet: Boolean = false,
    val hasDirtyEdits: Boolean = false,
) {
    val canProcess: Boolean
        get() = sourceMetadata != null &&
            phase is CompressPhase.Configuring &&
            (mode == CompressUiMode.QUALITY_PERCENT || (targetError == null && targetValueText.isNotBlank()))

    val showPngLosslessWarning: Boolean
        get() = mode == CompressUiMode.TARGET_SIZE && outputFormat == ImageFormat.PNG
}

class CompressViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val metadataReader: MediaMetadataReader,
    private val compressionEngine: ImageCompressionEngine,
    private val resizeEngine: ImageResizeEngine,
    private val mediaOutputWriter: MediaOutputWriter,
    private val historyRepository: HistoryRepository,
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        CompressUiState(
            supportsDirectGallerySave = mediaOutputWriter.supportsDirectMediaStoreSave(),
            targetValueText = savedStateHandle[KEY_TARGET_TEXT] ?: "50",
            isMegabytes = savedStateHandle[KEY_IS_MB] ?: false,
            qualityPercent = savedStateHandle[KEY_QUALITY] ?: 80,
            minQuality = savedStateHandle[KEY_MIN_QUALITY] ?: CompressionPlanConfig.DEFAULT_MIN_QUALITY,
            allowDimensionReduction = savedStateHandle[KEY_ALLOW_DOWNSCALE] ?: true,
        ),
    )
    val uiState: StateFlow<CompressUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<CompressEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<CompressEffect> = _effects.asSharedFlow()

    private var activeJob: Job? = null
    private var lastRecordedJobId: String? = null

    init {
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            _uiState.update { state ->
                val formatFromState = savedStateHandle.get<String>(KEY_FORMAT)?.let(ImageFormat::fromStorageKey)
                state.copy(
                    outputFormat = formatFromState ?: if (prefs.defaultFormat == ImageFormat.PNG) {
                        ImageFormat.JPEG
                    } else {
                        prefs.defaultFormat
                    },
                    kbUnitStandard = prefs.kbUnitStandard,
                )
            }
        }
    }

    fun onImagePicked(uriString: String) {
        if (activeJob?.isActive == true) return
        cleanupResultOutput()

        _uiState.update {
            it.copy(
                phase = CompressPhase.LoadingMetadata,
                sourceMetadata = null,
                sourceThumbnail = null,
                previewOriginal = null,
                previewOutput = null,
                hasDirtyEdits = false,
            )
        }

        viewModelScope.launch {
            when (val res = metadataReader.read(uriString)) {
                is AppResult.Error -> _uiState.update {
                    it.copy(phase = CompressPhase.Error(mapMediaError(res.error)))
                }
                is AppResult.Success -> {
                    val meta = res.value
                    _uiState.update { state ->
                        val validatedError = validateCurrentTarget(state.targetValueText, state.isMegabytes, state.kbUnitStandard)
                        state.copy(
                            phase = CompressPhase.Configuring,
                            sourceMetadata = meta,
                            targetError = validatedError,
                        )
                    }
                    val thumb = resizeEngine.decodeSinglePreview(uriString, maxEdgePx = 400)
                    _uiState.update { it.copy(sourceThumbnail = thumb?.asImageBitmap()) }
                }
            }
        }
    }

    fun onModeChanged(mode: CompressUiMode) {
        _uiState.update { it.copy(mode = mode, hasDirtyEdits = true) }
    }

    fun onTargetValueChanged(raw: String) {
        val filtered = raw.filter { it.isDigit() || it == '.' }.take(8)
        savedStateHandle[KEY_TARGET_TEXT] = filtered
        _uiState.update { state ->
            state.copy(
                targetValueText = filtered,
                targetError = validateCurrentTarget(filtered, state.isMegabytes, state.kbUnitStandard),
                hasDirtyEdits = true,
            )
        }
    }

    fun onUnitToggle(isMegabytes: Boolean) {
        savedStateHandle[KEY_IS_MB] = isMegabytes
        _uiState.update { state ->
            state.copy(
                isMegabytes = isMegabytes,
                targetError = validateCurrentTarget(state.targetValueText, isMegabytes, state.kbUnitStandard),
                hasDirtyEdits = true,
            )
        }
    }

    fun onQuickTargetSelected(valueText: String, isMegabytes: Boolean) {
        savedStateHandle[KEY_TARGET_TEXT] = valueText
        savedStateHandle[KEY_IS_MB] = isMegabytes
        _uiState.update { state ->
            state.copy(
                mode = CompressUiMode.TARGET_SIZE,
                targetValueText = valueText,
                isMegabytes = isMegabytes,
                targetError = validateCurrentTarget(valueText, isMegabytes, state.kbUnitStandard),
                hasDirtyEdits = true,
            )
        }
    }

    fun onQualityPercentChanged(quality: Int) {
        val safe = quality.coerceIn(5, 100)
        savedStateHandle[KEY_QUALITY] = safe
        _uiState.update { it.copy(qualityPercent = safe, hasDirtyEdits = true) }
    }

    fun onMinQualityChanged(minQuality: Int) {
        val safe = minQuality.coerceIn(10, 80)
        savedStateHandle[KEY_MIN_QUALITY] = safe
        _uiState.update { it.copy(minQuality = safe, hasDirtyEdits = true) }
    }

    fun onAllowDimensionReductionChanged(allowed: Boolean) {
        savedStateHandle[KEY_ALLOW_DOWNSCALE] = allowed
        _uiState.update { it.copy(allowDimensionReduction = allowed, hasDirtyEdits = true) }
    }

    fun onFormatChanged(format: ImageFormat) {
        savedStateHandle[KEY_FORMAT] = format.name
        _uiState.update { it.copy(outputFormat = format, hasDirtyEdits = true) }
    }

    fun onJpegBackgroundChanged(colorArgb: Int) {
        _uiState.update { it.copy(jpegBackgroundColorArgb = colorArgb, hasDirtyEdits = true) }
    }

    fun onToggleKbInfoSheet(visible: Boolean) {
        _uiState.update { it.copy(showKbInfoSheet = visible) }
    }

    fun onStartCompression() {
        val state = _uiState.value
        val meta = state.sourceMetadata ?: return
        if (activeJob?.isActive == true) return

        val mode = when (state.mode) {
            CompressUiMode.QUALITY_PERCENT -> CompressionMode.Quality(state.qualityPercent)
            CompressUiMode.TARGET_SIZE -> {
                val validation = InputValidators.validateTargetSize(
                    rawValue = state.targetValueText,
                    isMegabytes = state.isMegabytes,
                    standard = state.kbUnitStandard,
                )
                if (validation is InputValidators.ValidationOutcome.Invalid) {
                    _uiState.update { it.copy(targetError = validation.reason) }
                    return
                }
                val parsed = state.targetValueText.trim().toDouble()
                val targetBytes = if (state.isMegabytes) {
                    UnitFormatter.mbToBytes(parsed, state.kbUnitStandard)
                } else {
                    UnitFormatter.kbToBytes(parsed, state.kbUnitStandard)
                }
                CompressionMode.TargetSize(
                    targetBytes = targetBytes,
                    minQuality = state.minQuality,
                    allowDimensionReduction = state.allowDimensionReduction,
                )
            }
        }

        val request = CompressionRequest(
            sourceMetadata = meta,
            outputFormat = state.outputFormat,
            mode = mode,
            jpegBackgroundColorArgb = state.jpegBackgroundColorArgb,
        )

        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(phase = CompressPhase.Processing(CompressionProgress(CompressionStage.PREPARING)))
            }
            try {
                when (
                    val res = compressionEngine.executeCompression(request) { progress ->
                        _uiState.update { current ->
                            if (current.phase is CompressPhase.Processing) {
                                current.copy(phase = CompressPhase.Processing(progress))
                            } else {
                                current
                            }
                        }
                    }
                ) {
                    is AppResult.Error -> {
                        _uiState.update { it.copy(phase = CompressPhase.Error(mapProcessingError(res.error))) }
                    }
                    is AppResult.Success -> {
                        val compResult = res.value
                        val previewPair = resizeEngine.decodePreviewPair(
                            originalUriString = meta.uriString,
                            outputFile = compResult.output.tempFile,
                        )
                        recordVerifiedHistoryOnce(compResult)
                        _uiState.update {
                            it.copy(
                                phase = CompressPhase.VerifiedResult(result = compResult),
                                previewOriginal = previewPair.original?.asImageBitmap(),
                                previewOutput = previewPair.output?.asImageBitmap(),
                                hasDirtyEdits = false,
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(phase = CompressPhase.Configuring) }
                _effects.tryEmit(CompressEffect.ShowMessage(CompressToastKey.CANCELLED))
            } finally {
                activeJob = null
            }
        }
    }

    fun onRetryWithFormat(format: ImageFormat) {
        cleanupResultOutput()
        onFormatChanged(format)
        _uiState.update { it.copy(phase = CompressPhase.Configuring) }
        onStartCompression()
    }

    fun onRetryWithDimensionReduction() {
        cleanupResultOutput()
        onAllowDimensionReductionChanged(true)
        _uiState.update { it.copy(phase = CompressPhase.Configuring) }
        onStartCompression()
    }

    fun onCancelProcessing() {
        val job = activeJob ?: return
        if (!job.isActive) return
        _uiState.update { it.copy(phase = CompressPhase.Cancelling) }
        job.cancel()
    }

    fun onAdjustSettings() {
        cleanupResultOutput()
        _uiState.update {
            it.copy(
                phase = CompressPhase.Configuring,
                previewOriginal = null,
                previewOutput = null,
            )
        }
    }

    fun onSavePrimaryClicked() {
        val resState = _uiState.value.phase as? CompressPhase.VerifiedResult ?: return
        if (_uiState.value.supportsDirectGallerySave) {
            saveToMediaStore(resState)
        } else {
            _effects.tryEmit(
                CompressEffect.LaunchSafSave(
                    suggestedName = resState.result.output.displayName,
                    mimeType = resState.result.output.outputSpec.expectedFormat.mimeType,
                ),
            )
        }
    }

    fun onSaveAsClicked() {
        val resState = _uiState.value.phase as? CompressPhase.VerifiedResult ?: return
        _effects.tryEmit(
            CompressEffect.LaunchSafSave(
                suggestedName = resState.result.output.displayName,
                mimeType = resState.result.output.outputSpec.expectedFormat.mimeType,
            ),
        )
    }

    fun onSafDocumentChosen(uriString: String) {
        val resState = _uiState.value.phase as? CompressPhase.VerifiedResult ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingOrSharing = true) }
            val saveRes = mediaOutputWriter.saveVerifiedOutput(
                sourceTempFile = resState.result.output.tempFile,
                displayName = resState.result.output.displayName,
                spec = resState.result.output.outputSpec,
                destination = SaveDestination.SafDocument(uriString),
            )
            _uiState.update { current ->
                when (saveRes) {
                    is AppResult.Success -> {
                        _effects.tryEmit(CompressEffect.ShowMessage(CompressToastKey.SAVED_VIA_SAF))
                        current.copy(isSavingOrSharing = false, phase = resState.copy(isSaved = true))
                    }
                    is AppResult.Error -> {
                        _effects.tryEmit(CompressEffect.ShowMessage(CompressToastKey.SAVE_FAILED))
                        current.copy(isSavingOrSharing = false)
                    }
                }
            }
        }
    }

    fun onShareClicked() {
        val resState = _uiState.value.phase as? CompressPhase.VerifiedResult ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingOrSharing = true) }
            val shareRes = mediaOutputWriter.createShareIntent(
                sourceTempFile = resState.result.output.tempFile,
                displayName = resState.result.output.displayName,
                spec = resState.result.output.outputSpec,
            )
            _uiState.update { it.copy(isSavingOrSharing = false) }
            when (shareRes) {
                is AppResult.Success -> _effects.tryEmit(CompressEffect.LaunchShareSheet(shareRes.value))
                is AppResult.Error -> _effects.tryEmit(CompressEffect.ShowMessage(CompressToastKey.SHARE_FAILED))
            }
        }
    }

    fun onNavigateBackRequested() {
        val phase = _uiState.value.phase
        when {
            phase is CompressPhase.Processing || phase is CompressPhase.Cancelling -> onCancelProcessing()
            phase is CompressPhase.VerifiedResult && !phase.isSaved -> {
                _uiState.update { it.copy(showDiscardDialog = true) }
            }
            phase is CompressPhase.Configuring && _uiState.value.hasDirtyEdits -> {
                _uiState.update { it.copy(showDiscardDialog = true) }
            }
            else -> _effects.tryEmit(CompressEffect.NavigateBack)
        }
    }

    fun onDismissDiscardDialog() {
        _uiState.update { it.copy(showDiscardDialog = false) }
    }

    fun onConfirmDiscard() {
        cleanupResultOutput()
        _uiState.update { it.copy(showDiscardDialog = false) }
        _effects.tryEmit(CompressEffect.NavigateBack)
    }

    private fun saveToMediaStore(resState: CompressPhase.VerifiedResult) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingOrSharing = true) }
            val saveRes = mediaOutputWriter.saveVerifiedOutput(
                sourceTempFile = resState.result.output.tempFile,
                displayName = resState.result.output.displayName,
                spec = resState.result.output.outputSpec,
                destination = SaveDestination.MediaStoreGallery(),
            )
            _uiState.update { current ->
                when (saveRes) {
                    is AppResult.Success -> {
                        _effects.tryEmit(CompressEffect.ShowMessage(CompressToastKey.SAVED_TO_GALLERY))
                        current.copy(isSavingOrSharing = false, phase = resState.copy(isSaved = true))
                    }
                    is AppResult.Error -> {
                        _effects.tryEmit(CompressEffect.ShowMessage(CompressToastKey.SAVE_FAILED))
                        current.copy(isSavingOrSharing = false)
                    }
                }
            }
        }
    }

    private suspend fun recordVerifiedHistoryOnce(compResult: CompressionResult) {
        val out = compResult.output
        if (lastRecordedJobId == out.jobId) return
        lastRecordedJobId = out.jobId
        runCatching {
            historyRepository.record(
                HistoryEntry(
                    id = out.jobId,
                    operationTypeKey = OperationType.COMPRESS.storageKey,
                    statusKey = ProcessingStatus.COMPLETED.storageKey,
                    inputLabel = out.originalMetadata.displayName,
                    outputLabel = out.displayName,
                    inputBytes = out.originalMetadata.byteSize,
                    outputBytes = out.receipt.actualBytes,
                    outputWidthPx = out.receipt.widthPx,
                    outputHeightPx = out.receipt.heightPx,
                    outputFormatKey = out.outputSpec.expectedFormat.name,
                    createdAtEpochMs = out.receipt.verifiedAtEpochMs,
                ),
            )
        }
    }

    private fun cleanupResultOutput() {
        val tempDirName = (_uiState.value.phase as? CompressPhase.VerifiedResult)?.result?.output?.tempDirName
        if (tempDirName != null) {
            viewModelScope.launch { compressionEngine.cleanupJob(tempDirName) }
        }
    }

    private fun validateCurrentTarget(
        text: String,
        isMb: Boolean,
        standard: KbUnitStandard,
    ): InputValidators.ValidationReason? =
        (InputValidators.validateTargetSize(text, isMb, standard) as? InputValidators.ValidationOutcome.Invalid)?.reason

    private fun mapMediaError(error: MediaError): CompressErrorKey =
        when (error) {
            is MediaError.PermissionRevoked -> CompressErrorKey.PERMISSION_REVOKED
            is MediaError.UnsupportedFormat -> CompressErrorKey.UNSUPPORTED_FORMAT
            is MediaError.CorruptedFile -> CompressErrorKey.CORRUPTED_FILE
            is MediaError.EmptyFile -> CompressErrorKey.EMPTY_FILE
            is MediaError.InsufficientStorage -> CompressErrorKey.INSUFFICIENT_STORAGE
            is MediaError.Cancelled, is MediaError.IoFailure -> CompressErrorKey.GENERIC
        }

    private fun mapProcessingError(error: ProcessingError): CompressErrorKey =
        when (error) {
            is ProcessingError.OutOfMemory -> CompressErrorKey.OUT_OF_MEMORY
            is ProcessingError.InsufficientStorage -> CompressErrorKey.INSUFFICIENT_STORAGE
            is ProcessingError.VerificationFailed -> CompressErrorKey.VERIFICATION_FAILED
            is ProcessingError.InvalidDimensions,
            is ProcessingError.ExceedsPixelLimit,
            is ProcessingError.Cancelled,
            is ProcessingError.EncodeFailed,
            -> CompressErrorKey.GENERIC
        }

    override fun onCleared() {
        val tempDirName = (_uiState.value.phase as? CompressPhase.VerifiedResult)?.result?.output?.tempDirName
        if (tempDirName != null) {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                compressionEngine.cleanupJob(tempDirName)
            }
        }
        super.onCleared()
    }

    private companion object {
        const val KEY_TARGET_TEXT = "compress_target_text"
        const val KEY_IS_MB = "compress_is_mb"
        const val KEY_FORMAT = "compress_format"
        const val KEY_QUALITY = "compress_quality"
        const val KEY_MIN_QUALITY = "compress_min_quality"
        const val KEY_ALLOW_DOWNSCALE = "compress_allow_downscale"
    }
}
