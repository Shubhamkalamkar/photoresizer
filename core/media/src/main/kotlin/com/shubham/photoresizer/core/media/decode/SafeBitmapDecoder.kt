package com.shubham.photoresizer.core.media.decode

import android.content.Context
import android.content.res.AssetFileDescriptor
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
import com.shubham.photoresizer.core.media.metadata.MediaUriSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.InputStream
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
 * - single seekable AssetFileDescriptor reuse (stream fallback for virtual/pipe providers)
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
        var uriLabel = "unknown://none"
        try {
            val uri = Uri.parse(uriString)
            uriLabel = MediaUriSupport.redactedUriLabel(uri.scheme, uri.authority)

            val afd = tryOpenAssetFileDescriptor(uri, uriLabel)
            val seekableOutcome = afd?.use { descriptor ->
                val canSeekSingleFd = descriptor.startOffset == 0L && runCatching {
                    FileInputStream(descriptor.fileDescriptor).channel.position(0L)
                    true
                }.getOrDefault(false)

                if (canSeekSingleFd) {
                    decodeFromSeekableDescriptor(
                        descriptor = descriptor,
                        requestedWidth = requestedWidth,
                        requestedHeight = requestedHeight,
                        previewMaxEdgePx = previewMaxEdgePx,
                        uriLabel = uriLabel,
                    )
                } else {
                    null
                }
            }
            val decodeOutcome = seekableOutcome ?: decodeViaStreams(
                uri = uri,
                requestedWidth = requestedWidth,
                requestedHeight = requestedHeight,
                previewMaxEdgePx = previewMaxEdgePx,
                uriLabel = uriLabel,
            )

            if (decodeOutcome is AppResult.Error) return decodeOutcome
            val (decoded, sampleSize, exif, orientedW, orientedH) = (decodeOutcome as AppResult.Success).value
            rawBitmap = decoded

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
            logger.error(TAG, "OutOfMemoryError while decoding bitmap for $uriLabel", oom)
            return AppResult.Error(ProcessingError.OutOfMemory(oom))
        } catch (ex: Throwable) {
            rawBitmap?.recycle()
            logger.warn(TAG, "Failed decoding bitmap (${ex::class.java.simpleName}) for $uriLabel", ex)
            return AppResult.Error(ProcessingError.EncodeFailed(ex))
        }
    }

    private fun tryOpenAssetFileDescriptor(uri: Uri, uriLabel: String): AssetFileDescriptor? =
        try {
            resolver.openAssetFileDescriptor(uri, "r")
        } catch (unsupported: UnsupportedOperationException) {
            logger.warn(TAG, "openAssetFileDescriptor unsupported for $uriLabel; trying openInputStream", unsupported)
            null
        }

    private suspend fun decodeFromSeekableDescriptor(
        descriptor: AssetFileDescriptor,
        requestedWidth: Int?,
        requestedHeight: Int?,
        previewMaxEdgePx: Int?,
        uriLabel: String,
    ): AppResult<RawDecodePayload, ProcessingError> {
        val fis = FileInputStream(descriptor.fileDescriptor)
        val channel = fis.channel

        channel.position(0L)
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(fis, null, boundsOpts)
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) {
            logger.warn(TAG, "Invalid bounds from fd for $uriLabel")
            return AppResult.Error(ProcessingError.InvalidDimensions())
        }

        val exif = runCatching {
            channel.position(0L)
            readExifOrientationFromStream(fis)
        }.getOrDefault(ExifOrientation.NORMAL)

        val (sampleSize, orientedW, orientedH) = computeSamplePlan(
            rawW = rawW,
            rawH = rawH,
            exif = exif,
            requestedWidth = requestedWidth,
            requestedHeight = requestedHeight,
            previewMaxEdgePx = previewMaxEdgePx,
        )

        coroutineContext.ensureActive()

        channel.position(0L)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = BitmapFactory.decodeStream(fis, null, decodeOpts)
            ?: run {
                logger.warn(TAG, "Bitmap decode returned null from fd for $uriLabel")
                return AppResult.Error(ProcessingError.EncodeFailed())
            }

        return AppResult.Success(RawDecodePayload(rawBitmap, sampleSize, exif, orientedW, orientedH))
    }

    private suspend fun decodeViaStreams(
        uri: Uri,
        requestedWidth: Int?,
        requestedHeight: Int?,
        previewMaxEdgePx: Int?,
        uriLabel: String,
    ): AppResult<RawDecodePayload, ProcessingError> {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        } ?: run {
            logger.warn(TAG, "openInputStream returned null at stage=bounds for $uriLabel")
            return AppResult.Error(ProcessingError.InvalidDimensions())
        }

        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) {
            logger.warn(TAG, "Invalid bounds from stream for $uriLabel")
            return AppResult.Error(ProcessingError.InvalidDimensions())
        }

        val exif = runCatching {
            resolver.openInputStream(uri)?.use(::readExifOrientationFromStream) ?: ExifOrientation.NORMAL
        }.getOrDefault(ExifOrientation.NORMAL)

        val (sampleSize, orientedW, orientedH) = computeSamplePlan(
            rawW = rawW,
            rawH = rawH,
            exif = exif,
            requestedWidth = requestedWidth,
            requestedHeight = requestedHeight,
            previewMaxEdgePx = previewMaxEdgePx,
        )

        coroutineContext.ensureActive()

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: run {
            logger.warn(TAG, "openInputStream returned null at stage=decode for $uriLabel")
            return AppResult.Error(ProcessingError.EncodeFailed())
        }

        return AppResult.Success(RawDecodePayload(rawBitmap, sampleSize, exif, orientedW, orientedH))
    }

    private fun computeSamplePlan(
        rawW: Int,
        rawH: Int,
        exif: ExifOrientation,
        requestedWidth: Int?,
        requestedHeight: Int?,
        previewMaxEdgePx: Int?,
    ): Triple<Int, Int, Int> {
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
        return Triple(sampleSize, orientedW, orientedH)
    }

    private fun readExifOrientationFromStream(stream: InputStream): ExifOrientation {
        val exif = ExifInterface(stream)
        return ExifOrientation.fromExifCode(
            exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            ),
        )
    }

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

    private data class RawDecodePayload(
        val bitmap: Bitmap,
        val sampleSize: Int,
        val exif: ExifOrientation,
        val orientedW: Int,
        val orientedH: Int,
    )

    companion object {
        const val DEFAULT_PREVIEW_MAX_EDGE_PX = 1_440
        private const val TAG = "SafeBitmapDecoder"
    }
}
