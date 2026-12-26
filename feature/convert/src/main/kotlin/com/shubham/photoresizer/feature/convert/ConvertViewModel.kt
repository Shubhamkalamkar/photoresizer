package com.shubham.photoresizer.feature.convert

import android.content.Intent
import android.os.Build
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
import com.shubham.photoresizer.core.data.history.HistoryEntry
import com.shubham.photoresizer.core.data.history.HistoryRepository
import com.shubham.photoresizer.core.data.preferences.PreferencesRepository
import com.shubham.photoresizer.core.image.convert.ConvertRequest
import com.shubham.photoresizer.core.image.convert.ConvertStage
import com.shubham.photoresizer.core.image.convert.ImageConvertEngine
import com.shubham.photoresizer.core.image.model.ProcessedOutput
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

sealed interface ConvertPhase {
    data object Idle : ConvertPhase
    data object LoadingMetadata : ConvertPhase
    data object Configuring : ConvertPhase
    data class Processing(val stage: ConvertStage) : ConvertPhase
    data object Cancelling : ConvertPhase
    data class VerifiedResult(
        val output: ProcessedOutput,
        val isSaved: Boolean = false,
    ) : ConvertPhase
    data class Error(val errorKey: ConvertErrorKey) : ConvertPhase
}

enum class ConvertErrorKey {
    PERMISSION_REVOKED,
    UNSUPPORTED_FORMAT,
    CORRUPTED_FILE,
    EMPTY_FILE,
    INSUFFICIENT_STORAGE,
    OUT_OF_MEMORY,
    VERIFICATION_FAILED,
    GENERIC,
}

sealed interface ConvertEffect {
    data class LaunchSafSave(val suggestedName: String, val mimeType: String) : ConvertEffect
    data class LaunchShareSheet(val intent: Intent) : ConvertEffect
    data class ShowMessage(val key: ConvertToastKey) : ConvertEffect
    data object NavigateBack : ConvertEffect
}

enum class ConvertToastKey {
    SAVED_TO_GALLERY,
    SAVED_VIA_SAF,
    SAVE_FAILED,
    SHARE_FAILED,
    CANCELLED,
}

data class ConvertUiState(
    val phase: ConvertPhase = ConvertPhase.Idle,
    val sourceMetadata: ImageMetadata? = null,
    val sourceThumbnail: ImageBitmap? = null,
    val previewOriginal: ImageBitmap? = null,
    val previewOutput: ImageBitmap? = null,
    val targetFormat: ImageFormat = ImageFormat.WEBP,
    val quality: Int = 90,
    val losslessWebp: Boolean = false,
    val supportsLosslessWebp: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
    val jpegBackgroundColorArgb: Int = ResizeConfig.WHITE_ARGB,
    val kbUnitStandard: KbUnitStandard = KbUnitStandard.DECIMAL_1000,
    val supportsDirectGallerySave: Boolean = true,
    val isSavingOrSharing: Boolean = false,
    val showDiscardDialog: Boolean = false,
    val hasDirtyEdits: Boolean = false,
)

class ConvertViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val metadataReader: MediaMetadataReader,
    private val convertEngine: ImageConvertEngine,
    private val resizeEngine: ImageResizeEngine,
    private val mediaOutputWriter: MediaOutputWriter,
    private val historyRepository: HistoryRepository,
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ConvertUiState(
            supportsDirectGallerySave = mediaOutputWriter.supportsDirectMediaStoreSave(),
            targetFormat = savedStateHandle.get<String>(KEY_FORMAT)?.let(ImageFormat::fromStorageKey) ?: ImageFormat.WEBP,
            quality = savedStateHandle[KEY_QUALITY] ?: 90,
            losslessWebp = savedStateHandle[KEY_LOSSLESS_WEBP] ?: false,
        ),
    )
    val uiState: StateFlow<ConvertUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<ConvertEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<ConvertEffect> = _effects.asSharedFlow()

    private var activeJob: Job? = null
    private var lastRecordedJobId: String? = null

    init {
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            _uiState.update { it.copy(kbUnitStandard = prefs.kbUnitStandard) }
        }
    }

    fun onImagePicked(uriString: String) {
        if (activeJob?.isActive == true) return
        cleanupResultOutput()
        _uiState.update {
            it.copy(
                phase = ConvertPhase.LoadingMetadata,
                sourceMetadata = null,
                sourceThumbnail = null,
                previewOriginal = null,
                previewOutput = null,
                hasDirtyEdits = false,
            )
        }

        viewModelScope.launch {
            when (val res = metadataReader.read(uriString)) {
                is AppResult.Error -> _uiState.update { it.copy(phase = ConvertPhase.Error(mapMediaError(res.error))) }
                is AppResult.Success -> {
                    val meta = res.value
                    val suggestedFormat = when (meta.detectedFormat) {
                        ImageFormat.JPEG -> ImageFormat.WEBP
                        ImageFormat.PNG -> ImageFormat.JPEG
                        ImageFormat.WEBP -> ImageFormat.JPEG
                        null -> ImageFormat.JPEG
                    }
                    _uiState.update { state ->
                        state.copy(
                            phase = ConvertPhase.Configuring,
                            sourceMetadata = meta,
                            targetFormat = if (savedStateHandle.contains(KEY_FORMAT)) state.targetFormat else suggestedFormat,
                        )
                    }
                    val thumb = resizeEngine.decodeSinglePreview(uriString, maxEdgePx = 400)
                    _uiState.update { it.copy(sourceThumbnail = thumb?.asImageBitmap()) }
                }
            }
        }
    }

    fun onFormatSelected(format: ImageFormat) {
        savedStateHandle[KEY_FORMAT] = format.name
        _uiState.update { it.copy(targetFormat = format, hasDirtyEdits = true) }
    }

    fun onQualityChanged(quality: Int) {
        val safe = quality.coerceIn(10, 100)
        savedStateHandle[KEY_QUALITY] = safe
        _uiState.update { it.copy(quality = safe, hasDirtyEdits = true) }
    }

    fun onLosslessWebpChanged(lossless: Boolean) {
        savedStateHandle[KEY_LOSSLESS_WEBP] = lossless
        _uiState.update { it.copy(losslessWebp = lossless, hasDirtyEdits = true) }
    }

    fun onJpegBackgroundChanged(colorArgb: Int) {
        _uiState.update { it.copy(jpegBackgroundColorArgb = colorArgb, hasDirtyEdits = true) }
    }

    fun onStartConvert() {
        val state = _uiState.value
        val meta = state.sourceMetadata ?: return
        if (activeJob?.isActive == true) return

        val request = ConvertRequest(
            sourceMetadata = meta,
            targetFormat = state.targetFormat,
            quality = state.quality,
            losslessWebp = state.supportsLosslessWebp && state.losslessWebp,
            jpegBackgroundColorArgb = state.jpegBackgroundColorArgb,
        )

        activeJob = viewModelScope.launch {
            _uiState.update { it.copy(phase = ConvertPhase.Processing(ConvertStage.PREPARING)) }
            try {
                when (
                    val res = convertEngine.executeConvert(request) { stage ->
                        _uiState.update { current ->
                            if (current.phase is ConvertPhase.Processing) {
                                current.copy(phase = ConvertPhase.Processing(stage))
                            } else {
                                current
                            }
                        }
                    }
                ) {
                    is AppResult.Error -> _uiState.update {
                        it.copy(phase = ConvertPhase.Error(mapProcessingError(res.error)))
                    }
                    is AppResult.Success -> {
                        val output = res.value
                        val previewPair = resizeEngine.decodePreviewPair(meta.uriString, output.tempFile)
                        recordVerifiedHistoryOnce(output)
                        _uiState.update {
                            it.copy(
                                phase = ConvertPhase.VerifiedResult(output = output),
                                previewOriginal = previewPair.original?.asImageBitmap(),
                                previewOutput = previewPair.output?.asImageBitmap(),
                                hasDirtyEdits = false,
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(phase = ConvertPhase.Configuring) }
                _effects.tryEmit(ConvertEffect.ShowMessage(ConvertToastKey.CANCELLED))
            } finally {
                activeJob = null
            }
        }
    }

    fun onCancelProcessing() {
        val job = activeJob ?: return
        if (!job.isActive) return
        _uiState.update { it.copy(phase = ConvertPhase.Cancelling) }
        job.cancel()
    }

    fun onAdjustSettings() {
        cleanupResultOutput()
        _uiState.update {
            it.copy(phase = ConvertPhase.Configuring, previewOriginal = null, previewOutput = null)
        }
    }

    fun onSavePrimaryClicked() {
        val resState = _uiState.value.phase as? ConvertPhase.VerifiedResult ?: return
        if (_uiState.value.supportsDirectGallerySave) {
            saveToMediaStore(resState)
        } else {
            _effects.tryEmit(
                ConvertEffect.LaunchSafSave(
                    suggestedName = resState.output.displayName,
                    mimeType = resState.output.outputSpec.expectedFormat.mimeType,
                ),
            )
        }
    }

    fun onSaveAsClicked() {
        val resState = _uiState.value.phase as? ConvertPhase.VerifiedResult ?: return
        _effects.tryEmit(
            ConvertEffect.LaunchSafSave(
                suggestedName = resState.output.displayName,
                mimeType = resState.output.outputSpec.expectedFormat.mimeType,
            ),
        )
    }

    fun onSafDocumentChosen(uriString: String) {
        val resState = _uiState.value.phase as? ConvertPhase.VerifiedResult ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingOrSharing = true) }
            val res = mediaOutputWriter.saveVerifiedOutput(
                sourceTempFile = resState.output.tempFile,
                displayName = resState.output.displayName,
                spec = resState.output.outputSpec,
                destination = SaveDestination.SafDocument(uriString),
            )
            _uiState.update { current ->
                when (res) {
                    is AppResult.Success -> {
                        _effects.tryEmit(ConvertEffect.ShowMessage(ConvertToastKey.SAVED_VIA_SAF))
                        current.copy(isSavingOrSharing = false, phase = resState.copy(isSaved = true))
                    }
                    is AppResult.Error -> {
                        _effects.tryEmit(ConvertEffect.ShowMessage(ConvertToastKey.SAVE_FAILED))
                        current.copy(isSavingOrSharing = false)
                    }
                }
            }
        }
    }

    fun onShareClicked() {
        val resState = _uiState.value.phase as? ConvertPhase.VerifiedResult ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingOrSharing = true) }
            val res = mediaOutputWriter.createShareIntent(
                sourceTempFile = resState.output.tempFile,
                displayName = resState.output.displayName,
                spec = resState.output.outputSpec,
            )
            _uiState.update { it.copy(isSavingOrSharing = false) }
            when (res) {
                is AppResult.Success -> _effects.tryEmit(ConvertEffect.LaunchShareSheet(res.value))
                is AppResult.Error -> _effects.tryEmit(ConvertEffect.ShowMessage(ConvertToastKey.SHARE_FAILED))
            }
        }
    }

    fun onNavigateBackRequested() {
        val phase = _uiState.value.phase
        when {
            phase is ConvertPhase.Processing || phase is ConvertPhase.Cancelling -> onCancelProcessing()
            phase is ConvertPhase.VerifiedResult && !phase.isSaved -> _uiState.update { it.copy(showDiscardDialog = true) }
            else -> _effects.tryEmit(ConvertEffect.NavigateBack)
        }
    }

    fun onDismissDiscardDialog() = _uiState.update { it.copy(showDiscardDialog = false) }

    fun onConfirmDiscard() {
        cleanupResultOutput()
        _uiState.update { it.copy(showDiscardDialog = false) }
        _effects.tryEmit(ConvertEffect.NavigateBack)
    }

    private fun saveToMediaStore(resState: ConvertPhase.VerifiedResult) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingOrSharing = true) }
            val res = mediaOutputWriter.saveVerifiedOutput(
                sourceTempFile = resState.output.tempFile,
                displayName = resState.output.displayName,
                spec = resState.output.outputSpec,
                destination = SaveDestination.MediaStoreGallery(),
            )
            _uiState.update { current ->
                when (res) {
                    is AppResult.Success -> {
                        _effects.tryEmit(ConvertEffect.ShowMessage(ConvertToastKey.SAVED_TO_GALLERY))
                        current.copy(isSavingOrSharing = false, phase = resState.copy(isSaved = true))
                    }
                    is AppResult.Error -> {
                        _effects.tryEmit(ConvertEffect.ShowMessage(ConvertToastKey.SAVE_FAILED))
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
                    operationTypeKey = OperationType.CONVERT.storageKey,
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

    private fun cleanupResultOutput() {
        val tempDirName = (_uiState.value.phase as? ConvertPhase.VerifiedResult)?.output?.tempDirName
        if (tempDirName != null) {
            viewModelScope.launch { convertEngine.cleanupJob(tempDirName) }
        }
    }

    private fun mapMediaError(error: MediaError): ConvertErrorKey =
        when (error) {
            is MediaError.PermissionRevoked -> ConvertErrorKey.PERMISSION_REVOKED
            is MediaError.UnsupportedFormat -> ConvertErrorKey.UNSUPPORTED_FORMAT
            is MediaError.CorruptedFile -> ConvertErrorKey.CORRUPTED_FILE
            is MediaError.EmptyFile -> ConvertErrorKey.EMPTY_FILE
            is MediaError.InsufficientStorage -> ConvertErrorKey.INSUFFICIENT_STORAGE
            is MediaError.Cancelled, is MediaError.IoFailure -> ConvertErrorKey.GENERIC
        }

    private fun mapProcessingError(error: ProcessingError): ConvertErrorKey =
        when (error) {
            is ProcessingError.OutOfMemory -> ConvertErrorKey.OUT_OF_MEMORY
            is ProcessingError.InsufficientStorage -> ConvertErrorKey.INSUFFICIENT_STORAGE
            is ProcessingError.VerificationFailed -> ConvertErrorKey.VERIFICATION_FAILED
            is ProcessingError.InvalidDimensions,
            is ProcessingError.ExceedsPixelLimit,
            is ProcessingError.Cancelled,
            is ProcessingError.EncodeFailed,
            -> ConvertErrorKey.GENERIC
        }

    override fun onCleared() {
        val tempDirName = (_uiState.value.phase as? ConvertPhase.VerifiedResult)?.output?.tempDirName
        if (tempDirName != null) {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                convertEngine.cleanupJob(tempDirName)
            }
        }
        super.onCleared()
    }

    private companion object {
        const val KEY_FORMAT = "convert_format"
        const val KEY_QUALITY = "convert_quality"
        const val KEY_LOSSLESS_WEBP = "convert_lossless_webp"
    }
}
