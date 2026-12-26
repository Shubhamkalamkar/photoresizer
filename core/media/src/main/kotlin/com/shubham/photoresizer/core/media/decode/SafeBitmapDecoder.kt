package com.shubham.photoresizer.core.media.decode

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.logging.AppLogger
import com.shubham.photoresizer.core.common.result.AppResult
import com.shubham.photoresizer.core.common.result.ProcessingError
import com.shubham.photoresizer.core.media.exif.ExifOrientation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

data class DecodedBitmap(
    val bitmap: Bitmap,
    val sampleSizeUsed: Int,
    val appliedExif: ExifOrientation,
    val originalOrientedWidth: Int,
    val originalOrientedHeight: Int,
)

/**
 * Memory-safe Bitmap decoder with:
 * - bounds + EXIF probe prior to pixel allocation
 * - adaptive pixel budget (low-RAM aware)
 * - single-pass EXIF normalization with immediate recycling of superseded bitmaps
 * - safe OutOfMemoryError containment and cooperative coroutine cancellation
 */
class SafeBitmapDecoder(
    context: Context,
    private val memoryBudgetProvider: MemoryBudgetProvider,
    private val dispatchers: AppDispatchers,
    private val logger: AppLogger,
) {
    private val resolver = context.applicationContext.contentResolver

    suspend fun decodeForProcessing(
        uriString: String,
        requestedOutputWidth: Int? = null,
        requestedOutputHeight: Int? = null,
    ): AppResult<DecodedBitmap, ProcessingError> = withContext(dispatchers.io) {
        coroutineContext.ensureActive()
        decodeInternal(
            uriString = uriString,
            requestedWidth = requestedOutputWidth,
            requestedHeight = requestedOutputHeight,
            previewMaxEdgePx = null,
        )
    }

    suspend fun decodePreviewThumbnail(
        uriString: String,
        maxEdgePx: Int = DEFAULT_PREVIEW_MAX_EDGE_PX,
    ): AppResult<DecodedBitmap, ProcessingError> = withContext(dispatchers.io) {
        coroutineContext.ensureActive()
        decodeInternal(
            uriString = uriString,
            requestedWidth = null,
            requestedHeight = null,
            previewMaxEdgePx = maxEdgePx,
        )
    }

    private suspend fun decodeInternal(
        uriString: String,
        requestedWidth: Int?,
        requestedHeight: Int?,
        previewMaxEdgePx: Int?,
    ): AppResult<DecodedBitmap, ProcessingError> {
        var rawBitmap: Bitmap? = null
        try {
            val uri = Uri.parse(uriString)
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            } ?: return AppResult.Error(ProcessingError.InvalidDimensions())

            val rawW = boundsOpts.outWidth
            val rawH = boundsOpts.outHeight
            if (rawW <= 0 || rawH <= 0) {
                return AppResult.Error(ProcessingError.InvalidDimensions())
            }

            val exif = readExifOrientation(uri)
            val (orientedW, orientedH) = exif.orientedDimensions(rawW, rawH)
            val budgetPixels = memoryBudgetProvider.maxDecodedPixels()

            val targetRawW = if (exif.swapsDimensions) requestedHeight else requestedWidth
            val targetRawH = if (exif.swapsDimensions) requestedWidth else requestedHeight

            val sampleSize = if (previewMaxEdgePx != null) {
                DecodeSamplingCalculator.calculatePreviewSampleSize(
                    rawWidth = rawW,
                    rawHeight = rawH,
                    maxEdgePx = previewMaxEdgePx,
                    maxDecodedPixels = budgetPixels,
                )
            } else {
                DecodeSamplingCalculator.calculateInSampleSize(
                    rawWidth = rawW,
                    rawHeight = rawH,
                    requestedWidth = targetRawW,
                    requestedHeight = targetRawH,
                    maxDecodedPixels = budgetPixels,
                )
            }

            coroutineContext.ensureActive()

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            rawBitmap = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return AppResult.Error(ProcessingError.EncodeFailed())

            coroutineContext.ensureActive()

            val normalized = applyExifTransform(rawBitmap, exif)
            if (normalized !== rawBitmap) {
                rawBitmap.recycle()
                rawBitmap = null
            }

            return AppResult.Success(
                DecodedBitmap(
                    bitmap = normalized,
                    sampleSizeUsed = sampleSize,
                    appliedExif = exif,
                    originalOrientedWidth = orientedW,
                    originalOrientedHeight = orientedH,
                ),
            )
        } catch (cancel: CancellationException) {
            rawBitmap?.recycle()
            throw cancel
        } catch (oom: OutOfMemoryError) {
            rawBitmap?.recycle()
            logger.error(TAG, "OutOfMemoryError while decoding bitmap", oom)
            return AppResult.Error(ProcessingError.OutOfMemory(oom))
        } catch (ex: Throwable) {
            rawBitmap?.recycle()
            logger.warn(TAG, "Failed decoding bitmap", ex)
            return AppResult.Error(ProcessingError.EncodeFailed(ex))
        }
    }

    private fun readExifOrientation(uri: Uri): ExifOrientation =
        runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                ExifOrientation.fromExifCode(
                    exif.getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    ),
                )
            } ?: ExifOrientation.NORMAL
        }.getOrDefault(ExifOrientation.NORMAL)

    private fun applyExifTransform(source: Bitmap, orientation: ExifOrientation): Bitmap {
        if (!orientation.requiresTransform) return source
        val matrix = Matrix().apply {
            if (orientation.flipHorizontal) {
                postScale(-1f, 1f)
            }
            if (orientation.rotationDegrees != 0) {
                postRotate(orientation.rotationDegrees.toFloat())
            }
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    companion object {
        const val DEFAULT_PREVIEW_MAX_EDGE_PX = 1_440
        private const val TAG = "SafeBitmapDecoder"
    }
}
