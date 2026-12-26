package com.shubham.photoresizer.core.media.exif

/**
 * Pure-Kotlin representation of all 8 EXIF orientation values so dimension swaps
 * and matrix transforms are 100% deterministic and unit-testable on the JVM.
 *
 * Integer codes match androidx.exifinterface.media.ExifInterface.ORIENTATION_*.
 */
enum class ExifOrientation(
    val exifCode: Int,
    val rotationDegrees: Int,
    val flipHorizontal: Boolean,
    val swapsDimensions: Boolean,
) {
    NORMAL(exifCode = 1, rotationDegrees = 0, flipHorizontal = false, swapsDimensions = false),
    FLIP_HORIZONTAL(exifCode = 2, rotationDegrees = 0, flipHorizontal = true, swapsDimensions = false),
    ROTATE_180(exifCode = 3, rotationDegrees = 180, flipHorizontal = false, swapsDimensions = false),
    FLIP_VERTICAL(exifCode = 4, rotationDegrees = 180, flipHorizontal = true, swapsDimensions = false),
    TRANSPOSE(exifCode = 5, rotationDegrees = 90, flipHorizontal = true, swapsDimensions = true),
    ROTATE_90(exifCode = 6, rotationDegrees = 90, flipHorizontal = false, swapsDimensions = true),
    TRANSVERSE(exifCode = 7, rotationDegrees = 270, flipHorizontal = true, swapsDimensions = true),
    ROTATE_270(exifCode = 8, rotationDegrees = 270, flipHorizontal = false, swapsDimensions = true);

    val requiresTransform: Boolean
        get() = rotationDegrees != 0 || flipHorizontal

    fun orientedDimensions(rawWidth: Int, rawHeight: Int): Pair<Int, Int> =
        if (swapsDimensions) rawHeight to rawWidth else rawWidth to rawHeight

    companion object {
        fun fromExifCode(code: Int): ExifOrientation =
            entries.firstOrNull { it.exifCode == code } ?: NORMAL
    }
}
