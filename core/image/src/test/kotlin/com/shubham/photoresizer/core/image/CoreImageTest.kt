package com.shubham.photoresizer.core.image

import com.shubham.photoresizer.core.image.geometry.ResizeGeometryCalculator
import com.shubham.photoresizer.core.image.model.EditTransform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreImageTest {

    @Test
    fun linkedDimensions_preserveAspectRatioForLandscapeAndPortrait() {
        assertEquals(600, ResizeGeometryCalculator.calculateLinkedHeight(4000, 3000, 800))
        assertEquals(800, ResizeGeometryCalculator.calculateLinkedWidth(4000, 3000, 600))
        assertEquals(1600, ResizeGeometryCalculator.calculateLinkedHeight(1080, 1920, 900))
        assertEquals(900, ResizeGeometryCalculator.calculateLinkedWidth(1080, 1920, 1600))
    }

    @Test
    fun aspectDistortionWarning_triggersOnlyAboveThreshold() {
        assertFalse(ResizeGeometryCalculator.hasNoticeableAspectDistortion(4000, 3000, 1200, 900))
        assertFalse(ResizeGeometryCalculator.hasNoticeableAspectDistortion(4000, 3000, 1200, 920))
        assertTrue(ResizeGeometryCalculator.hasNoticeableAspectDistortion(4000, 3000, 1000, 1000))
        assertTrue(ResizeGeometryCalculator.hasNoticeableAspectDistortion(1080, 1920, 1080, 1080))
    }

    @Test
    fun computeContainDestRect_centersLetterboxAndPillarbox() {
        // Wide image inside square target -> letterboxed vertically
        val wideInSquare = ResizeGeometryCalculator.computeContainDestRect(2000, 1000, 1000, 1000)
        assertEquals(0, wideInSquare.left)
        assertEquals(250, wideInSquare.top)
        assertEquals(1000, wideInSquare.right)
        assertEquals(750, wideInSquare.bottom)

        // Tall image inside square target -> pillarboxed horizontally
        val tallInSquare = ResizeGeometryCalculator.computeContainDestRect(1000, 2000, 1000, 1000)
        assertEquals(250, tallInSquare.left)
        assertEquals(0, tallInSquare.top)
        assertEquals(750, tallInSquare.right)
        assertEquals(1000, tallInSquare.bottom)
    }

    @Test
    fun computeCoverSourceRect_centerCropsToTargetAspectRatio() {
        // Wide image cropped to square -> trims left/right equally
        val cropWide = ResizeGeometryCalculator.computeCoverSourceRect(2000, 1000, 500, 500)
        assertEquals(500, cropWide.left)
        assertEquals(0, cropWide.top)
        assertEquals(1500, cropWide.right)
        assertEquals(1000, cropWide.bottom)

        // Tall image cropped to square -> trims top/bottom equally
        val cropTall = ResizeGeometryCalculator.computeCoverSourceRect(1000, 2000, 500, 500)
        assertEquals(0, cropTall.left)
        assertEquals(500, cropTall.top)
        assertEquals(1000, cropTall.right)
        assertEquals(1500, cropTall.bottom)
    }

    @Test
    fun computeStepDownDimensions_halvesProgressivelyAndEndsAtTarget() {
        val steps = ResizeGeometryCalculator.computeStepDownDimensions(4000, 3000, 500, 375)
        assertEquals(listOf(2000 to 1500, 1000 to 750, 500 to 375), steps)

        val smallStep = ResizeGeometryCalculator.computeStepDownDimensions(1000, 800, 800, 640)
        assertEquals(listOf(800 to 640), smallStep)
    }

    @Test
    fun editTransform_detectsIdentityCorrectly() {
        assertTrue(EditTransform().isIdentity)
        assertTrue(EditTransform(rotationQuarterTurns = 4).isIdentity)
        assertFalse(EditTransform(rotationQuarterTurns = 1).isIdentity)
        assertFalse(EditTransform(flipHorizontal = true).isIdentity)
        assertFalse(EditTransform(cropLeft = 0.1f).isIdentity)
    }
}
