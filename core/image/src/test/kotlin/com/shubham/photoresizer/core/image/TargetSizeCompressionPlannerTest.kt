package com.shubham.photoresizer.core.image

import com.shubham.photoresizer.core.image.compress.CompressionOutcomeType
import com.shubham.photoresizer.core.image.compress.CompressionPlanConfig
import com.shubham.photoresizer.core.image.compress.EncodedCandidate
import com.shubham.photoresizer.core.image.compress.TargetNotReachedReason
import com.shubham.photoresizer.core.image.compress.TargetSizeCompressionPlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToLong

class TargetSizeCompressionPlannerTest {

    @Test
    fun alreadyUnderTarget_returnsImmediatelyWithoutInflatingOrDegrading() = runTest {
        val planner = TargetSizeCompressionPlanner()
        var counter = 0
        val result = planner.plan(
            config = CompressionPlanConfig(
                targetBytes = 100_000L,
                sourceWidthPx = 1200,
                sourceHeightPx = 900,
                supportsLossyQuality = true,
            ),
            encodeAttempt = { q, w, h, s, _ ->
                counter++
                EncodedCandidate("c_$counter", bytes = 48_000L, quality = q, widthPx = w, heightPx = h, scaleFactor = s)
            },
        )
        assertEquals(CompressionOutcomeType.ALREADY_UNDER_TARGET, result.outcome)
        assertEquals(1, result.attemptsUsed)
        assertEquals(48_000L, result.winner.bytes)
        assertFalse(result.dimensionsReduced)
    }

    @Test
    fun achievableViaQualitySearch_picksHighestFittingQualityAndDiscardsObsolete() = runTest {
        val planner = TargetSizeCompressionPlanner()
        val discarded = mutableListOf<String>()
        var counter = 0

        val result = planner.plan(
            config = CompressionPlanConfig(
                targetBytes = 50_000L,
                sourceWidthPx = 1600,
                sourceHeightPx = 1200,
                supportsLossyQuality = true,
                minQuality = 20,
                maxQuality = 95,
            ),
            encodeAttempt = { q, w, h, s, _ ->
                counter++
                // Monotonic synthetic model: bytes ~= q * 1000
                EncodedCandidate("c_$counter", bytes = q * 1_000L, quality = q, widthPx = w, heightPx = h, scaleFactor = s)
            },
            onDiscardCandidate = { discarded.add(it) },
        )

        assertEquals(CompressionOutcomeType.ACHIEVED, result.outcome)
        assertTrue(result.winner.bytes <= 50_000L)
        assertEquals(50, result.winner.quality)
        assertFalse(result.dimensionsReduced)
        assertNull(result.notReachedReason)
        assertFalse(result.winner.token in discarded)
        assertEquals(result.attemptsUsed - 1, discarded.size)
    }

    @Test
    fun nonMonotonicEncoderOutput_stillSelectsBestValidCandidate() = runTest {
        val planner = TargetSizeCompressionPlanner()
        var counter = 0
        // Simulate noisy encoder where q=50 unexpectedly spikes above q=55.
        val sizeTable = mapOf(
            95 to 120_000L,
            57 to 52_000L,
            38 to 40_000L,
            47 to 49_000L,
            52 to 48_000L, // fits even though lower quality might be slightly larger
            54 to 53_000L,
        )

        val result = planner.plan(
            config = CompressionPlanConfig(
                targetBytes = 50_000L,
                sourceWidthPx = 1000,
                sourceHeightPx = 1000,
                supportsLossyQuality = true,
                minQuality = 20,
                maxQuality = 95,
            ),
            encodeAttempt = { q, w, h, s, _ ->
                counter++
                val bytes = sizeTable[q] ?: (q * 1_000L)
                EncodedCandidate("c_$counter", bytes = bytes, quality = q, widthPx = w, heightPx = h, scaleFactor = s)
            },
        )

        assertEquals(CompressionOutcomeType.ACHIEVED, result.outcome)
        assertTrue(result.winner.bytes <= 50_000L)
        assertTrue(result.winner.quality >= 47)
    }

    @Test
    fun unreachableAtMinQuality_withoutDimensionReduction_reportsQualityFloor() = runTest {
        val planner = TargetSizeCompressionPlanner()
        var counter = 0

        val result = planner.plan(
            config = CompressionPlanConfig(
                targetBytes = 20_000L,
                sourceWidthPx = 2000,
                sourceHeightPx = 1500,
                supportsLossyQuality = true,
                allowDimensionReduction = false,
                minQuality = 25,
                maxQuality = 95,
            ),
            encodeAttempt = { q, w, h, s, _ ->
                counter++
                val bytes = 40_000L + (q * 1_000L)
                EncodedCandidate("c_$counter", bytes = bytes, quality = q, widthPx = w, heightPx = h, scaleFactor = s)
            },
        )

        assertEquals(CompressionOutcomeType.TARGET_NOT_REACHED, result.outcome)
        assertEquals(TargetNotReachedReason.QUALITY_FLOOR_REACHED, result.notReachedReason)
        assertFalse(result.dimensionsReduced)
        assertEquals(25, result.winner.quality)
    }

    @Test
    fun unreachableAtFullDimensions_withDimensionReduction_scalesDownUntilAchieved() = runTest {
        val planner = TargetSizeCompressionPlanner()
        var counter = 0

        val result = planner.plan(
            config = CompressionPlanConfig(
                targetBytes = 30_000L,
                sourceWidthPx = 2000,
                sourceHeightPx = 1500,
                supportsLossyQuality = true,
                allowDimensionReduction = true,
                minQuality = 30,
                maxQuality = 95,
                minWidthPx = 300,
                minHeightPx = 225,
            ),
            encodeAttempt = { q, w, h, s, _ ->
                counter++
                val areaRatio = (w.toDouble() * h.toDouble()) / (2000.0 * 1500.0)
                val bytes = ((30_000.0 + q * 800.0) * areaRatio).roundToLong()
                EncodedCandidate("c_$counter", bytes = bytes, quality = q, widthPx = w, heightPx = h, scaleFactor = s)
            },
        )

        assertEquals(CompressionOutcomeType.ACHIEVED, result.outcome)
        assertTrue(result.dimensionsReduced)
        assertTrue(result.winner.bytes <= 30_000L)
        assertTrue(result.winner.widthPx >= 300)
        assertTrue(result.winner.heightPx >= 225)
    }

    @Test
    fun dimensionFloorHit_reportsDimensionFloorReached() = runTest {
        val planner = TargetSizeCompressionPlanner()
        var counter = 0

        val result = planner.plan(
            config = CompressionPlanConfig(
                targetBytes = 5_000L,
                sourceWidthPx = 1000,
                sourceHeightPx = 1000,
                supportsLossyQuality = true,
                allowDimensionReduction = true,
                minQuality = 30,
                maxQuality = 90,
                minWidthPx = 500,
                minHeightPx = 500,
                maxAttempts = 40,
            ),
            encodeAttempt = { q, w, h, s, _ ->
                counter++
                // Always stays well above 5 KB even at min dims and min quality
                val bytes = 25_000L + (w * 20L) + (q * 100L)
                EncodedCandidate("c_$counter", bytes = bytes, quality = q, widthPx = w, heightPx = h, scaleFactor = s)
            },
        )

        assertEquals(CompressionOutcomeType.TARGET_NOT_REACHED, result.outcome)
        assertEquals(TargetNotReachedReason.DIMENSION_FLOOR_REACHED, result.notReachedReason)
        assertEquals(500, result.winner.widthPx)
    }

    @Test
    fun losslessFormatWithoutDownscale_reportsLosslessFormat() = runTest {
        val planner = TargetSizeCompressionPlanner()
        val result = planner.plan(
            config = CompressionPlanConfig(
                targetBytes = 20_000L,
                sourceWidthPx = 1000,
                sourceHeightPx = 1000,
                supportsLossyQuality = false,
                allowDimensionReduction = false,
            ),
            encodeAttempt = { q, w, h, s, idx ->
                EncodedCandidate("c_$idx", bytes = 250_000L, quality = q, widthPx = w, heightPx = h, scaleFactor = s)
            },
        )

        assertEquals(CompressionOutcomeType.TARGET_NOT_REACHED, result.outcome)
        assertEquals(TargetNotReachedReason.LOSSLESS_FORMAT, result.notReachedReason)
        assertEquals(1, result.attemptsUsed)
    }

    @Test
    fun timeBudgetExhausted_stopsCleanly() = runTest {
        var fakeTime = 0L
        val planner = TargetSizeCompressionPlanner(clockMs = { fakeTime })
        val result = planner.plan(
            config = CompressionPlanConfig(
                targetBytes = 10_000L,
                sourceWidthPx = 2000,
                sourceHeightPx = 2000,
                supportsLossyQuality = true,
                timeBudgetMs = 1_000L,
            ),
            encodeAttempt = { q, w, h, s, idx ->
                fakeTime += 600L
                EncodedCandidate("c_$idx", bytes = 80_000L, quality = q, widthPx = w, heightPx = h, scaleFactor = s)
            },
        )

        assertEquals(CompressionOutcomeType.TARGET_NOT_REACHED, result.outcome)
        assertEquals(TargetNotReachedReason.TIME_BUDGET_REACHED, result.notReachedReason)
        assertEquals(2, result.attemptsUsed)
    }

    @Test
    fun attemptBudgetExhausted_stopsCleanly() = runTest {
        val planner = TargetSizeCompressionPlanner()
        val result = planner.plan(
            config = CompressionPlanConfig(
                targetBytes = 10_000L,
                sourceWidthPx = 2000,
                sourceHeightPx = 2000,
                supportsLossyQuality = true,
                allowDimensionReduction = true,
                maxAttempts = 3,
            ),
            encodeAttempt = { q, w, h, s, idx ->
                EncodedCandidate("c_$idx", bytes = 80_000L, quality = q, widthPx = w, heightPx = h, scaleFactor = s)
            },
        )

        assertEquals(CompressionOutcomeType.TARGET_NOT_REACHED, result.outcome)
        assertEquals(TargetNotReachedReason.ATTEMPT_BUDGET_REACHED, result.notReachedReason)
        assertEquals(3, result.attemptsUsed)
    }

    @Test(expected = CancellationException::class)
    fun cancellationException_propagatesImmediately() = runTest {
        val planner = TargetSizeCompressionPlanner()
        planner.plan<String>(
            config = CompressionPlanConfig(
                targetBytes = 10_000L,
                sourceWidthPx = 1000,
                sourceHeightPx = 1000,
                supportsLossyQuality = true,
            ),
            encodeAttempt = { _, _, _, _, _ ->
                throw CancellationException("user cancelled")
            },
        )
    }
}
