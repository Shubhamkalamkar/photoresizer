package com.shubham.photoresizer.core.image.edit

import com.shubham.photoresizer.core.image.geometry.IntRect
import com.shubham.photoresizer.core.image.model.EditTransform
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class CropAspectRatio(
    val label: String,
    val widthToHeight: Float?,
) {
    FREE("Free", null),
    SQUARE_1_1("1:1", 1f),
    RATIO_4_3("4:3", 4f / 3f),
    RATIO_3_4("3:4", 3f / 4f),
    RATIO_16_9("16:9", 16f / 9f),
    RATIO_9_16("9:16", 9f / 16f),
}

data class NormalizedRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun clamped(minEdge: Float = MIN_EDGE_FRACTION): NormalizedRect {
        val safeL = left.coerceIn(0f, 1f - minEdge)
        val safeT = top.coerceIn(0f, 1f - minEdge)
        val safeR = right.coerceIn(safeL + minEdge, 1f)
        val safeB = bottom.coerceIn(safeT + minEdge, 1f)
        return NormalizedRect(safeL, safeT, safeR, safeB)
    }

    companion object {
        const val MIN_EDGE_FRACTION = 0.1f
        val FULL = NormalizedRect(0f, 0f, 1f, 1f)
    }
}

/**
 * Pure-Kotlin non-destructive crop/rotate/flip math.
 * EXIF orientation is always applied ONCE upstream in SafeBitmapDecoder;
 * these transforms operate on the already-oriented image to prevent double-rotation.
 */
object EditTransformMath {
    fun normalizeQuarterTurns(turns: Int): Int = ((turns % 4) + 4) % 4

    fun computeTransformedCanvasSize(
        orientedWidth: Int,
        orientedHeight: Int,
        rotationQuarterTurns: Int,
    ): Pair<Int, Int> {
        val norm = normalizeQuarterTurns(rotationQuarterTurns)
        return if (norm == 1 || norm == 3) {
            orientedHeight to orientedWidth
        } else {
            orientedWidth to orientedHeight
        }
    }

    fun computeCenteredAspectCrop(
        canvasWidth: Int,
        canvasHeight: Int,
        targetRatio: Float?,
    ): NormalizedRect {
        if (targetRatio == null || targetRatio <= 0f || canvasWidth <= 0 || canvasHeight <= 0) {
            return NormalizedRect.FULL
        }
        val currentRatio = canvasWidth.toFloat() / canvasHeight.toFloat()
        return if (currentRatio > targetRatio) {
            val cropW = (targetRatio / currentRatio).coerceIn(NormalizedRect.MIN_EDGE_FRACTION, 1f)
            val margin = (1f - cropW) / 2f
            NormalizedRect(left = margin, top = 0f, right = 1f - margin, bottom = 1f).clamped()
        } else {
            val cropH = (currentRatio / targetRatio).coerceIn(NormalizedRect.MIN_EDGE_FRACTION, 1f)
            val margin = (1f - cropH) / 2f
            NormalizedRect(left = 0f, top = margin, right = 1f, bottom = 1f - margin).clamped()
        }
    }

    fun computeCropPixelRect(
        canvasWidth: Int,
        canvasHeight: Int,
        cropRect: NormalizedRect,
    ): IntRect {
        val safeW = max(1, canvasWidth)
        val safeH = max(1, canvasHeight)
        val clamped = cropRect.clamped()
        val left = (clamped.left * safeW).roundToInt().coerceIn(0, safeW - 1)
        val top = (clamped.top * safeH).roundToInt().coerceIn(0, safeH - 1)
        val right = (clamped.right * safeW).roundToInt().coerceIn(left + 1, safeW)
        val bottom = (clamped.bottom * safeH).roundToInt().coerceIn(top + 1, safeH)
        return IntRect(left = left, top = top, right = right, bottom = bottom)
    }

    fun toTransform(
        cropRect: NormalizedRect,
        rotationQuarterTurns: Int,
        flipHorizontal: Boolean,
        flipVertical: Boolean,
    ): EditTransform {
        val clamped = cropRect.clamped()
        return EditTransform(
            cropLeft = clamped.left,
            cropTop = clamped.top,
            cropRight = clamped.right,
            cropBottom = clamped.bottom,
            rotationQuarterTurns = normalizeQuarterTurns(rotationQuarterTurns),
            flipHorizontal = flipHorizontal,
            flipVertical = flipVertical,
        )
    }

    fun computeFinalOutputSize(
        orientedWidth: Int,
        orientedHeight: Int,
        transform: EditTransform,
    ): Pair<Int, Int> {
        val (cw, ch) = computeTransformedCanvasSize(orientedWidth, orientedHeight, transform.rotationQuarterTurns)
        val rect = computeCropPixelRect(
            cw,
            ch,
            NormalizedRect(transform.cropLeft, transform.cropTop, transform.cropRight, transform.cropBottom),
        )
        return min(cw, rect.width) to min(ch, rect.height)
    }
}

data class EditSessionState(
    val current: EditTransform = EditTransform(),
    val aspectRatio: CropAspectRatio = CropAspectRatio.FREE,
    val undoStack: List<Pair<EditTransform, CropAspectRatio>> = emptyList(),
) {
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val hasChanges: Boolean get() = !current.isIdentity

    fun pushUpdate(
        nextTransform: EditTransform,
        nextRatio: CropAspectRatio = aspectRatio,
    ): EditSessionState {
        if (nextTransform == current && nextRatio == aspectRatio) return this
        val nextStack = (undoStack + (current to aspectRatio)).takeLast(MAX_UNDO_DEPTH)
        return EditSessionState(
            current = nextTransform,
            aspectRatio = nextRatio,
            undoStack = nextStack,
        )
    }

    fun rotate90Cw(): EditSessionState = pushUpdate(
        current.copy(
            rotationQuarterTurns = EditTransformMath.normalizeQuarterTurns(current.rotationQuarterTurns + 1),
            cropLeft = 0f,
            cropTop = 0f,
            cropRight = 1f,
            cropBottom = 1f,
        ),
        CropAspectRatio.FREE,
    )

    fun rotate90Ccw(): EditSessionState = pushUpdate(
        current.copy(
            rotationQuarterTurns = EditTransformMath.normalizeQuarterTurns(current.rotationQuarterTurns - 1),
            cropLeft = 0f,
            cropTop = 0f,
            cropRight = 1f,
            cropBottom = 1f,
        ),
        CropAspectRatio.FREE,
    )

    fun toggleFlipHorizontal(): EditSessionState = pushUpdate(
        current.copy(flipHorizontal = !current.flipHorizontal),
    )

    fun toggleFlipVertical(): EditSessionState = pushUpdate(
        current.copy(flipVertical = !current.flipVertical),
    )

    fun applyAspectRatio(
        ratio: CropAspectRatio,
        orientedWidth: Int,
        orientedHeight: Int,
    ): EditSessionState {
        val (cw, ch) = EditTransformMath.computeTransformedCanvasSize(
            orientedWidth,
            orientedHeight,
            current.rotationQuarterTurns,
        )
        val crop = EditTransformMath.computeCenteredAspectCrop(cw, ch, ratio.widthToHeight)
        return pushUpdate(
            current.copy(
                cropLeft = crop.left,
                cropTop = crop.top,
                cropRight = crop.right,
                cropBottom = crop.bottom,
            ),
            ratio,
        )
    }

    fun updateCrop(rect: NormalizedRect): EditSessionState {
        val clamped = rect.clamped()
        return pushUpdate(
            current.copy(
                cropLeft = clamped.left,
                cropTop = clamped.top,
                cropRight = clamped.right,
                cropBottom = clamped.bottom,
            ),
            CropAspectRatio.FREE,
        )
    }

    fun undo(): EditSessionState {
        if (undoStack.isEmpty()) return this
        val (prevTransform, prevRatio) = undoStack.last()
        return EditSessionState(
            current = prevTransform,
            aspectRatio = prevRatio,
            undoStack = undoStack.dropLast(1),
        )
    }

    fun reset(): EditSessionState {
        if (current.isIdentity && aspectRatio == CropAspectRatio.FREE) return this
        return pushUpdate(EditTransform(), CropAspectRatio.FREE)
    }

    private companion object {
        const val MAX_UNDO_DEPTH = 25
    }
}
