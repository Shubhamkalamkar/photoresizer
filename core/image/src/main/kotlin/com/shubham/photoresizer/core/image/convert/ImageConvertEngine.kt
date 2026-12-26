package com.shubham.photoresizer.core.image.convert

import android.graphics.Bitmap
import android.graphics.Canvas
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

data class ConvertRequest(
    val sourceMetadata: ImageMetadata,
    val targetFormat: ImageFormat,
    val quality: Int = 90,
    val losslessWebp: Boolean = false,
    val jpegBackgroundColorArgb: Int = ResizeConfig.WHITE_ARGB,
)

enum class ConvertStage {
    PREPARING,
    DECODING,
    CONVERTING,
    VERIFYING,
}

class ImageConvertEngine(
    private val safeBitmapDecoder: SafeBitmapDecoder,
    private val tempFileManager: TempFileManager,
    private val checkpointStore: ActiveJobCheckpointStore,
    private val storageSpaceChecker: StorageSpaceChecker,
    private val outputVerifier: OutputVerifier<ImageOutputSpec>,
    private val dispatchers: AppDispatchers,
    private val logger: AppLogger,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    suspend fun executeConvert(
        request: ConvertRequest,
        onStageChanged: (ConvertStage) -> Unit = {},
    ): AppResult<ProcessedOutput, ProcessingError> = withContext(dispatchers.io) {
        val jobId = "convert_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        var tempDir: File? = null
        var workingBitmap: Bitmap? = null
        var succeeded = false

        try {
            onStageChanged(ConvertStage.PREPARING)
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
                    operationTypeKey = OperationType.CONVERT.storageKey,
                    startedAtEpochMs = clockMs(),
                    tempDirName = jobId,
                    inputLabel = request.sourceMetadata.displayName,
                ),
            )

            onStageChanged(ConvertStage.DECODING)
            coroutineContext.ensureActive()

            val decoded = when (val res = safeBitmapDecoder.decodeForProcessing(request.sourceMetadata.uriString)) {
                is AppResult.Success -> res.value
                is AppResult.Error -> return@withContext res
            }
            workingBitmap = decoded.bitmap

            onStageChanged(ConvertStage.CONVERTING)
            coroutineContext.ensureActive()

            if (request.targetFormat == ImageFormat.JPEG && workingBitmap.hasAlpha()) {
                val flattened = Bitmap.createBitmap(workingBitmap.width, workingBitmap.height, Bitmap.Config.ARGB_8888)
                Canvas(flattened).apply {
                    drawColor(request.jpegBackgroundColorArgb)
                    drawBitmap(workingBitmap, 0f, 0f, null)
                }
                workingBitmap.recycle()
                workingBitmap = flattened
            }

            val finalWidth = workingBitmap.width
            val finalHeight = workingBitmap.height
            val fileName = OutputFileNameBuilder.buildFileName(
                baseName = request.sourceMetadata.displayName,
                suffix = "converted",
                format = request.targetFormat,
            )
            val outputFile = File(tempDir, fileName)
            val compressFormat = BitmapFormatCompat.toCompressFormat(
                format = request.targetFormat,
                losslessWebp = request.losslessWebp,
            )
            val effectiveQuality = if (request.targetFormat.supportsLossyQuality && !request.losslessWebp) {
                request.quality.coerceIn(1, 100)
            } else {
                100
            }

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

            onStageChanged(ConvertStage.VERIFYING)
            coroutineContext.ensureActive()

            val spec = ImageOutputSpec(
                expectedFormat = request.targetFormat,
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
            logger.error(TAG, "OutOfMemoryError during format conversion", oom)
            AppResult.Error(ProcessingError.OutOfMemory(oom))
        } catch (ex: Throwable) {
            logger.warn(TAG, "Format conversion failed", ex)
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
        const val TAG = "ImageConvertEngine"
    }
}
