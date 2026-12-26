package com.shubham.photoresizer.feature.edit

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
import com.shubham.photoresizer.core.image.edit.CropAspectRatio
import com.shubham.photoresizer.core.image.edit.EditRequest
import com.shubham.photoresizer.core.image.edit.EditSessionState
import com.shubham.photoresizer.core.image.edit.EditStage
import com.shubham.photoresizer.core.image.edit.EditTransformMath
import com.shubham.photoresizer.core.image.edit.ImageEditEngine
import com.shubham.photoresizer.core.image.edit.NormalizedRect
import com.shubham.photoresizer.core.image.model.ProcessedOutput
import com.shubham.photoresizer.core.image.resize.ImageResizeEngine
import com.shubham.photoresizer.core.media.metadata.MediaMetadataReader
import com.shubham.photoresizer.core.media.model.ImageMetadata
import com.shubham.photoresizer.core.media.model.SaveDestination
import com.shubham.photoresizer.core.media.storage.MediaOutputWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.withContext

sealed interface EditPhase {
    data object Idle : EditPhase
    data object LoadingMetadata : EditPhase
    data object Configuring : EditPhase
    data class Processing(val stage: EditStage) : EditPhase
    data object Cancelling : EditPhase
    data class VerifiedResult(
        val output: ProcessedOutput,
        val isSaved: Boolean = false,
    ) : EditPhase
    data class Error(val errorKey: EditErrorKey) : EditPhase
}

enum class EditErrorKey {
    PERMISSION_REVOKED,
    UNSUPPORTED_FORMAT,
    CORRUPTED_FILE,
    EMPTY_FILE,
    INSUFFICIENT_STORAGE,
    OUT_OF_MEMORY,
    VERIFICATION_FAILED,
    GENERIC,
}

sealed interface EditEffect {
    data class LaunchSafSave(val suggestedName: String, val mimeType: String) : EditEffect
    data class LaunchShareSheet(val intent: Intent) : EditEffect
    data class ShowMessage(val key: EditToastKey) : EditEffect
    data object NavigateBack : EditEffect
}

enum class EditToastKey {
    SAVED_TO_GALLERY,
    SAVED_VIA_SAF,
    SAVE_FAILED,
    SHARE_FAILED,
    CANCELLED,
}

data class EditUiState(
    val phase: EditPhase = EditPhase.Idle,
    val sourceMetadata: ImageMetadata? = null,
    val transformedPreview: ImageBitmap? = null,
    val previewOriginal: ImageBitmap? = null,
    val previewOutput: ImageBitmap? = null,
    val session: EditSessionState = EditSessionState(),
    val outputFormat: ImageFormat = ImageFormat.JPEG,
    val quality: Int = 90,
    val kbUnitStandard: KbUnitStandard = KbUnitStandard.DECIMAL_1000,
    val supportsDirectGallerySave: Boolean = true,
    val isSavingOrSharing: Boolean = false,
    val showDiscardDialog: Boolean = false,
) {
    val cropRect: NormalizedRect
        get() = NormalizedRect(
            left = session.current.cropLeft,
            top = session.current.cropTop,
            right = session.current.cropRight,
            bottom = session.current.cropBottom,
        )

    val predictedOutputDimensions: Pair<Int, Int>?
        get() = sourceMetadata?.let { meta ->
            EditTransformMath.computeFinalOutputSize(
                orientedWidth = meta.orientedWidthPx,
                orientedHeight = meta.orientedHeightPx,
                transform = session.current,
            )
        }
}

class EditViewModel(
    private val metadataReader: MediaMetadataReader,
    private val editEngine: ImageEditEngine,
    private val resizeEngine: ImageResizeEngine,
    private val mediaOutputWriter: MediaOutputWriter,
    private val historyRepository: HistoryRepository,
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        EditUiState(supportsDirectGallerySave = mediaOutputWriter.supportsDirectMediaStoreSave()),
    )
    val uiState: StateFlow<EditUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<EditEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<EditEffect> = _effects.asSharedFlow()

    private var basePreviewBitmap: Bitmap? = null
    private var lastTransformedPreviewBitmap: Bitmap? = null
    private var activeJob: Job? = null
    private var lastRecordedJobId: String? = null

    init {
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            _uiState.update { it.copy(kbUnitStandard = prefs.kbUnitStandard, quality = prefs.defaultQuality) }
        }
    }

    fun onImagePicked(uriString: String) {
        if (activeJob?.isActive == true) return
        cleanupResultOutput()
        recyclePreviews()

        _uiState.update {
            it.copy(
                phase = EditPhase.LoadingMetadata,
                sourceMetadata = null,
                transformedPreview = null,
                previewOriginal = null,
                previewOutput = null,
                session = EditSessionState(),
            )
        }

        viewModelScope.launch {
            when (val res = metadataReader.read(uriString)) {
                is AppResult.Error -> _uiState.update { it.copy(phase = EditPhase.Error(mapMediaError(res.error))) }
                is AppResult.Success -> {
                    val meta = res.value
                    val preview = resizeEngine.decodeSinglePreview(uriString, maxEdgePx = 1_024)
                    basePreviewBitmap = preview
                    _uiState.update {
                        it.copy(
                            phase = EditPhase.Configuring,
                            sourceMetadata = meta,
                            outputFormat = meta.detectedFormat ?: it.outputFormat,
                            session = EditSessionState(),
                            transformedPreview = preview?.asImageBitmap(),
                        )
                    }
                }
            }
        }
    }

    fun onRotateRight() = updateSession { it.rotate90Cw() }
    fun onRotateLeft() = updateSession { it.rotate90Ccw() }
    fun onFlipHorizontal() = updateSession { it.toggleFlipHorizontal() }
    fun onFlipVertical() = updateSession { it.toggleFlipVertical() }
    fun onUndo() = updateSession { it.undo() }
    fun onReset() = updateSession { it.reset() }

    fun onSelectAspectRatio(ratio: CropAspectRatio) {
        val meta = _uiState.value.sourceMetadata ?: return
        updateSession { it.applyAspectRatio(ratio, meta.orientedWidthPx, meta.orientedHeightPx) }
    }

    fun onCropDragStarted() {
        _uiState.update { state ->
            val pushed = state.session.copy(
                undoStack = (state.session.undoStack + (state.session.current to state.session.aspectRatio)).takeLast(25),
            )
            state.copy(session = pushed)
        }
    }

    fun onCropRectChanged(rect: NormalizedRect) {
        // Update smoothly during drag without flooding undo stack on every pixel move.
        val clamped = rect.clamped()
        _uiState.update { state ->
            state.copy(
                session = state.session.copy(
                    current = state.session.current.copy(
                        cropLeft = clamped.left,
                        cropTop = clamped.top,
                        cropRight = clamped.right,
                        cropBottom = clamped.bottom,
                    ),
                    aspectRatio = CropAspectRatio.FREE,
                ),
            )
        }
    }

    fun onFormatChanged(format: ImageFormat) = _uiState.update { it.copy(outputFormat = format) }
    fun onQualityChanged(quality: Int) = _uiState.update { it.copy(quality = quality.coerceIn(10, 100)) }

    private fun updateSession(transform: (EditSessionState) -> EditSessionState) {
        val prev = _uiState.value.session
        val next = transform(prev)
        if (next == prev) return

        val orientationChanged = prev.current.rotationQuarterTurns != next.current.rotationQuarterTurns ||
            prev.current.flipHorizontal != next.current.flipHorizontal ||
            prev.current.flipVertical != next.current.flipVertical

        _uiState.update { it.copy(session = next) }

        if (orientationChanged) {
            rebuildTransformedPreview(next)
        }
    }

    private fun rebuildTransformedPreview(session: EditSessionState) {
        val base = basePreviewBitmap ?: return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.Default) {
                val turns = EditTransformMath.normalizeQuarterTurns(session.current.rotationQuarterTurns)
                if (turns == 0 && !session.current.flipHorizontal && !session.current.flipVertical) {
                    return@withContext base
                }
                val matrix = Matrix().apply {
                    if (session.current.flipHorizontal || session.current.flipVertical) {
                        postScale(
                            if (session.current.flipHorizontal) -1f else 1f,
                            if (session.current.flipVertical) -1f else 1f,
                        )
                    }
                    if (turns != 0) {
                        postRotate((turns * 90).toFloat())
                    }
                }
                Bitmap.createBitmap(base, 0, 0, base.width, base.height, matrix, true)
            }
            val oldTransformed = lastTransformedPreviewBitmap
            lastTransformedPreviewBitmap = if (updated !== base) updated else null
            _uiState.update { it.copy(transformedPreview = updated.asImageBitmap()) }
            if (oldTransformed != null && oldTransformed !== base && oldTransformed !== updated) {
                oldTransformed.recycle()
            }
        }
    }

    fun onApplyEdits() {
        val state = _uiState.value
        val meta = state.sourceMetadata ?: return
        if (activeJob?.isActive == true) return

        val request = EditRequest(
            sourceMetadata = meta,
            transform = state.session.current,
            outputFormat = state.outputFormat,
            quality = state.quality,
        )

        activeJob = viewModelScope.launch {
            _uiState.update { it.copy(phase = EditPhase.Processing(EditStage.PREPARING)) }
            try {
                when (
                    val res = editEngine.executeEdit(request) { stage ->
                        _uiState.update { current ->
                            if (current.phase is EditPhase.Processing) {
                                current.copy(phase = EditPhase.Processing(stage))
                            } else {
                                current
                            }
                        }
                    }
                ) {
                    is AppResult.Error -> _uiState.update { it.copy(phase = EditPhase.Error(mapProcessingError(res.error))) }
                    is AppResult.Success -> {
                        val output = res.value
                        val previewPair = resizeEngine.decodePreviewPair(meta.uriString, output.tempFile)
                        recordVerifiedHistoryOnce(output)
                        _uiState.update {
                            it.copy(
                                phase = EditPhase.VerifiedResult(output = output),
                                previewOriginal = previewPair.original?.asImageBitmap(),
                                previewOutput = previewPair.output?.asImageBitmap(),
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                _uiState.update { it.copy(phase = EditPhase.Configuring) }
                _effects.tryEmit(EditEffect.ShowMessage(EditToastKey.CANCELLED))
            } finally {
                activeJob = null
            }
        }
    }

    fun onCancelProcessing() {
        val job = activeJob ?: return
        if (!job.isActive) return
        _uiState.update { it.copy(phase = EditPhase.Cancelling) }
        job.cancel()
    }

    fun onEditAgain() {
        cleanupResultOutput()
        _uiState.update {
            it.copy(phase = EditPhase.Configuring, previewOriginal = null, previewOutput = null)
        }
    }

    fun onSavePrimaryClicked() {
        val resState = _uiState.value.phase as? EditPhase.VerifiedResult ?: return
        if (_uiState.value.supportsDirectGallerySave) {
            saveToMediaStore(resState)
        } else {
            _effects.tryEmit(
                EditEffect.LaunchSafSave(
                    suggestedName = resState.output.displayName,
                    mimeType = resState.output.outputSpec.expectedFormat.mimeType,
                ),
            )
        }
    }

    fun onSaveAsClicked() {
        val resState = _uiState.value.phase as? EditPhase.VerifiedResult ?: return
        _effects.tryEmit(
            EditEffect.LaunchSafSave(
                suggestedName = resState.output.displayName,
                mimeType = resState.output.outputSpec.expectedFormat.mimeType,
            ),
        )
    }

    fun onSafDocumentChosen(uriString: String) {
        val resState = _uiState.value.phase as? EditPhase.VerifiedResult ?: return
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
                        _effects.tryEmit(EditEffect.ShowMessage(EditToastKey.SAVED_VIA_SAF))
                        current.copy(isSavingOrSharing = false, phase = resState.copy(isSaved = true))
                    }
                    is AppResult.Error -> {
                        _effects.tryEmit(EditEffect.ShowMessage(EditToastKey.SAVE_FAILED))
                        current.copy(isSavingOrSharing = false)
                    }
                }
            }
        }
    }

    fun onShareClicked() {
        val resState = _uiState.value.phase as? EditPhase.VerifiedResult ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingOrSharing = true) }
            val res = mediaOutputWriter.createShareIntent(
                sourceTempFile = resState.output.tempFile,
                displayName = resState.output.displayName,
                spec = resState.output.outputSpec,
            )
            _uiState.update { it.copy(isSavingOrSharing = false) }
            when (res) {
                is AppResult.Success -> _effects.tryEmit(EditEffect.LaunchShareSheet(res.value))
                is AppResult.Error -> _effects.tryEmit(EditEffect.ShowMessage(EditToastKey.SHARE_FAILED))
            }
        }
    }

    fun onNavigateBackRequested() {
        val phase = _uiState.value.phase
        when {
            phase is EditPhase.Processing || phase is EditPhase.Cancelling -> onCancelProcessing()
            phase is EditPhase.VerifiedResult && !phase.isSaved -> _uiState.update { it.copy(showDiscardDialog = true) }
            phase is EditPhase.Configuring && _uiState.value.session.hasChanges -> _uiState.update { it.copy(showDiscardDialog = true) }
            else -> _effects.tryEmit(EditEffect.NavigateBack)
        }
    }

    fun onDismissDiscardDialog() = _uiState.update { it.copy(showDiscardDialog = false) }

    fun onConfirmDiscard() {
        cleanupResultOutput()
        _uiState.update { it.copy(showDiscardDialog = false) }
        _effects.tryEmit(EditEffect.NavigateBack)
    }

    private fun saveToMediaStore(resState: EditPhase.VerifiedResult) {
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
                        _effects.tryEmit(EditEffect.ShowMessage(EditToastKey.SAVED_TO_GALLERY))
                        current.copy(isSavingOrSharing = false, phase = resState.copy(isSaved = true))
                    }
                    is AppResult.Error -> {
                        _effects.tryEmit(EditEffect.ShowMessage(EditToastKey.SAVE_FAILED))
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
                    operationTypeKey = OperationType.EDIT.storageKey,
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
        val tempDirName = (_uiState.value.phase as? EditPhase.VerifiedResult)?.output?.tempDirName
        if (tempDirName != null) {
            viewModelScope.launch { editEngine.cleanupJob(tempDirName) }
        }
    }

    private fun recyclePreviews() {
        lastTransformedPreviewBitmap?.let { if (!it.isRecycled) it.recycle() }
        lastTransformedPreviewBitmap = null
        basePreviewBitmap?.let { if (!it.isRecycled) it.recycle() }
        basePreviewBitmap = null
    }

    private fun mapMediaError(error: MediaError): EditErrorKey =
        when (error) {
            is MediaError.PermissionRevoked -> EditErrorKey.PERMISSION_REVOKED
            is MediaError.UnsupportedFormat -> EditErrorKey.UNSUPPORTED_FORMAT
            is MediaError.CorruptedFile -> EditErrorKey.CORRUPTED_FILE
            is MediaError.EmptyFile -> EditErrorKey.EMPTY_FILE
            is MediaError.InsufficientStorage -> EditErrorKey.INSUFFICIENT_STORAGE
            is MediaError.Cancelled, is MediaError.IoFailure -> EditErrorKey.GENERIC
        }

    private fun mapProcessingError(error: ProcessingError): EditErrorKey =
        when (error) {
            is ProcessingError.OutOfMemory -> EditErrorKey.OUT_OF_MEMORY
            is ProcessingError.InsufficientStorage -> EditErrorKey.INSUFFICIENT_STORAGE
            is ProcessingError.VerificationFailed -> EditErrorKey.VERIFICATION_FAILED
            is ProcessingError.InvalidDimensions,
            is ProcessingError.ExceedsPixelLimit,
            is ProcessingError.Cancelled,
            is ProcessingError.EncodeFailed,
            -> EditErrorKey.GENERIC
        }

    override fun onCleared() {
        val tempDirName = (_uiState.value.phase as? EditPhase.VerifiedResult)?.output?.tempDirName
        if (tempDirName != null) {
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                editEngine.cleanupJob(tempDirName)
            }
        }
        recyclePreviews()
        super.onCleared()
    }
}
