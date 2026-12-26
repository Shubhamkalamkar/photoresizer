package com.shubham.photoresizer.core.image.model

import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.model.VerificationReceipt
import com.shubham.photoresizer.core.media.model.ImageMetadata
import com.shubham.photoresizer.core.media.model.ImageOutputSpec
import java.io.File

enum class FitMode {
    /** Preserve entire image inside target dimensions, adding padding if aspect ratios differ. */
    CONTAIN,

    /** Crop symmetrically from the center to completely fill target dimensions. */
    COVER,
}

enum class ResamplingMode {
    /** Single-pass filtered scaling (faster). */
    STANDARD,

    /** Progressive step-down scaling when shrinking by more than 2x (reduces aliasing). */
    HIGH_QUALITY,
}

/**
 * Normalized non-destructive crop/rotate/flip specification.
 * Used as the shared seam for Phase 5 editing and Release 1.1 Batch Processing.
 */
data class EditTransform(
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 1f,
    val cropBottom: Float = 1f,
    val rotationQuarterTurns: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
) {
    val isIdentity: Boolean
        get() = cropLeft <= 0.0001f &&
            cropTop <= 0.0001f &&
            cropRight >= 0.9999f &&
            cropBottom >= 0.9999f &&
            (rotationQuarterTurns % 4) == 0 &&
            !flipHorizontal &&
            !flipVertical
}

data class ResizeConfig(
    val targetWidthPx: Int,
    val targetHeightPx: Int,
    val keepAspectRatio: Boolean = true,
    val fitMode: FitMode = FitMode.CONTAIN,
    val paddingColorArgb: Int = WHITE_ARGB,
    val resamplingMode: ResamplingMode = ResamplingMode.HIGH_QUALITY,
    val outputFormat: ImageFormat = ImageFormat.JPEG,
    val quality: Int = 88,
) {
    companion object {
        const val WHITE_ARGB = 0xFFFFFFFF.toInt()
        const val BLACK_ARGB = 0xFF000000.toInt()
        const val LIGHT_GRAY_ARGB = 0xFFF1F5F7.toInt()
        const val TRANSPARENT_ARGB = 0x00000000
    }
}

/**
 * Unified processing request seam shared across single-image MVP flows
 * and Release 1.1 Batch Processing (WorkManager).
 */
data class ImageProcessingRequest(
    val sourceMetadata: ImageMetadata,
    val editTransform: EditTransform = EditTransform(),
    val resizeConfig: ResizeConfig,
    val outputSuffix: String = "resized",
)

data class ProcessedOutput(
    val jobId: String,
    val tempFile: File,
    val tempDirName: String,
    val displayName: String,
    val outputSpec: ImageOutputSpec,
    val receipt: VerificationReceipt,
    val originalMetadata: ImageMetadata,
)
