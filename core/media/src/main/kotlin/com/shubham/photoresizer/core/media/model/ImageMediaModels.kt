package com.shubham.photoresizer.core.media.model

import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.model.VerificationReceipt
import com.shubham.photoresizer.core.common.validation.InputValidators
import com.shubham.photoresizer.core.media.exif.ExifOrientation

data class ImageMetadata(
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val detectedFormat: ImageFormat?,
    val byteSize: Long,
    val rawWidthPx: Int,
    val rawHeightPx: Int,
    val orientedWidthPx: Int,
    val orientedHeightPx: Int,
    val exifOrientation: ExifOrientation,
    val hasAlpha: Boolean,
    val lastModifiedEpochMs: Long?,
)

/**
 * Specification passed to [OutputVerifier] before ANY save or share action is allowed.
 */
data class ImageOutputSpec(
    val expectedFormat: ImageFormat,
    val expectedWidthPx: Int? = null,
    val expectedHeightPx: Int? = null,
    val maxBytes: Long? = null,
)

/**
 * Extensible output destination model.
 * [SafTreeFolder] is reserved as a seam for Release 1.1 Batch Processing exports.
 */
sealed interface SaveDestination {
    data class MediaStoreGallery(
        val relativeSubdir: String = DEFAULT_GALLERY_SUBDIR,
    ) : SaveDestination

    data class SafDocument(
        val documentUriString: String,
    ) : SaveDestination

    data class SafTreeFolder(
        val treeUriString: String,
    ) : SaveDestination

    companion object {
        const val DEFAULT_GALLERY_SUBDIR = "PhotoUtility"
    }
}

data class SavedOutputResult(
    val destinationUriString: String,
    val displayName: String,
    val receipt: VerificationReceipt,
)

object OutputFileNameBuilder {
    fun buildFileName(
        baseName: String,
        suffix: String,
        format: ImageFormat,
    ): String {
        val cleanBase = InputValidators.sanitizeOutputBaseName(baseName)
        val cleanSuffix = suffix.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_')
        val stem = if (cleanSuffix.isNotEmpty()) "${cleanBase}_${cleanSuffix}" else cleanBase
        return "$stem.${format.extension}"
    }
}
