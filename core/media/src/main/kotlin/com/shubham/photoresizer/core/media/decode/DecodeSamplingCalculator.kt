package com.shubham.photoresizer.core.media.decode

import kotlin.math.max

/**
 * Pure-Kotlin adaptive memory budget and power-of-2 inSampleSize calculator.
 * Protects low-RAM devices (e.g., 2 GB RAM, memoryClass 128 MB) against OOM crashes
 * when decoding 48 MP - 108 MP camera images.
 */
object DecodeSamplingCalculator {
    const val LOW_RAM_MAX_PIXELS = 12_000_000L       // ~12 MP (~48 MB ARGB_8888)
    const val STANDARD_MAX_PIXELS = 24_000_000L      // ~24 MP (~96 MB ARGB_8888)
    const val HIGH_RAM_MAX_PIXELS = 36_000_000L      // ~36 MP (~144 MB ARGB_8888)
    const val MIN_PREVIEW_MAX_EDGE = 128

    /**
     * Derives a safe maximum decoded pixel count from device heap class and low-RAM status.
     */
    fun computeMaxDecodedPixels(memoryClassMb: Int, isLowRamDevice: Boolean): Long =
        when {
            isLowRamDevice || memoryClassMb <= 128 -> LOW_RAM_MAX_PIXELS
            memoryClassMb <= 256 -> STANDARD_MAX_PIXELS
            else -> HIGH_RAM_MAX_PIXELS
        }

    /**
     * Computes a power-of-2 [BitmapFactory.Options.inSampleSize] that:
     * 1) Keeps decoded pixels <= [maxDecodedPixels] (hard OOM guard).
     * 2) Avoids decoding excessively larger than [requestedWidth] x [requestedHeight]
     *    while keeping enough resolution for crisp downscaling (at least 1x target when possible).
     */
    fun calculateInSampleSize(
        rawWidth: Int,
        rawHeight: Int,
        requestedWidth: Int?,
        requestedHeight: Int?,
        maxDecodedPixels: Long,
    ): Int {
        if (rawWidth <= 0 || rawHeight <= 0) return 1
        val safeMaxPixels = max(1_000L, maxDecodedPixels)
        var sampleSize = 1

        // First enforce the hard device pixel budget.
        while (estimatedPixels(rawWidth, rawHeight, sampleSize) > safeMaxPixels && sampleSize < MAX_SAMPLE_SIZE) {
            sampleSize *= 2
        }

        // Next, if a target size is requested, downsample while staying >= requested dimensions
        // so subsequent high-quality scaling stays sharp.
        if (requestedWidth != null && requestedHeight != null && requestedWidth > 0 && requestedHeight > 0) {
            while (sampleSize < MAX_SAMPLE_SIZE) {
                val next = sampleSize * 2
                val nextWidth = rawWidth / next
                val nextHeight = rawHeight / next
                val fitsTarget = nextWidth >= requestedWidth && nextHeight >= requestedHeight
                if (fitsTarget) {
                    sampleSize = next
                } else {
                    break
                }
            }
        }
        return sampleSize
    }

    /**
     * Computes a power-of-2 sample size suitable for UI preview thumbnails bounded by [maxEdgePx].
     */
    fun calculatePreviewSampleSize(
        rawWidth: Int,
        rawHeight: Int,
        maxEdgePx: Int,
        maxDecodedPixels: Long = LOW_RAM_MAX_PIXELS,
    ): Int {
        val safeMaxEdge = max(MIN_PREVIEW_MAX_EDGE, maxEdgePx)
        val maxSourceEdge = max(rawWidth, rawHeight)
        if (maxSourceEdge <= safeMaxEdge && estimatedPixels(rawWidth, rawHeight, 1) <= maxDecodedPixels) {
            return 1
        }
        var sampleSize = calculateInSampleSize(
            rawWidth = rawWidth,
            rawHeight = rawHeight,
            requestedWidth = null,
            requestedHeight = null,
            maxDecodedPixels = maxDecodedPixels,
        )
        while (maxSourceEdge / sampleSize > safeMaxEdge * 2 && sampleSize < MAX_SAMPLE_SIZE) {
            sampleSize *= 2
        }
        return sampleSize
    }

    /**
     * Estimates ARGB_8888 decoded bitmap memory bytes (4 bytes/pixel).
     */
    fun estimateDecodedBytesArgb8888(rawWidth: Int, rawHeight: Int, sampleSize: Int): Long =
        estimatedPixels(rawWidth, rawHeight, sampleSize) * 4L

    private fun estimatedPixels(width: Int, height: Int, sampleSize: Int): Long {
        val sampledW = max(1, (width + sampleSize - 1) / sampleSize).toLong()
        val sampledH = max(1, (height + sampleSize - 1) / sampleSize).toLong()
        return sampledW * sampledH
    }

    private const val MAX_SAMPLE_SIZE = 64
}
