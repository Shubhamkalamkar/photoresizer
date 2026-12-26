package com.shubham.photoresizer.core.image.geometry

import com.shubham.photoresizer.core.common.validation.InputValidators
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class IntRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

/**
 * Pure-Kotlin geometry calculations for aspect-ratio lock, stretch detection,
 * Contain/Cover placement, and progressive step-down downscaling.
 */
object ResizeGeometryCalculator {
    const val STRETCH_WARNING_THRESHOLD = 0.05

    fun calculateLinkedHeight(sourceWidth: Int, sourceHeight: Int, targetWidth: Int): Int {
        if (sourceWidth <= 0 || sourceHeight <= 0 || targetWidth <= 0) return targetWidth
        val ratio = sourceHeight.toDouble() / sourceWidth.toDouble()
        return (targetWidth * ratio).roundToInt()
            .coerceIn(InputValidators.MIN_DIMENSION_PX, InputValidators.MAX_DIMENSION_PX)
    }

    fun calculateLinkedWidth(sourceWidth: Int, sourceHeight: Int, targetHeight: Int): Int {
        if (sourceWidth <= 0 || sourceHeight <= 0 || targetHeight <= 0) return targetHeight
        val ratio = sourceWidth.toDouble() / sourceHeight.toDouble()
        return (targetHeight * ratio).roundToInt()
            .coerceIn(InputValidators.MIN_DIMENSION_PX, InputValidators.MAX_DIMENSION_PX)
    }

    /**
     * Returns true when target aspect ratio diverges from source by more than [threshold] (default 5%).
     */
    fun hasNoticeableAspectDistortion(
        sourceWidth: Int,
        sourceHeight: Int,
        targetWidth: Int,
        targetHeight: Int,
        threshold: Double = STRETCH_WARNING_THRESHOLD,
    ): Boolean {
        if (sourceWidth <= 0 || sourceHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) return false
        val srcRatio = sourceWidth.toDouble() / sourceHeight.toDouble()
        val dstRatio = targetWidth.toDouble() / targetHeight.toDouble()
        val relativeDiff = abs(dstRatio - srcRatio) / max(srcRatio, dstRatio)
        return relativeDiff > threshold
    }

    /**
     * Destination rect centered inside [dstWidth] x [dstHeight] preserving full source aspect ratio.
     */
    fun computeContainDestRect(srcWidth: Int, srcHeight: Int, dstWidth: Int, dstHeight: Int): IntRect {
        if (srcWidth <= 0 || srcHeight <= 0 || dstWidth <= 0 || dstHeight <= 0) {
            return IntRect(0, 0, max(0, dstWidth), max(0, dstHeight))
        }
        val scale = min(dstWidth.toDouble() / srcWidth.toDouble(), dstHeight.toDouble() / srcHeight.toDouble())
        val drawW = (srcWidth * scale).roundToInt().coerceIn(1, dstWidth)
        val drawH = (srcHeight * scale).roundToInt().coerceIn(1, dstHeight)
        val left = (dstWidth - drawW) / 2
        val top = (dstHeight - drawH) / 2
        return IntRect(left = left, top = top, right = left + drawW, bottom = top + drawH)
    }

    /**
     * Source crop rect centered inside [srcWidth] x [srcHeight] matching [dstWidth]/[dstHeight] aspect ratio.
     */
    fun computeCoverSourceRect(srcWidth: Int, srcHeight: Int, dstWidth: Int, dstHeight: Int): IntRect {
        if (srcWidth <= 0 || srcHeight <= 0 || dstWidth <= 0 || dstHeight <= 0) {
            return IntRect(0, 0, max(0, srcWidth), max(0, srcHeight))
        }
        val srcRatio = srcWidth.toDouble() / srcHeight.toDouble()
        val dstRatio = dstWidth.toDouble() / dstHeight.toDouble()

        return if (srcRatio > dstRatio) {
            val cropW = (srcHeight * dstRatio).roundToInt().coerceIn(1, srcWidth)
            val left = (srcWidth - cropW) / 2
            IntRect(left = left, top = 0, right = left + cropW, bottom = srcHeight)
        } else {
            val cropH = (srcWidth / dstRatio).roundToInt().coerceIn(1, srcHeight)
            val top = (srcHeight - cropH) / 2
            IntRect(left = 0, top = top, right = srcWidth, bottom = top + cropH)
        }
    }

    /**
     * Generates progressive halving intermediate sizes when downscaling sharply (> 2x),
     * terminating cleanly at ([dstWidth], [dstHeight]). Never upscales inside intermediate steps.
     */
    fun computeStepDownDimensions(
        srcWidth: Int,
        srcHeight: Int,
        dstWidth: Int,
        dstHeight: Int,
    ): List<Pair<Int, Int>> {
        if (srcWidth <= 0 || srcHeight <= 0 || dstWidth <= 0 || dstHeight <= 0) return emptyList()
        val steps = mutableListOf<Pair<Int, Int>>()
        var curW = srcWidth
        var curH = srcHeight

        while (curW / 2 >= dstWidth && curH / 2 >= dstHeight) {
            curW /= 2
            curH /= 2
            if (curW == dstWidth && curH == dstHeight) break
            steps.add(curW to curH)
        }
        steps.add(dstWidth to dstHeight)
        return steps
    }
}
