package com.shubham.photoresizer.core.media.encode

import android.graphics.Bitmap
import android.os.Build
import com.shubham.photoresizer.core.common.model.ImageFormat

/**
 * API-aware Bitmap.CompressFormat mapping for minSdk 24..36.
 * Uses WEBP_LOSSY on API 30+ and deprecated WEBP on API 24-29.
 */
object BitmapFormatCompat {
    @Suppress("DEPRECATION")
    fun toCompressFormat(format: ImageFormat, losslessWebp: Boolean = false): Bitmap.CompressFormat =
        when (format) {
            ImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
            ImageFormat.PNG -> Bitmap.CompressFormat.PNG
            ImageFormat.WEBP -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    if (losslessWebp) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    Bitmap.CompressFormat.WEBP
                }
            }
        }
}
