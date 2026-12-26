package com.shubham.photoresizer.core.image.edit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.logging.AppLogger
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.model.OperationType
import com.shubham.photoresizer.core.common.model.OutputVerifier
import com.shubham.photoresizer.core.common.result.AppResult
import com.shubham.photoresizer.core.common.result.ProcessingError
import com.shubham.photoresizer.core.data.recovery.ActiveJobCheckpoint
import com.shubham.photoresizer.core.data.recovery.ActiveJobCheckpointStore
import com.shubham.photoresizer.core.data.storage.TempFileManager
import com.shubham.photoresizer.core.image.model.EditTransform
import com.shubham.photoresizer.core.image.model.ProcessedOutput
import com.shubham.photoresizer.core.image.model.ResizeConfig
import com.shubham.photoresizer.core.media.decode.SafeBitmapDecoder
import com.shubham.photoresizer.core.media.encode.BitmapFormatCompat
import com.shubham.photoresizer.core.media.model.ImageMetadata
import com.shubham.photoresizer.core.media.model.ImageOutputSpec
import com.shubham.photoresizer.core.media.model.OutputFileNameBuilder
import com.shubham.photoresizer.core.media.storage.StorageSpaceChecker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.coroutineContext

data class EditRequest(
    val sourceMetadata: ImageMetadata,
    val transform: EditTransform,
    val outputFormat: ImageFormat,
    val quality: Int = 90,
    val jpegBackgroundColorArgb: Int = ResizeConfig.WHITE_ARGB,
)

enum class EditStage {
    PREPARING,
    DECODING,
    APPLYING_EDITS,
    ENCODING,
    VERIFYING,
}

/**
 * Applies non-destructive crop, 90-degree rotation, and horizontal/vertical flip
 * on top of an EXIF-normalized bitmap (zero double-rotation).
 */
class ImageEditEngine(
    private val safeBitmapDecoder: SafeBitmapDecoder,
    private val tempFileManager: TempFileManager,
    private val checkpointStore: ActiveJobCheckpointStore,
    private val storageSpaceChecker: StorageSpaceChecker,
    private val outputVerifier: OutputVerifier<ImageOutputSpec>,
    private val dispatchers: AppDispatchers,
    private val logger: AppLogger,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    suspend fun executeEdit(
        request: EditRequest,
        onStageChanged: (EditStage) -> Unit = {},
    ): AppResult<ProcessedOutput, ProcessingError> = withContext(dispatchers.io) {
        val jobId = "edit_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        var tempDir: File? = null
        var workingBitmap: Bitmap? = null
        var succeeded = false

        try {
            onStageChanged(EditStage.PREPARING)
            coroutineContext.ensureActive()

            val estimatedBytes = request.sourceMetadata.byteSize.coerceAtLeast(512L * 1024L) * 2L
            val spaceCheck = storageSpaceChecker.ensureAvailable(tempFileManager.processingRoot, estimatedBytes)
            if (spaceCheck is AppResult.Error) {
                return@withContext AppResult.Error(ProcessingError.InsufficientStorage(spaceCheck.error.cause))
            }

            tempDir = tempFileManager.createJobDir(jobId)
            checkpointStore.save(
                ActiveJobCheckpoint(
                    jobId = jobId,
                    operationTypeKey = OperationType.EDIT.storageKey,
                    startedAtEpochMs = clockMs(),
                    tempDirName = jobId,
                    inputLabel = request.sourceMetadata.displayName,
                ),
            )

            onStageChanged(EditStage.DECODING)
            coroutineContext.ensureActive()

            // EXIF orientation is applied ONCE inside SafeBitmapDecoder.
            val decoded = when (val res = safeBitmapDecoder.decodeForProcessing(request.sourceMetadata.uriString)) {
                is AppResult.Success -> res.value
                is AppResult.Error -> return@withContext res
            }
            workingBitmap = decoded.bitmap

            onStageChanged(EditStage.APPLYING_EDITS)
            coroutineContext.ensureActive()

            val transform = request.transform
            val normalizedTurns = EditTransformMath.normalizeQuarterTurns(transform.rotationQuarterTurns)

            // 1) Apply user rotation & flip first (matches the preview canvas exactly).
            if (normalizedTurns != 0 || transform.flipHorizontal || transform.flipVertical) {
                val matrix = Matrix().apply {
                    if (transform.flipHorizontal || transform.flipVertical) {
                        postScale(
                            if (transform.flipHorizontal) -1f else 1f,
                            if (transform.flipVertical) -1f else 1f,
                        )
                    }
                    if (normalizedTurns != 0) {
                        postRotate((normalizedTurns * 90).toFloat())
                    }
                }
                val rotated = Bitmap.createBitmap(
                    workingBitmap,
                    0,
                    0,
                    workingBitmap.width,
                    workingBitmap.height,
                    matrix,
                    true,
                )
                if (rotated !== workingBitmap) {
                    workingBitmap.recycle()
                    workingBitmap = rotated
                }
            }

            coroutineContext.ensureActive()

            // 2) Apply normalized crop rectangle inside the rotated/flipped canvas.
            val cropRect = EditTransformMath.computeCropPixelRect(
                canvasWidth = workingBitmap.width,
                canvasHeight = workingBitmap.height,
                cropRect = NormalizedRect(
                    left = transform.cropLeft,
                    top = transform.cropTop,
                    right = transform.cropRight,
                    bottom = transform.cropBottom,
                ),
            )
            if (cropRect.left != 0 || cropRect.top != 0 ||
                cropRect.width != workingBitmap.width || cropRect.height != workingBitmap.height
            ) {
                val cropped = Bitmap.createBitmap(
                    workingBitmap,
                    cropRect.left,
                    cropRect.top,
                    cropRect.width,
                    cropRect.height,
                )
                if (cropped !== workingBitmap) {
                    workingBitmap.recycle()
                    workingBitmap = cropped
                }
            }

            // 3) Flatten transparency if outputting JPEG.
            if (request.outputFormat == ImageFormat.JPEG && workingBitmap.hasAlpha()) {
                val flattened = Bitmap.createBitmap(workingBitmap.width, workingBitmap.height, Bitmap.Config.ARGB_8888)
                Canvas(flattened).apply {
                    drawColor(request.jpegBackgroundColorArgb)
                    drawBitmap(workingBitmap, 0f, 0f, null)
                }
                workingBitmap.recycle()
                workingBitmap = flattened
            }

            onStageChanged(EditStage.ENCODING)
            coroutineContext.ensureActive()

            val finalWidth = workingBitmap.width
            val finalHeight = workingBitmap.height
            val fileName = OutputFileNameBuilder.buildFileName(
                baseName = request.sourceMetadata.displayName,
                suffix = "edited_${finalWidth}x$finalHeight",
                format = request.outputFormat,
            )
            val outputFile = File(tempDir, fileName)
            val compressFormat = BitmapFormatCompat.toCompressFormat(request.outputFormat)
            val effectiveQuality = if (request.outputFormat.supportsLossyQuality) request.quality.coerceIn(1, 100) else 100

            FileOutputStream(outputFile).use { stream ->
                val ok = workingBitmap.compress(compressFormat, effectiveQuality, stream)
                if (!ok) {
                    return@withContext AppResult.Error(ProcessingError.EncodeFailed())
                }
                stream.flush()
                stream.fd.sync()
            }

            workingBitmap.recycle()
            workingBitmap = null

            onStageChanged(EditStage.VERIFYING)
            coroutineContext.ensureActive()

            val spec = ImageOutputSpec(
                expectedFormat = request.outputFormat,
                expectedWidthPx = finalWidth,
                expectedHeightPx = finalHeight,
            )
            val receipt = when (val verifyRes = outputVerifier.verify(outputFile.absolutePath, spec)) {
                is AppResult.Success -> verifyRes.value
                is AppResult.Error -> return@withContext verifyRes
            }

            succeeded = true
            AppResult.Success(
                ProcessedOutput(
                    jobId = jobId,
                    tempFile = outputFile,
                    tempDirName = jobId,
                    displayName = fileName,
                    outputSpec = spec,
                    receipt = receipt,
                    originalMetadata = request.sourceMetadata,
                ),
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (oom: OutOfMemoryError) {
            logger.error(TAG, "OutOfMemoryError during edit", oom)
            AppResult.Error(ProcessingError.OutOfMemory(oom))
        } catch (ex: Throwable) {
            logger.warn(TAG, "Edit execution failed", ex)
            AppResult.Error(ProcessingError.EncodeFailed(ex))
        } finally {
            workingBitmap?.recycle()
            withContext(NonCancellable) {
                checkpointStore.clear()
                if (!succeeded && tempDir != null) {
                    tempFileManager.deleteJobDir(jobId)
                }
            }
        }
    }

    suspend fun cleanupJob(tempDirName: String) {
        withContext(NonCancellable) {
            tempFileManager.deleteJobDir(tempDirName)
        }
    }

    private companion object {
        const val TAG = "ImageEditEngine"
    }
}
