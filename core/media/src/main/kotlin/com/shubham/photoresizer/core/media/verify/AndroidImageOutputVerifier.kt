package com.shubham.photoresizer.core.media.verify

import android.graphics.BitmapFactory
import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.model.OutputVerifier
import com.shubham.photoresizer.core.common.model.VerificationReceipt
import com.shubham.photoresizer.core.common.result.AppResult
import com.shubham.photoresizer.core.common.result.ProcessingError
import com.shubham.photoresizer.core.common.result.VerificationFailureReason
import com.shubham.photoresizer.core.media.decode.DecodeSamplingCalculator
import com.shubham.photoresizer.core.media.model.ImageOutputSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Mandatory 6-point verification gate before ANY output may be saved or shared:
 * 1) File exists and is non-empty
 * 2) Magic bytes match expected format
 * 3) Extension and MIME match expected format
 * 4) Bounds decode succeeds and matches expected dimensions (when exact resize requested)
 * 5) Sampled full decode succeeds (catches truncated/corrupt streams)
 * 6) Measured byte size satisfies maxBytes (if specified)
 */
class AndroidImageOutputVerifier(
    private val dispatchers: AppDispatchers,
    private val clockMs: () -> Long = System::currentTimeMillis,
) : OutputVerifier<ImageOutputSpec> {

    override suspend fun verify(
        filePath: String,
        spec: ImageOutputSpec,
    ): AppResult<VerificationReceipt, ProcessingError> = withContext(dispatchers.io) {
        try {
            val file = File(filePath)
            if (!file.exists() || !file.isFile) {
                return@withContext AppResult.Error(
                    ProcessingError.VerificationFailed(VerificationFailureReason.FILE_MISSING),
                )
            }

            val actualBytes = file.length()
            if (actualBytes <= 0L) {
                return@withContext AppResult.Error(
                    ProcessingError.VerificationFailed(VerificationFailureReason.EMPTY_OUTPUT),
                )
            }

            val detectedHeader = ImageMagicBytes.detectFormat(file)
            if (detectedHeader != spec.expectedFormat) {
                return@withContext AppResult.Error(
                    ProcessingError.VerificationFailed(VerificationFailureReason.INVALID_HEADER),
                )
            }

            val ext = file.extension.lowercase()
            val expectedExts = if (spec.expectedFormat.extension == "jpg") {
                setOf("jpg", "jpeg")
            } else {
                setOf(spec.expectedFormat.extension)
            }
            if (ext.isNotEmpty() && ext !in expectedExts) {
                return@withContext AppResult.Error(
                    ProcessingError.VerificationFailed(VerificationFailureReason.MIME_EXTENSION_MISMATCH),
                )
            }

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
            val width = boundsOpts.outWidth
            val height = boundsOpts.outHeight
            if (width <= 0 || height <= 0) {
                return@withContext AppResult.Error(
                    ProcessingError.VerificationFailed(VerificationFailureReason.BOUNDS_DECODE_FAILED),
                )
            }

            if (spec.expectedWidthPx != null && width != spec.expectedWidthPx) {
                return@withContext AppResult.Error(
                    ProcessingError.VerificationFailed(VerificationFailureReason.DIMENSION_MISMATCH),
                )
            }
            if (spec.expectedHeightPx != null && height != spec.expectedHeightPx) {
                return@withContext AppResult.Error(
                    ProcessingError.VerificationFailed(VerificationFailureReason.DIMENSION_MISMATCH),
                )
            }

            // Sampled decode check detects truncated or damaged image payloads.
            val sampleSize = DecodeSamplingCalculator.calculatePreviewSampleSize(
                rawWidth = width,
                rawHeight = height,
                maxEdgePx = 512,
            )
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val probeBitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
                ?: return@withContext AppResult.Error(
                    ProcessingError.VerificationFailed(VerificationFailureReason.INTEGRITY_DECODE_FAILED),
                )
            probeBitmap.recycle()

            val targetSatisfied = spec.maxBytes == null || actualBytes <= spec.maxBytes
            AppResult.Success(
                VerificationReceipt(
                    verifiedAtEpochMs = clockMs(),
                    actualBytes = actualBytes,
                    widthPx = width,
                    heightPx = height,
                    mimeType = spec.expectedFormat.mimeType,
                    headerValid = true,
                    decodeValid = true,
                    targetSatisfied = targetSatisfied,
                ),
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (oom: OutOfMemoryError) {
            AppResult.Error(ProcessingError.OutOfMemory(oom))
        } catch (ex: Throwable) {
            AppResult.Error(
                ProcessingError.VerificationFailed(VerificationFailureReason.INTEGRITY_DECODE_FAILED, ex),
            )
        }
    }
}
