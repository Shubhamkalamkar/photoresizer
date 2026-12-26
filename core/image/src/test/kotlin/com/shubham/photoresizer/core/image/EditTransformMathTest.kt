package com.shubham.photoresizer.core.image

import com.shubham.photoresizer.core.image.edit.CropAspectRatio
import com.shubham.photoresizer.core.image.edit.EditSessionState
import com.shubham.photoresizer.core.image.edit.EditTransformMath
import com.shubham.photoresizer.core.image.edit.NormalizedRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditTransformMathTest {

    @Test
    fun normalizeQuarterTurns_wrapsNegativeAndPositiveValues() {
        assertEquals(0, EditTransformMath.normalizeQuarterTurns(0))
        assertEquals(1, EditTransformMath.normalizeQuarterTurns(1))
        assertEquals(3, EditTransformMath.normalizeQuarterTurns(-1))
        assertEquals(0, EditTransformMath.normalizeQuarterTurns(4))
        assertEquals(2, EditTransformMath.normalizeQuarterTurns(6))
    }

    @Test
    fun computeTransformedCanvasSize_swapsOn90And270Only() {
        assertEquals(4000 to 3000, EditTransformMath.computeTransformedCanvasSize(4000, 3000, 0))
        assertEquals(3000 to 4000, EditTransformMath.computeTransformedCanvasSize(4000, 3000, 1))
        assertEquals(4000 to 3000, EditTransformMath.computeTransformedCanvasSize(4000, 3000, 2))
        assertEquals(3000 to 4000, EditTransformMath.computeTransformedCanvasSize(4000, 3000, 3))
    }

    @Test
    fun computeCenteredAspectCrop_matchesTargetRatios() {
        // 2000 x 1000 cropped to 1:1 -> center half horizontally
        val sq = EditTransformMath.computeCenteredAspectCrop(2000, 1000, CropAspectRatio.SQUARE_1_1.widthToHeight)
        assertEquals(0.25f, sq.left, 0.001f)
        assertEquals(0.75f, sq.right, 0.001f)
        assertEquals(0f, sq.top, 0.001f)
        assertEquals(1f, sq.bottom, 0.001f)

        // 1000 x 2000 cropped to 1:1 -> center half vertically
        val sqTall = EditTransformMath.computeCenteredAspectCrop(1000, 2000, CropAspectRatio.SQUARE_1_1.widthToHeight)
        assertEquals(0f, sqTall.left, 0.001f)
        assertEquals(1f, sqTall.right, 0.001f)
        assertEquals(0.25f, sqTall.top, 0.001f)
        assertEquals(0.75f, sqTall.bottom, 0.001f)

        // Free keeps full frame
        assertEquals(NormalizedRect.FULL, EditTransformMath.computeCenteredAspectCrop(4000, 3000, null))
    }

    @Test
    fun computeCropPixelRect_clampsOutOfBoundsAndInvertedValues() {
        val clamped = EditTransformMath.computeCropPixelRect(
            canvasWidth = 1000,
            canvasHeight = 800,
            cropRect = NormalizedRect(left = -0.5f, top = 0.99f, right = 1.5f, bottom = 0.2f),
        )
        assertTrue(clamped.left >= 0)
        assertTrue(clamped.top >= 0)
        assertTrue(clamped.right <= 1000)
        assertTrue(clamped.bottom <= 800)
        assertTrue(clamped.width >= 100)
        assertTrue(clamped.height >= 80)
    }

    @Test
    fun editSessionState_supportsRotateFlipCropUndoAndReset() {
        var session = EditSessionState()
        assertFalse(session.canUndo)
        assertFalse(session.hasChanges)

        session = session.rotate90Cw()
        assertEquals(1, session.current.rotationQuarterTurns)
        assertTrue(session.canUndo)

        session = session.toggleFlipHorizontal()
        assertTrue(session.current.flipHorizontal)

        session = session.applyAspectRatio(CropAspectRatio.SQUARE_1_1, orientedWidth = 4000, orientedHeight = 3000)
        assertEquals(CropAspectRatio.SQUARE_1_1, session.aspectRatio)

        // Undo square crop -> still flipped & rotated 90
        session = session.undo()
        assertEquals(CropAspectRatio.FREE, session.aspectRatio)
        assertTrue(session.current.flipHorizontal)
        assertEquals(1, session.current.rotationQuarterTurns)

        // Reset -> identity, and undo restores previous state
        session = session.reset()
        assertTrue(session.current.isIdentity)
        assertTrue(session.canUndo)

        session = session.undo()
        assertEquals(1, session.current.rotationQuarterTurns)
        assertTrue(session.current.flipHorizontal)
    }

    @Test
    fun computeFinalOutputSize_combinesRotationAndNormalizedCrop() {
        val session = EditSessionState()
            .rotate90Cw() // 4000x3000 -> 3000x4000
            .updateCrop(NormalizedRect(left = 0f, top = 0f, right = 0.5f, bottom = 0.5f))
        val (outW, outH) = EditTransformMath.computeFinalOutputSize(4000, 3000, session.current)
        assertEquals(1500, outW)
        assertEquals(2000, outH)
    }
}
