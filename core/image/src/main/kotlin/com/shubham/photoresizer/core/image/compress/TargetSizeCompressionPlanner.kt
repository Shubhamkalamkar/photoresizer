package com.shubham.photoresizer.core.image.compress

import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

enum class CompressionOutcomeType {
    ALREADY_UNDER_TARGET,
    ACHIEVED,
    TARGET_NOT_REACHED,
}

enum class TargetNotReachedReason {
    LOSSLESS_FORMAT,
    QUALITY_FLOOR_REACHED,
    DIMENSION_FLOOR_REACHED,
    ATTEMPT_BUDGET_REACHED,
    TIME_BUDGET_REACHED,
}

data class CompressionPlanConfig(
    val targetBytes: Long,
    val sourceWidthPx: Int,
    val sourceHeightPx: Int,
    val supportsLossyQuality: Boolean,
    val minQuality: Int = DEFAULT_MIN_QUALITY,
    val maxQuality: Int = DEFAULT_MAX_QUALITY,
    val allowDimensionReduction: Boolean = false,
    val minWidthPx: Int = DEFAULT_MIN_WIDTH_PX,
    val minHeightPx: Int = DEFAULT_MIN_HEIGHT_PX,
    val scaleStepFactor: Double = DEFAULT_SCALE_STEP_FACTOR,
    val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    val maxQualityProbesPerScale: Int = DEFAULT_MAX_QUALITY_PROBES_PER_SCALE,
    val timeBudgetMs: Long = DEFAULT_TIME_BUDGET_MS,
) {
    companion object {
        const val DEFAULT_MIN_QUALITY = 20
        const val DEFAULT_MAX_QUALITY = 95
        const val DEFAULT_MIN_WIDTH_PX = 240
        const val DEFAULT_MIN_HEIGHT_PX = 240
        const val DEFAULT_SCALE_STEP_FACTOR = 0.86
        const val DEFAULT_MAX_ATTEMPTS = 24
        const val DEFAULT_MAX_QUALITY_PROBES_PER_SCALE = 8
        const val DEFAULT_TIME_BUDGET_MS = 20_000L
    }
}

data class EncodedCandidate<T>(
    val token: T,
    val bytes: Long,
    val quality: Int,
    val widthPx: Int,
    val heightPx: Int,
    val scaleFactor: Double,
)

data class CompressionPlanResult<T>(
    val outcome: CompressionOutcomeType,
    val winner: EncodedCandidate<T>,
    val attemptsUsed: Int,
    val dimensionsReduced: Boolean,
    val notReachedReason: TargetNotReachedReason? = null,
)

/**
 * Pure-Kotlin bounded target-size compression search controller.
 *
 * Guarantees:
 * - Uses ONLY measured bytes reported by [encodeAttempt] (never estimates).
 * - Never inflates images that are already <= targetBytes.
 * - Handles non-monotonic encoder outputs safely by tracking bestFitting & smallestOverall.
 * - Discards every obsolete candidate immediately via [onDiscardCandidate] to minimize temp disk use.
 * - Checks cooperative cancellation, max attempts, quality floor, dimension floor, and time budget.
 */
class TargetSizeCompressionPlanner(
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    suspend fun <T> plan(
        config: CompressionPlanConfig,
        encodeAttempt: suspend (quality: Int, widthPx: Int, heightPx: Int, scaleFactor: Double, attemptIndex: Int) -> EncodedCandidate<T>,
        onDiscardCandidate: (T) -> Unit = {},
    ): CompressionPlanResult<T> {
        require(config.targetBytes > 0L) { "targetBytes must be positive" }
        val minQ = config.minQuality.coerceIn(1, 100)
        val maxQ = config.maxQuality.coerceIn(minQ, 100)
        val startMs = clockMs()
        var attempts = 0

        var bestFitting: EncodedCandidate<T>? = null
        var smallestSeen: EncodedCandidate<T>? = null

        fun isBetterFit(candidate: EncodedCandidate<T>, current: EncodedCandidate<T>): Boolean {
            val candidateArea = candidate.widthPx.toLong() * candidate.heightPx.toLong()
            val currentArea = current.widthPx.toLong() * current.heightPx.toLong()
            return when {
                candidateArea > currentArea -> true
                candidateArea < currentArea -> false
                candidate.quality > current.quality -> true
                candidate.quality < current.quality -> false
                else -> candidate.bytes > current.bytes
            }
        }

        fun recordCandidate(candidate: EncodedCandidate<T>) {
            val currentSmallest = smallestSeen
            val keepAsSmallest = currentSmallest == null || candidate.bytes < currentSmallest.bytes

            val fits = candidate.bytes <= config.targetBytes
            val currentFit = bestFitting
            val keepAsBestFit = fits && (currentFit == null || isBetterFit(candidate, currentFit))

            val displacedSmallest = if (keepAsSmallest) currentSmallest else null
            val displacedBestFit = if (keepAsBestFit) currentFit else null

            if (keepAsSmallest) smallestSeen = candidate
            if (keepAsBestFit) bestFitting = candidate

            val activeTokens = HashSet<T>(2).apply {
                bestFitting?.let { add(it.token) }
                smallestSeen?.let { add(it.token) }
            }

            if (candidate.token !in activeTokens) {
                onDiscardCandidate(candidate.token)
            }
            if (displacedSmallest != null && displacedSmallest.token !in activeTokens) {
                onDiscardCandidate(displacedSmallest.token)
            }
            if (displacedBestFit != null && displacedBestFit.token !in activeTokens) {
                onDiscardCandidate(displacedBestFit.token)
            }
        }

        suspend fun runEncode(quality: Int, widthPx: Int, heightPx: Int, scaleFactor: Double): EncodedCandidate<T> {
            coroutineContext.ensureActive()
            attempts++
            val candidate = encodeAttempt(quality, widthPx, heightPx, scaleFactor, attempts)
            recordCandidate(candidate)
            return candidate
        }

        fun budgetExhaustedReason(): TargetNotReachedReason? = when {
            attempts >= config.maxAttempts -> TargetNotReachedReason.ATTEMPT_BUDGET_REACHED
            (clockMs() - startMs) >= config.timeBudgetMs -> TargetNotReachedReason.TIME_BUDGET_REACHED
            else -> null
        }

        fun finalize(
            outcome: CompressionOutcomeType,
            winner: EncodedCandidate<T>,
            reason: TargetNotReachedReason? = null,
        ): CompressionPlanResult<T> {
            val losing = if (winner === bestFitting) smallestSeen else bestFitting
            if (losing != null && losing.token != winner.token) {
                onDiscardCandidate(losing.token)
            }
            val dimsReduced = winner.widthPx < config.sourceWidthPx || winner.heightPx < config.sourceHeightPx
            return CompressionPlanResult(
                outcome = outcome,
                winner = winner,
                attemptsUsed = attempts,
                dimensionsReduced = dimsReduced,
                notReachedReason = reason,
            )
        }

        // Step 1: Probe initial output at full source dimensions and maxQuality.
        val initialQuality = if (config.supportsLossyQuality) maxQ else 100
        val initial = runEncode(initialQuality, config.sourceWidthPx, config.sourceHeightPx, 1.0)
        if (initial.bytes <= config.targetBytes) {
            return finalize(CompressionOutcomeType.ALREADY_UNDER_TARGET, initial)
        }

        // Step 2: Binary quality search at full dimensions (lossy formats only).
        if (config.supportsLossyQuality && minQ < maxQ) {
            val stopReason = searchQualityAtScale(
                minQ = minQ,
                maxQ = maxQ,
                widthPx = config.sourceWidthPx,
                heightPx = config.sourceHeightPx,
                scaleFactor = 1.0,
                maxProbes = config.maxQualityProbesPerScale,
                targetBytes = config.targetBytes,
                budgetExhausted = ::budgetExhaustedReason,
                runEncode = ::runEncode,
            )
            bestFitting?.let { return finalize(CompressionOutcomeType.ACHIEVED, it) }
            if (stopReason != null) {
                return finalize(CompressionOutcomeType.TARGET_NOT_REACHED, checkNotNull(smallestSeen), stopReason)
            }
        }

        // Step 3: Optional controlled dimension reduction (only if enabled by the user).
        if (!config.allowDimensionReduction) {
            val reason = if (!config.supportsLossyQuality) {
                TargetNotReachedReason.LOSSLESS_FORMAT
            } else {
                TargetNotReachedReason.QUALITY_FLOOR_REACHED
            }
            return finalize(CompressionOutcomeType.TARGET_NOT_REACHED, checkNotNull(smallestSeen), reason)
        }

        var currentScale = 1.0
        var prevW = config.sourceWidthPx
        var prevH = config.sourceHeightPx

        while (true) {
            budgetExhaustedReason()?.let { reason ->
                return finalize(CompressionOutcomeType.TARGET_NOT_REACHED, checkNotNull(smallestSeen), reason)
            }

            currentScale *= config.scaleStepFactor
            val floorScaleW = config.minWidthPx.toDouble() / config.sourceWidthPx.toDouble()
            val floorScaleH = config.minHeightPx.toDouble() / config.sourceHeightPx.toDouble()
            val minAllowedScale = max(floorScaleW, floorScaleH).coerceAtMost(1.0)

            val hitFloor = currentScale <= minAllowedScale
            val effectiveScale = if (hitFloor) minAllowedScale else currentScale
            val nextW = (config.sourceWidthPx * effectiveScale).roundToInt().coerceIn(1, config.sourceWidthPx)
            val nextH = (config.sourceHeightPx * effectiveScale).roundToInt().coerceIn(1, config.sourceHeightPx)

            if (nextW >= prevW && nextH >= prevH) {
                val reason = if (!config.supportsLossyQuality) {
                    TargetNotReachedReason.LOSSLESS_FORMAT
                } else {
                    TargetNotReachedReason.DIMENSION_FLOOR_REACHED
                }
                return finalize(CompressionOutcomeType.TARGET_NOT_REACHED, checkNotNull(smallestSeen), reason)
            }
            prevW = nextW
            prevH = nextH

            // At reduced scale, first test the best quality anchor (balanced starting point for lossy).
            val probeQ = if (config.supportsLossyQuality) ((minQ + maxQ) / 2).coerceIn(minQ, maxQ) else 100
            val probe = runEncode(probeQ, nextW, nextH, effectiveScale)
            if (probe.bytes <= config.targetBytes) {
                // Refine upward if lossy so we give the user maximum quality under target.
                if (config.supportsLossyQuality && probeQ < maxQ && budgetExhaustedReason() == null) {
                    searchQualityAtScale(
                        minQ = probeQ + 1,
                        maxQ = maxQ,
                        widthPx = nextW,
                        heightPx = nextH,
                        scaleFactor = effectiveScale,
                        maxProbes = (config.maxQualityProbesPerScale / 2).coerceAtLeast(2),
                        targetBytes = config.targetBytes,
                        budgetExhausted = ::budgetExhaustedReason,
                        runEncode = ::runEncode,
                    )
                }
                return finalize(CompressionOutcomeType.ACHIEVED, checkNotNull(bestFitting))
            }

            if (config.supportsLossyQuality && minQ < probeQ) {
                val stopReason = searchQualityAtScale(
                    minQ = minQ,
                    maxQ = probeQ - 1,
                    widthPx = nextW,
                    heightPx = nextH,
                    scaleFactor = effectiveScale,
                    maxProbes = (config.maxQualityProbesPerScale / 2).coerceAtLeast(2),
                    targetBytes = config.targetBytes,
                    budgetExhausted = ::budgetExhaustedReason,
                    runEncode = ::runEncode,
                )
                bestFitting?.let { return finalize(CompressionOutcomeType.ACHIEVED, it) }
                if (stopReason != null) {
                    return finalize(CompressionOutcomeType.TARGET_NOT_REACHED, checkNotNull(smallestSeen), stopReason)
                }
            }

            if (hitFloor) {
                return finalize(
                    CompressionOutcomeType.TARGET_NOT_REACHED,
                    checkNotNull(smallestSeen),
                    TargetNotReachedReason.DIMENSION_FLOOR_REACHED,
                )
            }
        }
    }

    private suspend fun <T> searchQualityAtScale(
        minQ: Int,
        maxQ: Int,
        widthPx: Int,
        heightPx: Int,
        scaleFactor: Double,
        maxProbes: Int,
        targetBytes: Long,
        budgetExhausted: () -> TargetNotReachedReason?,
        runEncode: suspend (quality: Int, widthPx: Int, heightPx: Int, scaleFactor: Double) -> EncodedCandidate<T>,
    ): TargetNotReachedReason? {
        var low = minQ
        var high = maxQ
        var probes = 0

        while (low <= high && probes < maxProbes) {
            budgetExhausted()?.let { return it }
            val mid = (low + high) / 2
            probes++
            val result = runEncode(mid, widthPx, heightPx, scaleFactor)
            if (result.bytes <= targetBytes) {
                // Fits! Try higher quality to maximize visual fidelity.
                low = mid + 1
            } else {
                // Still over target; reduce quality.
                high = mid - 1
            }
        }
        return null
    }
}
