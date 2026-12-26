package com.shubham.photoresizer.feature.resize

import android.content.Intent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import com.shubham.photoresizer.core.image.geometry.ResizeGeometryCalculator
import com.shubham.photoresizer.core.image.model.FitMode
import com.shubham.photoresizer.core.image.model.ImageProcessingRequest
import com.shubham.photoresizer.core.image.model.ProcessedOutput
import com.shubham.photoresizer.core.image.model.ResamplingMode
import com.shubham.photoresizer.core.image.model.ResizeConfig
import com.shubham.photoresizer.core.image.resize.ImageResizeEngine
import com.shubham.photoresizer.core.image.resize.ResizeStage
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

sealed interface ResizePhase {
    data object Idle : ResizePhase
    data object LoadingMetadata : ResizePhase
    data object Configuring : ResizePhase
    data class Processing(val stage: ResizeStage) : ResizePhase
    data object Cancelling : ResizePhase
    data class VerifiedResult(
        val output: ProcessedOutput,
        val isSaved: Boolean = false,
        val savedDisplayName: String? = null,
    ) : ResizePhase
    data class Error(val messageKey: ResizeErrorKey) : ResizePhase
}

enum class ResizeErrorKey {
    PERMISSION_REVOKED,
    UNSUPPORTED_FORMAT,
    CORRUPTED_FILE,
    EMPTY_FILE,
    INSUFFICIENT_STORAGE,
    OUT_OF_MEMORY,
    EXCEEDS_PIXEL_LIMIT,
    VERIFICATION_FAILED,
    SAVE_FAILED,
    SHARE_FAILED,
    GENERIC,
}

sealed interface ResizeEffect {
    data class LaunchSafSave(val suggestedName: String, val mimeType: String) : ResizeEffect
    data class LaunchShareSheet(val intent: Intent) : ResizeEffect
    data class ShowMessage(val key: ResizeToastKey) : ResizeEffect
    data object NavigateBack : ResizeEffect
}

enum class ResizeToastKey {
    SAVED_TO_GALLERY,
    SAVED_VIA_SAF,
    SAVE_FAILED,
    SHARE_FAILED,
    CANCELLED,
}

data class ResizeUiState(
    val phase: ResizePhase = ResizePhase.Idle,
    val sourceMetadata: ImageMetadata? = null,
    val sourceThumbnail: ImageBitmap? = null,
    val previewOriginal: ImageBitmap? = null,
    val previewOutput: ImageBitmap? = null,
    val widthText: String = "",
    val heightText: String = "",
    val widthError: InputValidators.ValidationReason? = null,
    val heightError: InputValidators.ValidationReason? = null,
    val keepAspectRatio: Boolean = true,
    val showStretchWarning: Boolean = false,
    val fitMode: FitMode = FitMode.CONTAIN,
    val resamplingMode: ResamplingMode = ResamplingMode.HIGH_QUALITY,
    val outputFormat: ImageFormat = ImageFormat.JPEG,
    val quality: Int = 88,
    val paddingColorArgb: Int = ResizeConfig.WHITE_ARGB,
    val kbUnitStandard: KbUnitStandard = KbUnitStandard.DECIMAL_1000,
    val supportsDirectGallerySave: Boolean = true,
    val isSavingOrSharing: Boolean = false,
    val showDiscardDialog: Boolean = false,
    val hasDirtyEdits: Boolean = false,
) {
    val canProcess: Boolean
        get() = sourceMetadata != null &&
            widthError == null &&
            heightError == null &&
            widthText.isNotBlank() &&
            heightText.isNotBlank() &&
            phase is ResizePhase.Configuring
}

class ResizeViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val metadataReader: MediaMetadataReader,
    private val resizeEngine: ImageResizeEngine,
    private val mediaOutputWriter: MediaOutputWriter,
    private val historyRepository: HistoryRepository,
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ResizeUiState(
            supportsDirectGallerySave = mediaOutputWriter.supportsDirectMediaStoreSave(),
            widthText = savedStateHandle[KEY_WIDTH] ?: "",
            heightText = savedStateHandle[KEY_HEIGHT] ?: "",
            keepAspectRatio = savedStateHandle[KEY_LOCK_RATIO] ?: true,
            quality = savedStateHandle[KEY_QUALITY] ?: 88,
        ),
    )
    val uiState: StateFlow<ResizeUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<ResizeEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<ResizeEffect> = _effects.asSharedFlow()

    private var activeProcessingJob: Job? = null
    private var lastRecordedJobId: String? = null

    init {
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            _uiState.update { state ->
                state.copy(
                    outputFormat = state.outputFormat.takeIf { savedStateHandle.contains(KEY_FORMAT) }
                        ?: prefs.defaultFormat,
                    quality = if (savedStateHandle.contains(KEY_QUALITY)) state.quality else prefs.defaultQuality,
                    kbUnitStandard = prefs.kbUnitStandard,
                )
            }
        }
    }

    fun onImagePicked(uriString: String) {
        if (activeProcessingJob?.isActive == true) return
        val previousOutput = (_uiState.value.phase as? ResizePhase.VerifiedResult)?.output
        if (previousOutput != null) {
            viewModelScope.launch { resizeEngine.cleanupJob(previousOutput.tempDirName) }
        }

        _uiState.update {
            it.copy(
                phase = ResizePhase.LoadingMetadata,
                sourceMetadata = null,
                sourceThumbnail = null,
                previewOriginal = null,
                previewOutput = null,
                widthError = null,
                heightError = null,
                showStretchWarning = false,
                hasDirtyEdits = false,
            )
        }

        viewModelScope.launch {
            when (val result = metadataReader.read(uriString)) {
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(phase = ResizePhase.Error(mapMediaError(result.error)))
                    }
                }
                is AppResult.Success -> {
                    val meta = result.value
                    val wText = meta.orientedWidthPx.toString()
                    val hText = meta.orientedHeightPx.toString()
                    savedStateHandle[KEY_WIDTH] = wText
                    savedStateHandle[KEY_HEIGHT] = hText

                    val defaultFormat = meta.detectedFormat ?: _uiState.value.outputFormat
                    _uiState.update {
                        it.copy(
                            phase = ResizePhase.Configuring,
                            sourceMetadata = meta,
                            widthText = wText,
                            heightText = hText,
                            widthError = null,
                            heightError = null,
                            outputFormat = defaultFormat,
                            showStretchWarning = false,
                            hasDirtyEdits = false,
                        )
                    }
                    loadSourceThumbnail(uriString)
                }
            }
        }
    }

    private fun loadSourceThumbnail(uriString: String) {
        viewModelScope.launch {
            val bitmap = resizeEngine.decodeSinglePreview(
                originalUriString = uriString,
                maxEdgePx = 400,
            )
            _uiState.update {
                it.copy(sourceThumbnail = bitmap?.asImageBitmap())
            }
        }
    }

    fun onWidthChanged(raw: String) {
        val digitsOnly = raw.filter { it.isDigit() }.take(5)
        val meta = _uiState.value.sourceMetadata
        var newHeight = _uiState.value.heightText

        if (_uiState.value.keepAspectRatio && meta != null) {
            val parsedW = digitsOnly.toIntOrNull()
            if (parsedW != null && parsedW > 0) {
                newHeight = ResizeGeometryCalculator.calculateLinkedHeight(
                    sourceWidth = meta.orientedWidthPx,
                    sourceHeight = meta.orientedHeightPx,
                    targetWidth = parsedW,
                ).toString()
            }
        }
        updateDimensionsState(digitsOnly, newHeight)
    }

    fun onHeightChanged(raw: String) {
        val digitsOnly = raw.filter { it.isDigit() }.take(5)
        val meta = _uiState.value.sourceMetadata
        var newWidth = _uiState.value.widthText

        if (_uiState.value.keepAspectRatio && meta != null) {
            val parsedH = digitsOnly.toIntOrNull()
            if (parsedH != null && parsedH > 0) {
                newWidth = ResizeGeometryCalculator.calculateLinkedWidth(
                    sourceWidth = meta.orientedWidthPx,
                    sourceHeight = meta.orientedHeightPx,
                    targetHeight = parsedH,
                ).toString()
            }
        }
        updateDimensionsState(newWidth, digitsOnly)
    }

    fun onToggleAspectLock() {
        val nextLock = !_uiState.value.keepAspectRatio
        savedStateHandle[KEY_LOCK_RATIO] = nextLock
        val meta = _uiState.value.sourceMetadata
        var newHeight = _uiState.value.heightText
        if (nextLock && meta != null) {
            val parsedW = _uiState.value.widthText.toIntOrNull()
            if (parsedW != null && parsedW > 0) {
                newHeight = ResizeGeometryCalculator.calculateLinkedHeight(
                    sourceWidth = meta.orientedWidthPx,
                    sourceHeight = meta.orientedHeightPx,
                    targetWidth = parsedW,
                ).toString()
            }
        }
        _uiState.update { it.copy(keepAspectRatio = nextLock) }
        updateDimensionsState(_uiState.value.widthText, newHeight)
    }

    fun onApplyScalePercent(percent: Int) {
        val meta = _uiState.value.sourceMetadata ?: return
        val factor = percent / 100.0
        val newW = (meta.orientedWidthPx * factor).toInt().coerceIn(
            InputValidators.MIN_DIMENSION_PX,
            InputValidators.MAX_DIMENSION_PX,
        )
        val newH = (meta.orientedHeightPx * factor).toInt().coerceIn(
            InputValidators.MIN_DIMENSION_PX,
            InputValidators.MAX_DIMENSION_PX,
        )
        updateDimensionsState(newW.toString(), newH.toString())
    }

    fun onApplyLongestEdge(maxEdgePx: Int) {
        val meta = _uiState.value.sourceMetadata ?: return
        val srcW = meta.orientedWidthPx
        val srcH = meta.orientedHeightPx
        val (newW, newH) = if (srcW >= srcH) {
            maxEdgePx to ResizeGeometryCalculator.calculateLinkedHeight(srcW, srcH, maxEdgePx)
        } else {
            ResizeGeometryCalculator.calculateLinkedWidth(srcW, srcH, maxEdgePx) to maxEdgePx
        }
        updateDimensionsState(newW.toString(), newH.toString())
    }

    fun onFormatChanged(format: ImageFormat) {
        savedStateHandle[KEY_FORMAT] = format.name
        _uiState.update { it.copy(outputFormat = format, hasDirtyEdits = true) }
    }

    fun onQualityChanged(quality: Int) {
        val safe = quality.coerceIn(1, 100)
        savedStateHandle[KEY_QUALITY] = safe
        _uiState.update { it.copy(quality = safe, hasDirtyEdits = true) }
    }

    fun onResamplingModeChanged(mode: ResamplingMode) {
        _uiState.update { it.copy(resamplingMode = mode, hasDirtyEdits = true) }
    }

    fun onPaddingColorChanged(colorArgb: Int) {
        _uiState.update { it.copy(paddingColorArgb = colorArgb, hasDirtyEdits = true) }
    }

    fun onStartResize() {
        val state = _uiState.value
        val meta = state.sourceMetadata ?: return
        if (activeProcessingJob?.isActive == true) return

        val (wCheck, hCheck) = InputValidators.validateDimensions(state.widthText, state.heightText)
        if (wCheck is InputValidators.ValidationOutcome.Invalid || hCheck is InputValidators.ValidationOutcome.Invalid) {
            _uiState.update {
                it.copy(
                    widthError = (wCheck as? InputValidators.ValidationOutcome.Invalid)?.reason,
                    heightError = (hCheck as? InputValidators.ValidationOutcome.Invalid)?.reason,
                )
            }
            return
        }

        val targetW = state.widthText.trim().toInt()
        val targetH = state.heightText.trim().toInt()
        val request = ImageProcessingRequest(
            sourceMetadata = meta,
            resizeConfig = ResizeConfig(
                targetWidthPx = targetW,
                targetHeightPx = targetH,
                keepAspectRatio = state.keepAspectRatio,
                fitMode = state.fitMode,
                paddingColorArgb = state.paddingColorArgb,
                resamplingMode = state.resamplingMode,
                outputFormat = state.outputFormat,
                quality = state.quality,
            ),
        )

        activeProcessingJob = viewModelScope.launch {
            _uiState.update { it.copy(phase = ResizePhase.Processing(ResizeStage.PREPARING)) }
            try {
                when (
                    val result = resizeEngine.executeResize(request) { stage ->
                        _uiState.update { current ->
                            if (current.phase is ResizePhase.Processing) {
                                current.copy(phase = ResizePhase.Processing(stage))
                            } else {
                                current
                            }
                        }
                    }
                ) {
                    is AppResult.Error -> {
                        _uiState.update {
                            it.copy(phase = ResizePhase.Error(mapProcessingError(result.error)))
                        }
                    }
                    is AppResult.Success -> {
                        val output = result.value
                        val previewPair = resizeEngine.decodePreviewPair(
                            originalUriString = meta.uriString,
                            outputFile = output.tempFile,
                        )
                        recordVerifiedHistoryOnce(output)
                        _uiState.update {
                            it.copy(
                                phase = ResizePhase.VerifiedResult(output = output),
                                previewOriginal = previewPair.original?.asImageBitmap(),
                                previewOutput = previewPair.output?.asImageBitmap(),
                                hasDirtyEdits = false,
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(phase = ResizePhase.Configuring) }
                _effects.tryEmit(ResizeEffect.ShowMessage(ResizeToastKey.CANCELLED))
            } finally {
                activeProcessingJob = null
            }
        }
    }

    fun onCancelProcessing() {
        val job = activeProcessingJob ?: return
        if (!job.isActive) return
        _uiState.update { it.copy(phase = ResizePhase.Cancelling) }
        job.cancel()
    }

    fun onEditAgain() {
        val output = (_uiState.value.phase as? ResizePhase.VerifiedResult)?.output
        if (output != null) {
            viewModelScope.launch { resizeEngine.cleanupJob(output.tempDirName) }
        }
        _uiState.update {
            it.copy(
                phase = ResizePhase.Configuring,
                previewOriginal = null,
                previewOutput = null,
            )
        }
    }

    fun onSavePrimaryClicked() {
        val resultState = _uiState.value.phase as? ResizePhase.VerifiedResult ?: return
        if (_uiState.value.supportsDirectGallerySave) {
            saveToMediaStore(resultState)
        } else {
            _effects.tryEmit(
                ResizeEffect.LaunchSafSave(
                    suggestedName = resultState.output.displayName,
                    mimeType = resultState.output.outputSpec.expectedFormat.mimeType,
                ),
            )
        }
    }

    fun onSaveAsClicked() {
        val resultState = _uiState.value.phase as? ResizePhase.VerifiedResult ?: return
        _effects.tryEmit(
            ResizeEffect.LaunchSafSave(
                suggestedName = resultState.output.displayName,
                mimeType = resultState.output.outputSpec.expectedFormat.mimeType,
            ),
        )
    }

    fun onSafDocumentChosen(uriString: String) {
        val resultState = _uiState.value.phase as? ResizePhase.VerifiedResult ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingOrSharing = true) }
            val result = mediaOutputWriter.saveVerifiedOutput(
                sourceTempFile = resultState.output.tempFile,
                displayName = resultState.output.displayName,
                spec = resultState.output.outputSpec,
                destination = SaveDestination.SafDocument(uriString),
            )
            _uiState.update { current ->
                when (result) {
                    is AppResult.Success -> {
                        _effects.tryEmit(ResizeEffect.ShowMessage(ResizeToastKey.SAVED_VIA_SAF))
                        current.copy(
                            isSavingOrSharing = false,
                            phase = resultState.copy(isSaved = true, savedDisplayName = result.value.displayName),
                        )
                    }
                    is AppResult.Error -> {
                        _effects.tryEmit(ResizeEffect.ShowMessage(ResizeToastKey.SAVE_FAILED))
                        current.copy(isSavingOrSharing = false)
                    }
                }
            }
        }
    }

    fun onShareClicked() {
        val resultState = _uiState.value.phase as? ResizePhase.VerifiedResult ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingOrSharing = true) }
            val result = mediaOutputWriter.createShareIntent(
                sourceTempFile = resultState.output.tempFile,
                displayName = resultState.output.displayName,
                spec = resultState.output.outputSpec,
            )
            _uiState.update { it.copy(isSavingOrSharing = false) }
            when (result) {
                is AppResult.Success -> _effects.tryEmit(ResizeEffect.LaunchShareSheet(result.value))
                is AppResult.Error -> _effects.tryEmit(ResizeEffect.ShowMessage(ResizeToastKey.SHARE_FAILED))
            }
        }
    }

    fun onNavigateBackRequested() {
        val phase = _uiState.value.phase
        when {
            phase is ResizePhase.Processing || phase is ResizePhase.Cancelling -> onCancelProcessing()
            phase is ResizePhase.VerifiedResult && !phase.isSaved -> {
                _uiState.update { it.copy(showDiscardDialog = true) }
            }
            phase is ResizePhase.Configuring && _uiState.value.hasDirtyEdits -> {
                _uiState.update { it.copy(showDiscardDialog = true) }
            }
            else -> _effects.tryEmit(ResizeEffect.NavigateBack)
        }
    }

    fun onDismissDiscardDialog() {
        _uiState.update { it.copy(showDiscardDialog = false) }
    }

    fun onConfirmDiscard() {
        val output = (_uiState.value.phase as? ResizePhase.VerifiedResult)?.output
        if (output != null) {
            viewModelScope.launch { resizeEngine.cleanupJob(output.tempDirName) }
        }
        _uiState.update { it.copy(showDiscardDialog = false) }
        _effects.tryEmit(ResizeEffect.NavigateBack)
    }

    private fun saveToMediaStore(resultState: ResizePhase.VerifiedResult) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingOrSharing = true) }
            val result = mediaOutputWriter.saveVerifiedOutput(
                sourceTempFile = resultState.output.tempFile,
                displayName = resultState.output.displayName,
                spec = resultState.output.outputSpec,
                destination = SaveDestination.MediaStoreGallery(),
            )
            _uiState.update { current ->
                when (result) {
                    is AppResult.Success -> {
                        _effects.tryEmit(ResizeEffect.ShowMessage(ResizeToastKey.SAVED_TO_GALLERY))
                        current.copy(
                            isSavingOrSharing = false,
                            phase = resultState.copy(isSaved = true, savedDisplayName = result.value.displayName),
                        )
                    }
                    is AppResult.Error -> {
                        _effects.tryEmit(ResizeEffect.ShowMessage(ResizeToastKey.SAVE_FAILED))
                        current.copy(isSavingOrSharing = false)
                    }
                }
            }
        }
    }

    private suspend fun recordVerifiedHistoryOnce(output: ProcessedOutput) {
        if (lastRecordedJobId == output.jobId) return
        lastRecordedJobId = output.jobId
        runCatching {
            historyRepository.record(
                HistoryEntry(
                    id = output.jobId,
                    operationTypeKey = OperationType.RESIZE.storageKey,
                    statusKey = ProcessingStatus.COMPLETED.storageKey,
                    inputLabel = output.originalMetadata.displayName,
                    outputLabel = output.displayName,
                    inputBytes = output.originalMetadata.byteSize,
                    outputBytes = output.receipt.actualBytes,
                    outputWidthPx = output.receipt.widthPx,
                    outputHeightPx = output.receipt.heightPx,
                    outputFormatKey = output.outputSpec.expectedFormat.name,
                    createdAtEpochMs = output.receipt.verifiedAtEpochMs,
                ),
            )
        }
    }

    private fun updateDimensionsState(widthText: String, heightText: String) {
        savedStateHandle[KEY_WIDTH] = widthText
        savedStateHandle[KEY_HEIGHT] = heightText
        val (wCheck, hCheck) = InputValidators.validateDimensions(widthText, heightText)
        val meta = _uiState.value.sourceMetadata
        val stretchWarning = if (!_uiState.value.keepAspectRatio &&
            meta != null &&
            wCheck is InputValidators.ValidationOutcome.Valid &&
            hCheck is InputValidators.ValidationOutcome.Valid
        ) {
            ResizeGeometryCalculator.hasNoticeableAspectDistortion(
                sourceWidth = meta.orientedWidthPx,
                sourceHeight = meta.orientedHeightPx,
                targetWidth = widthText.trim().toInt(),
                targetHeight = heightText.trim().toInt(),
            )
        } else {
            false
        }

        _uiState.update {
            it.copy(
                widthText = widthText,
                heightText = heightText,
                widthError = (wCheck as? InputValidators.ValidationOutcome.Invalid)?.reason,
                heightError = (hCheck as? InputValidators.ValidationOutcome.Invalid)?.reason,
                showStretchWarning = stretchWarning,
                hasDirtyEdits = true,
            )
        }
    }

    private fun mapMediaError(error: MediaError): ResizeErrorKey =
        when (error) {
            is MediaError.PermissionRevoked -> ResizeErrorKey.PERMISSION_REVOKED
            is MediaError.UnsupportedFormat -> ResizeErrorKey.UNSUPPORTED_FORMAT
            is MediaError.CorruptedFile -> ResizeErrorKey.CORRUPTED_FILE
            is MediaError.EmptyFile -> ResizeErrorKey.EMPTY_FILE
            is MediaError.InsufficientStorage -> ResizeErrorKey.INSUFFICIENT_STORAGE
            is MediaError.Cancelled, is MediaError.IoFailure -> ResizeErrorKey.GENERIC
        }

    private fun mapProcessingError(error: ProcessingError): ResizeErrorKey =
        when (error) {
            is ProcessingError.OutOfMemory -> ResizeErrorKey.OUT_OF_MEMORY
            is ProcessingError.ExceedsPixelLimit -> ResizeErrorKey.EXCEEDS_PIXEL_LIMIT
            is ProcessingError.InsufficientStorage -> ResizeErrorKey.INSUFFICIENT_STORAGE
            is ProcessingError.VerificationFailed -> ResizeErrorKey.VERIFICATION_FAILED
            is ProcessingError.InvalidDimensions,
            is ProcessingError.Cancelled,
            is ProcessingError.EncodeFailed,
            -> ResizeErrorKey.GENERIC
        }

    override fun onCleared() {
        val tempDirName = (_uiState.value.phase as? ResizePhase.VerifiedResult)?.output?.tempDirName
        if (tempDirName != null) {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                resizeEngine.cleanupJob(tempDirName)
            }
        }
        super.onCleared()
    }

    private companion object {
        const val KEY_WIDTH = "resize_width"
        const val KEY_HEIGHT = "resize_height"
        const val KEY_LOCK_RATIO = "resize_lock_ratio"
        const val KEY_FORMAT = "resize_format"
        const val KEY_QUALITY = "resize_quality"
    }
}
