package com.shubham.photoresizer.core.image.compress

import android.graphics.Bitmap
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
import com.shubham.photoresizer.core.data.recovery.ActiveJobCheckpoint
import com.shubham.photoresizer.core.data.recovery.ActiveJobCheckpointStore
import com.shubham.photoresizer.core.data.storage.TempFileManager
import com.shubham.photoresizer.core.image.geometry.ResizeGeometryCalculator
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

sealed interface CompressionMode {
    data class TargetSize(
        val targetBytes: Long,
        val minQuality: Int = CompressionPlanConfig.DEFAULT_MIN_QUALITY,
        val maxQuality: Int = CompressionPlanConfig.DEFAULT_MAX_QUALITY,
        val allowDimensionReduction: Boolean = false,
        val minWidthPx: Int = CompressionPlanConfig.DEFAULT_MIN_WIDTH_PX,
        val minHeightPx: Int = CompressionPlanConfig.DEFAULT_MIN_HEIGHT_PX,
    ) : CompressionMode

    data class Quality(
        val quality: Int,
    ) : CompressionMode
}

data class CompressionRequest(
    val sourceMetadata: ImageMetadata,
    val outputFormat: ImageFormat,
    val mode: CompressionMode,
    val jpegBackgroundColorArgb: Int = ResizeConfig.WHITE_ARGB,
    val outputSuffix: String = "compressed",
)

enum class CompressionStage {
    PREPARING,
    DECODING,
    SEARCHING,
    VERIFYING,
}

data class CompressionProgress(
    val stage: CompressionStage,
    val attemptIndex: Int = 0,
    val lastMeasuredBytes: Long? = null,
    val lastQuality: Int? = null,
)

data class CompressionResult(
    val output: ProcessedOutput,
    val outcome: CompressionOutcomeType,
    val targetBytes: Long?,
    val qualityUsed: Int,
    val attemptsUsed: Int,
    val dimensionsReduced: Boolean,
    val notReachedReason: TargetNotReachedReason? = null,
)

/**
 * Production compression engine combining:
 * - crash-recovery checkpointing
 * - disk-space pre-check
 * - safe memory-bounded decode + single-pass EXIF normalization
 * - JPEG alpha flattening
 * - measured-byte TargetSizeCompressionPlanner with immediate obsolete-candidate deletion
 * - mandatory 6-point OutputVerifier gate before returning any result
 */
class ImageCompressionEngine(
    private val safeBitmapDecoder: SafeBitmapDecoder,
    private val tempFileManager: TempFileManager,
    private val checkpointStore: ActiveJobCheckpointStore,
    private val storageSpaceChecker: StorageSpaceChecker,
    private val outputVerifier: OutputVerifier<ImageOutputSpec>,
    private val dispatchers: AppDispatchers,
    private val logger: AppLogger,
    private val planner: TargetSizeCompressionPlanner = TargetSizeCompressionPlanner(),
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    suspend fun executeCompression(
        request: CompressionRequest,
        onProgress: (CompressionProgress) -> Unit = {},
    ): AppResult<CompressionResult, ProcessingError> = withContext(dispatchers.io) {
        val jobId = "compress_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val tempDirName = jobId
        var tempDir: File? = null
        var baseBitmap: Bitmap? = null
        var cachedScaledBitmap: Bitmap? = null
        var cachedScaledDims: Pair<Int, Int>? = null
        var succeeded = false

        try {
            onProgress(CompressionProgress(CompressionStage.PREPARING))
            coroutineContext.ensureActive()

            val estimatedBytes = request.sourceMetadata.byteSize.coerceAtLeast(512L * 1024L) * 2L
            val spaceCheck = storageSpaceChecker.ensureAvailable(tempFileManager.processingRoot, estimatedBytes)
            if (spaceCheck is AppResult.Error) {
                return@withContext AppResult.Error(ProcessingError.InsufficientStorage(spaceCheck.error.cause))
            }

            tempDir = tempFileManager.createJobDir(tempDirName)
            checkpointStore.save(
                ActiveJobCheckpoint(
                    jobId = jobId,
                    operationTypeKey = OperationType.COMPRESS.storageKey,
                    startedAtEpochMs = clockMs(),
                    tempDirName = tempDirName,
                    inputLabel = request.sourceMetadata.displayName,
                ),
            )

            onProgress(CompressionProgress(CompressionStage.DECODING))
            coroutineContext.ensureActive()

            val decoded = when (val res = safeBitmapDecoder.decodeForProcessing(request.sourceMetadata.uriString)) {
                is AppResult.Success -> res.value
                is AppResult.Error -> return@withContext res
            }

            // Flatten transparency once upfront when target is JPEG.
            baseBitmap = if (request.outputFormat == ImageFormat.JPEG && decoded.bitmap.hasAlpha()) {
                val flattened = flattenAlpha(decoded.bitmap, request.jpegBackgroundColorArgb)
                decoded.bitmap.recycle()
                flattened
            } else {
                decoded.bitmap
            }

            val sourceW = baseBitmap.width
            val sourceH = baseBitmap.height
            val compressFormat = BitmapFormatCompat.toCompressFormat(request.outputFormat)
            val createdDir = tempDir

            suspend fun bitmapForDimensions(targetW: Int, targetH: Int): Bitmap {
                if (targetW == sourceW && targetH == sourceH) {
                    return checkNotNull(baseBitmap)
                }
                if (cachedScaledDims == (targetW to targetH) && cachedScaledBitmap != null) {
                    return checkNotNull(cachedScaledBitmap)
                }
                cachedScaledBitmap?.recycle()
                cachedScaledBitmap = null
                val scaled = scaleWithStepDown(checkNotNull(baseBitmap), targetW, targetH)
                cachedScaledBitmap = scaled
                cachedScaledDims = targetW to targetH
                return scaled
            }

            val winningFile: File
            val winningSpec: ImageOutputSpec
            val outcome: CompressionOutcomeType
            val targetBytes: Long?
            val qualityUsed: Int
            val attemptsUsed: Int
            val dimensionsReduced: Boolean
            val notReachedReason: TargetNotReachedReason?

            when (val mode = request.mode) {
                is CompressionMode.Quality -> {
                    onProgress(CompressionProgress(CompressionStage.SEARCHING, attemptIndex = 1, lastQuality = mode.quality))
                    coroutineContext.ensureActive()
                    val q = if (request.outputFormat.supportsLossyQuality) mode.quality.coerceIn(1, 100) else 100
                    val fileName = OutputFileNameBuilder.buildFileName(
                        baseName = request.sourceMetadata.displayName,
                        suffix = "${request.outputSuffix}_q$q",
                        format = request.outputFormat,
                    )
                    val outFile = File(createdDir, fileName)
                    encodeBitmapToFile(checkNotNull(baseBitmap), outFile, compressFormat, q)
                    winningFile = outFile
                    winningSpec = ImageOutputSpec(
                        expectedFormat = request.outputFormat,
                        expectedWidthPx = sourceW,
                        expectedHeightPx = sourceH,
                    )
                    outcome = CompressionOutcomeType.ACHIEVED
                    targetBytes = null
                    qualityUsed = q
                    attemptsUsed = 1
                    dimensionsReduced = false
                    notReachedReason = null
                }

                is CompressionMode.TargetSize -> {
                    targetBytes = mode.targetBytes
                    val planResult = planner.plan(
                        config = CompressionPlanConfig(
                            targetBytes = mode.targetBytes,
                            sourceWidthPx = sourceW,
                            sourceHeightPx = sourceH,
                            supportsLossyQuality = request.outputFormat.supportsLossyQuality,
                            minQuality = mode.minQuality,
                            maxQuality = mode.maxQuality,
                            allowDimensionReduction = mode.allowDimensionReduction,
                            minWidthPx = mode.minWidthPx.coerceAtMost(sourceW),
                            minHeightPx = mode.minHeightPx.coerceAtMost(sourceH),
                        ),
                        encodeAttempt = { q, w, h, scaleFactor, attemptIndex ->
                            val candidateFile = File(
                                createdDir,
                                "cand_${attemptIndex}_q${q}.${request.outputFormat.extension}",
                            )
                            val bmp = bitmapForDimensions(w, h)
                            encodeBitmapToFile(bmp, candidateFile, compressFormat, q)
                            val measuredBytes = candidateFile.length()
                            onProgress(
                                CompressionProgress(
                                    stage = CompressionStage.SEARCHING,
                                    attemptIndex = attemptIndex,
                                    lastMeasuredBytes = measuredBytes,
                                    lastQuality = q,
                                ),
                            )
                            EncodedCandidate(
                                token = candidateFile,
                                bytes = measuredBytes,
                                quality = q,
                                widthPx = w,
                                heightPx = h,
                                scaleFactor = scaleFactor,
                            )
                        },
                        onDiscardCandidate = { obsoleteFile ->
                            if (obsoleteFile.exists()) {
                                obsoleteFile.delete()
                            }
                        },
                    )

                    val finalName = OutputFileNameBuilder.buildFileName(
                        baseName = request.sourceMetadata.displayName,
                        suffix = "${request.outputSuffix}_${planResult.winner.widthPx}x${planResult.winner.heightPx}",
                        format = request.outputFormat,
                    )
                    val renamed = File(createdDir, finalName)
                    if (!planResult.winner.token.renameTo(renamed)) {
                        planResult.winner.token.copyTo(renamed, overwrite = true)
                        planResult.winner.token.delete()
                    }
                    winningFile = renamed
                    winningSpec = ImageOutputSpec(
                        expectedFormat = request.outputFormat,
                        expectedWidthPx = planResult.winner.widthPx,
                        expectedHeightPx = planResult.winner.heightPx,
                        maxBytes = mode.targetBytes,
                    )
                    outcome = planResult.outcome
                    qualityUsed = planResult.winner.quality
                    attemptsUsed = planResult.attemptsUsed
                    dimensionsReduced = planResult.dimensionsReduced
                    notReachedReason = planResult.notReachedReason
                }
            }

            // Release all bitmaps before running verification decode.
            cachedScaledBitmap?.recycle()
            cachedScaledBitmap = null
            baseBitmap.recycle()
            baseBitmap = null

            onProgress(CompressionProgress(CompressionStage.VERIFYING))
            coroutineContext.ensureActive()

            val receipt = when (val verifyResult = outputVerifier.verify(winningFile.absolutePath, winningSpec)) {
                is AppResult.Success -> verifyResult.value
                is AppResult.Error -> return@withContext verifyResult
            }

            // Trust verified file bytes as single source of truth for outcome check.
            val finalOutcome = when {
                targetBytes == null -> outcome
                outcome == CompressionOutcomeType.ALREADY_UNDER_TARGET && receipt.actualBytes <= targetBytes -> outcome
                receipt.actualBytes <= targetBytes -> CompressionOutcomeType.ACHIEVED
                else -> CompressionOutcomeType.TARGET_NOT_REACHED
            }

            succeeded = true
            AppResult.Success(
                CompressionResult(
                    output = ProcessedOutput(
                        jobId = jobId,
                        tempFile = winningFile,
                        tempDirName = tempDirName,
                        displayName = winningFile.name,
                        outputSpec = winningSpec,
                        receipt = receipt,
                        originalMetadata = request.sourceMetadata,
                    ),
                    outcome = finalOutcome,
                    targetBytes = targetBytes,
                    qualityUsed = qualityUsed,
                    attemptsUsed = attemptsUsed,
                    dimensionsReduced = dimensionsReduced,
                    notReachedReason = if (finalOutcome == CompressionOutcomeType.TARGET_NOT_REACHED) {
                        notReachedReason ?: TargetNotReachedReason.QUALITY_FLOOR_REACHED
                    } else {
                        null
                    },
                ),
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (oom: OutOfMemoryError) {
            logger.error(TAG, "OutOfMemoryError during compression", oom)
            AppResult.Error(ProcessingError.OutOfMemory(oom))
        } catch (ex: Throwable) {
            logger.warn(TAG, "Compression execution failed", ex)
            AppResult.Error(ProcessingError.EncodeFailed(ex))
        } finally {
            cachedScaledBitmap?.recycle()
            baseBitmap?.recycle()
            withContext(NonCancellable) {
                checkpointStore.clear()
                if (!succeeded && tempDir != null) {
                    tempFileManager.deleteJobDir(tempDirName)
                }
            }
        }
    }

    suspend fun cleanupJob(tempDirName: String) {
        withContext(NonCancellable) {
            tempFileManager.deleteJobDir(tempDirName)
        }
    }

    private fun encodeBitmapToFile(
        bitmap: Bitmap,
        target: File,
        format: Bitmap.CompressFormat,
        quality: Int,
    ) {
        FileOutputStream(target).use { stream ->
            val ok = bitmap.compress(format, quality, stream)
            if (!ok) {
                throw IllegalStateException("Bitmap.compress returned false")
            }
            stream.flush()
            stream.fd.sync()
        }
    }

    private fun flattenAlpha(source: Bitmap, backgroundColorArgb: Int): Bitmap {
        val flattened = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(flattened)
        canvas.drawColor(backgroundColorArgb)
        canvas.drawBitmap(source, 0f, 0f, null)
        return flattened
    }

    private suspend fun scaleWithStepDown(source: Bitmap, dstW: Int, dstH: Int): Bitmap {
        val steps = ResizeGeometryCalculator.computeStepDownDimensions(
            srcWidth = source.width,
            srcHeight = source.height,
            dstWidth = dstW,
            dstHeight = dstH,
        )
        var current = source
        try {
            for (i in 0 until steps.size) {
                coroutineContext.ensureActive()
                val (w, h) = steps[i]
                val next = if (i == steps.lastIndex) {
                    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(out)
                    canvas.drawColor(Color.TRANSPARENT)
                    canvas.drawBitmap(
                        current,
                        Rect(0, 0, current.width, current.height),
                        Rect(0, 0, w, h),
                        Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG),
                    )
                    out
                } else {
                    Bitmap.createScaledBitmap(current, w, h, true)
                }
                if (current !== source) {
                    current.recycle()
                }
                current = next
            }
            return current
        } catch (ex: Throwable) {
            if (current !== source) {
                current.recycle()
            }
            throw ex
        }
    }

    private companion object {
        const val TAG = "ImageCompressionEngine"
    }
}
