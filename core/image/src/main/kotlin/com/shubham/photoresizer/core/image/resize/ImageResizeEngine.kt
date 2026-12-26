package com.shubham.photoresizer.core.image.resize

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.logging.AppLogger
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.model.OperationType
import com.shubham.photoresizer.core.common.model.OutputVerifier
import com.shubham.photoresizer.core.common.result.AppResult
import com.shubham.photoresizer.core.common.result.ProcessingError
import com.shubham.photoresizer.core.common.validation.InputValidators
import com.shubham.photoresizer.core.data.recovery.ActiveJobCheckpoint
import com.shubham.photoresizer.core.data.recovery.ActiveJobCheckpointStore
import com.shubham.photoresizer.core.data.storage.TempFileManager
import com.shubham.photoresizer.core.image.geometry.ResizeGeometryCalculator
import com.shubham.photoresizer.core.image.model.FitMode
import com.shubham.photoresizer.core.image.model.ImageProcessingRequest
import com.shubham.photoresizer.core.image.model.ProcessedOutput
import com.shubham.photoresizer.core.image.model.ResamplingMode
import com.shubham.photoresizer.core.image.model.ResizeConfig
import com.shubham.photoresizer.core.media.decode.DecodeSamplingCalculator
import com.shubham.photoresizer.core.media.decode.SafeBitmapDecoder
import com.shubham.photoresizer.core.media.encode.BitmapFormatCompat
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

data class PreviewBitmapPair(
    val original: Bitmap?,
    val output: Bitmap?,
)

enum class ResizeStage {
    PREPARING,
    DECODING,
    RESIZING,
    ENCODING,
    VERIFYING,
}

/**
 * Production resize engine with:
 * - crash-recovery checkpointing (ActiveJobCheckpoint)
 * - disk-space pre-check (StatFs)
 * - safe bounded decode + single-pass EXIF normalization
 * - progressive step-down resampling + Contain/Cover/Stretch support + alpha flattening
 * - mandatory 6-point OutputVerifier gate before returning any result
 * - NonCancellable cleanup on failure or cooperative cancellation
 */
class ImageResizeEngine(
    private val safeBitmapDecoder: SafeBitmapDecoder,
    private val tempFileManager: TempFileManager,
    private val checkpointStore: ActiveJobCheckpointStore,
    private val storageSpaceChecker: StorageSpaceChecker,
    private val outputVerifier: OutputVerifier<ImageOutputSpec>,
    private val dispatchers: AppDispatchers,
    private val logger: AppLogger,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    suspend fun executeResize(
        request: ImageProcessingRequest,
        onStageChanged: (ResizeStage) -> Unit = {},
    ): AppResult<ProcessedOutput, ProcessingError> = withContext(dispatchers.io) {
        val config = request.resizeConfig
        val targetW = config.targetWidthPx
        val targetH = config.targetHeightPx
        val pixelCount = targetW.toLong() * targetH.toLong()

        if (targetW < InputValidators.MIN_DIMENSION_PX ||
            targetH < InputValidators.MIN_DIMENSION_PX ||
            targetW > InputValidators.MAX_DIMENSION_PX ||
            targetH > InputValidators.MAX_DIMENSION_PX
        ) {
            return@withContext AppResult.Error(ProcessingError.InvalidDimensions())
        }
        if (pixelCount > InputValidators.MAX_OUTPUT_PIXELS) {
            return@withContext AppResult.Error(ProcessingError.ExceedsPixelLimit(InputValidators.MAX_OUTPUT_PIXELS))
        }

        val jobId = "resize_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val tempDirName = jobId
        var tempDir: File? = null
        var workingBitmap: Bitmap? = null
        var succeeded = false

        try {
            onStageChanged(ResizeStage.PREPARING)
            coroutineContext.ensureActive()

            val estimatedBytes = (pixelCount * 2L).coerceAtLeast(256L * 1024L)
            val spaceResult = storageSpaceChecker.ensureAvailable(tempFileManager.processingRoot, estimatedBytes)
            if (spaceResult is AppResult.Error) {
                return@withContext AppResult.Error(ProcessingError.InsufficientStorage(spaceResult.error.cause))
            }

            tempDir = tempFileManager.createJobDir(tempDirName)
            checkpointStore.save(
                ActiveJobCheckpoint(
                    jobId = jobId,
                    operationTypeKey = OperationType.RESIZE.storageKey,
                    startedAtEpochMs = clockMs(),
                    tempDirName = tempDirName,
                    inputLabel = request.sourceMetadata.displayName,
                ),
            )

            onStageChanged(ResizeStage.DECODING)
            coroutineContext.ensureActive()

            val decoded = when (
                val result = safeBitmapDecoder.decodeForProcessing(
                    uriString = request.sourceMetadata.uriString,
                    requestedOutputWidth = targetW,
                    requestedOutputHeight = targetH,
                )
            ) {
                is AppResult.Success -> result.value
                is AppResult.Error -> return@withContext result
            }
            workingBitmap = decoded.bitmap

            onStageChanged(ResizeStage.RESIZING)
            coroutineContext.ensureActive()

            val resized = renderResizedBitmap(
                source = workingBitmap,
                config = config,
            )
            if (resized !== workingBitmap) {
                workingBitmap.recycle()
            }
            workingBitmap = resized

            onStageChanged(ResizeStage.ENCODING)
            coroutineContext.ensureActive()

            val fileName = OutputFileNameBuilder.buildFileName(
                baseName = request.sourceMetadata.displayName,
                suffix = "${request.outputSuffix}_${targetW}x$targetH",
                format = config.outputFormat,
            )
            val outputFile = File(tempDir, fileName)
            val compressFormat = BitmapFormatCompat.toCompressFormat(config.outputFormat)
            val quality = if (config.outputFormat.supportsLossyQuality) config.quality.coerceIn(1, 100) else 100

            FileOutputStream(outputFile).use { stream ->
                val ok = resized.compress(compressFormat, quality, stream)
                if (!ok) {
                    return@withContext AppResult.Error(ProcessingError.EncodeFailed())
                }
                stream.flush()
                stream.fd.sync()
            }

            // Release full-size output bitmap before running verification decode.
            workingBitmap.recycle()
            workingBitmap = null

            onStageChanged(ResizeStage.VERIFYING)
            coroutineContext.ensureActive()

            val spec = ImageOutputSpec(
                expectedFormat = config.outputFormat,
                expectedWidthPx = targetW,
                expectedHeightPx = targetH,
            )
            val receipt = when (val verifyResult = outputVerifier.verify(outputFile.absolutePath, spec)) {
                is AppResult.Success -> verifyResult.value
                is AppResult.Error -> return@withContext verifyResult
            }

            succeeded = true
            AppResult.Success(
                ProcessedOutput(
                    jobId = jobId,
                    tempFile = outputFile,
                    tempDirName = tempDirName,
                    displayName = fileName,
                    outputSpec = spec,
                    receipt = receipt,
                    originalMetadata = request.sourceMetadata,
                ),
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (oom: OutOfMemoryError) {
            logger.error(TAG, "OutOfMemoryError during resize", oom)
            AppResult.Error(ProcessingError.OutOfMemory(oom))
        } catch (ex: Throwable) {
            logger.warn(TAG, "Resize execution failed", ex)
            AppResult.Error(ProcessingError.EncodeFailed(ex))
        } finally {
            workingBitmap?.recycle()
            withContext(NonCancellable) {
                checkpointStore.clear()
                if (!succeeded && tempDir != null) {
                    tempFileManager.deleteJobDir(tempDirName)
                }
            }
        }
    }

    suspend fun decodeSinglePreview(
        originalUriString: String,
        maxEdgePx: Int = DEFAULT_PREVIEW_EDGE_PX,
    ): Bitmap? = withContext(dispatchers.io) {
        when (val res = safeBitmapDecoder.decodePreviewThumbnail(originalUriString, maxEdgePx)) {
            is AppResult.Success -> res.value.bitmap
            is AppResult.Error -> null
        }
    }

    suspend fun decodePreviewPair(
        originalUriString: String,
        outputFile: File,
        maxEdgePx: Int = DEFAULT_PREVIEW_EDGE_PX,
    ): PreviewBitmapPair = withContext(dispatchers.io) {
        val original = when (val res = safeBitmapDecoder.decodePreviewThumbnail(originalUriString, maxEdgePx)) {
            is AppResult.Success -> res.value.bitmap
            is AppResult.Error -> null
        }
        val output = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(outputFile.absolutePath, bounds)
            val sample = DecodeSamplingCalculator.calculatePreviewSampleSize(
                rawWidth = bounds.outWidth,
                rawHeight = bounds.outHeight,
                maxEdgePx = maxEdgePx,
            )
            BitmapFactory.decodeFile(
                outputFile.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        }.getOrNull()
        PreviewBitmapPair(original = original, output = output)
    }

    suspend fun cleanupJob(tempDirName: String) {
        withContext(NonCancellable) {
            tempFileManager.deleteJobDir(tempDirName)
        }
    }

    private suspend fun renderResizedBitmap(
        source: Bitmap,
        config: ResizeConfig,
    ): Bitmap {
        val dstW = config.targetWidthPx
        val dstH = config.targetHeightPx
        val needsOpaqueFill = config.outputFormat == ImageFormat.JPEG ||
            (config.fitMode == FitMode.CONTAIN && Color.alpha(config.paddingColorArgb) > 0)

        val srcRect = if (!config.keepAspectRatio || config.fitMode == FitMode.CONTAIN) {
            ResizeGeometryCalculator.computeCoverSourceRect(source.width, source.height, source.width, source.height)
        } else {
            ResizeGeometryCalculator.computeCoverSourceRect(source.width, source.height, dstW, dstH)
        }

        val dstRect = if (!config.keepAspectRatio || config.fitMode == FitMode.COVER) {
            ResizeGeometryCalculator.computeContainDestRect(dstW, dstH, dstW, dstH)
        } else {
            ResizeGeometryCalculator.computeContainDestRect(source.width, source.height, dstW, dstH)
        }

        val croppedOrSource = if (srcRect.left == 0 && srcRect.top == 0 &&
            srcRect.width == source.width && srcRect.height == source.height
        ) {
            source
        } else {
            Bitmap.createBitmap(source, srcRect.left, srcRect.top, srcRect.width, srcRect.height)
        }

        var current = croppedOrSource
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

        try {
            if (config.resamplingMode == ResamplingMode.HIGH_QUALITY &&
                current.width / 2 >= dstRect.width &&
                current.height / 2 >= dstRect.height
            ) {
                val steps = ResizeGeometryCalculator.computeStepDownDimensions(
                    srcWidth = current.width,
                    srcHeight = current.height,
                    dstWidth = dstRect.width,
                    dstHeight = dstRect.height,
                )
                // Execute all intermediate steps except the final canvas draw.
                for (i in 0 until (steps.size - 1)) {
                    coroutineContext.ensureActive()
                    val (stepW, stepH) = steps[i]
                    val next = Bitmap.createScaledBitmap(current, stepW, stepH, true)
                    if (next !== current && current !== source) {
                        current.recycle()
                    }
                    current = next
                }
            }

            coroutineContext.ensureActive()

            val target = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(target)
            if (needsOpaqueFill) {
                canvas.drawColor(config.paddingColorArgb)
            } else {
                canvas.drawColor(Color.TRANSPARENT)
            }
            canvas.drawBitmap(
                current,
                Rect(0, 0, current.width, current.height),
                Rect(dstRect.left, dstRect.top, dstRect.right, dstRect.bottom),
                paint,
            )
            return target
        } finally {
            if (current !== source) {
                current.recycle()
            }
        }
    }

    companion object {
        const val DEFAULT_PREVIEW_EDGE_PX = 1_280
        private const val TAG = "ImageResizeEngine"
    }
}
