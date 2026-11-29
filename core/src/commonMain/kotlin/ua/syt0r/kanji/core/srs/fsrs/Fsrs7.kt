package ua.syt0r.kanji.core.srs.fsrs

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * FSRS-7 memory model (finished dual-stability version, 34 parameters).
 *
 * Ported from the reference implementation in open-spaced-repetition/srs-benchmark
 * (models/fsrs_v7.py and models/fsrs_v7_interval_penalty.py).
 *
 * The memory state has three components: long-term stability, short-term stability and
 * difficulty. The forgetting curve is a weighted mixture of a short-term recall component
 * (driven by short-term stability) and a long-term recall component (driven by long-term
 * stability, with difficulty stretching its timescale). Elapsed time is measured in
 * fractional days, so same-day reviews are modelled natively and no fixed learning steps
 * are needed.
 */
class Fsrs7(
    parameters: List<Double> = DEFAULT_PARAMETERS
) {

    data class MemoryState(
        val longStability: Double,
        val shortStability: Double,
        val difficulty: Double
    )

    private val w: DoubleArray = clip(parameters)

    // ---------------------------------------------------------------------------------
    // State transitions
    // ---------------------------------------------------------------------------------

    fun initialState(rating: FsrsReviewRating): MemoryState {
        val longStability = w[rating.grade - 1].coerceIn(S_MIN, S_MAX)
        return MemoryState(
            longStability = longStability,
            shortStability = (0.8 * longStability).coerceIn(S_MIN, S_MAX),
            difficulty = initialDifficulty(rating.grade).coerceIn(D_MIN, D_MAX)
        )
    }

    /**
     * Memory state after a review with [rating] done [elapsedDays] (fractional) after
     * the previous review.
     */
    fun nextState(
        state: MemoryState,
        elapsedDays: Double,
        rating: FsrsReviewRating
    ): MemoryState {
        val lastS = state.longStability.coerceIn(S_MIN, S_MAX)
        val lastSShort = state.shortStability.coerceIn(S_MIN, S_MAX)
        val lastD = state.difficulty.coerceIn(D_MIN, D_MAX)
        val t = max(elapsedDays, 0.0)

        // Mixed retrievability drives the long-term S and difficulty updates;
        // short-term S uses its own short-term recall component.
        val retrievability = retrievabilityInternal(t, lastS, lastSShort, lastD)
        val newLong = nextStability(lastS, lastD, retrievability, rating.grade, LONG_BLOCK)
        val r1 = shortComponentRecall(t, lastSShort)
        var newShort = nextStability(lastSShort, lastD, r1, rating.grade, SHORT_BLOCK)
        if (rating == FsrsReviewRating.Again) {
            // Post-lapse short-term reset
            newShort = min(newShort, 0.8 * newLong)
        }
        val newD = nextDifficulty(lastD, rating.grade, retrievability)

        return MemoryState(
            longStability = newLong.coerceIn(S_MIN, S_MAX),
            shortStability = newShort.coerceIn(S_MIN, S_MAX),
            difficulty = newD.coerceIn(D_MIN, D_MAX)
        )
    }

    // ---------------------------------------------------------------------------------
    // Forgetting curve
    // ---------------------------------------------------------------------------------

    /** Probability of recall after [elapsedDays] (fractional) since the last review. */
    fun retrievability(state: MemoryState, elapsedDays: Double): Double {
        return retrievabilityInternal(
            t = max(elapsedDays, 0.0),
            s = state.longStability.coerceIn(S_MIN, S_MAX),
            sShort = state.shortStability.coerceIn(S_MIN, S_MAX),
            d = state.difficulty.coerceIn(D_MIN, D_MAX)
        )
    }

    /**
     * Fractional days until retrievability falls to [desiredRetention].
     *
     * Same solver as jiten.moe (FsrsHelperV7.NextInterval): Newton's method on log-time
     * starting from the larger stability, steps clamped to +-4, accepted within 1e-3 of the
     * target, otherwise a bisection.
     */
    fun interval(state: MemoryState, desiredRetention: Double): Double {
        val retention = desiredRetention.coerceIn(DESIRED_RETENTION_MIN, DESIRED_RETENTION_MAX)
        if (retention >= DESIRED_RETENTION_MAX) return 0.0

        val clamped = clampState(state)
        val minLogT = ln(MIN_T)
        val maxLogT = ln(S_MAX)
        var logT = ln(max(max(clamped.longStability, clamped.shortStability), MIN_T))

        repeat(NEWTON_ITERATIONS) {
            logT = logT.coerceIn(minLogT, maxLogT)
            val t = exp(logT).coerceIn(MIN_T, S_MAX)
            val (r, derivative) = retrievabilityAndDerivative(t, clamped)
            val slope = min(derivative * t, -1e-12)
            logT -= ((r - retention) / slope).coerceIn(-4.0, 4.0)
            if (!logT.isFinite()) return bisectInterval(clamped, retention)
        }

        val interval = exp(logT).coerceIn(0.0, S_MAX)
        val reached = retrievability(clamped, interval)
        return if (reached.isFinite() && kotlin.math.abs(reached - retention) <= NEWTON_ACCEPT_TOLERANCE) {
            interval
        } else {
            bisectInterval(clamped, retention)
        }
    }

    private fun bisectInterval(state: MemoryState, retention: Double): Double {
        var low = 0.0
        var high = max(max(state.longStability, state.shortStability), 1.0)
        while (retrievability(state, high) > retention && high < S_MAX) {
            high = min(high * 2, S_MAX)
        }
        repeat(BISECTION_ITERATIONS) {
            val mid = (low + high) * 0.5
            if (retrievability(state, mid) > retention) low = mid else high = mid
        }
        return ((low + high) * 0.5).coerceIn(0.0, S_MAX)
    }

    private fun clampState(state: MemoryState) = MemoryState(
        longStability = state.longStability.coerceIn(S_MIN, S_MAX),
        shortStability = state.shortStability.coerceIn(S_MIN, S_MAX),
        difficulty = state.difficulty.coerceIn(D_MIN, D_MAX)
    )

    /** Rescaled retrievability and its time derivative, like jiten.moe. */
    private fun retrievabilityAndDerivative(t: Double, state: MemoryState): Pair<Double, Double> {
        val time = max(t, 0.0)
        val s = max(state.longStability, S_MIN)
        val sFast = max(state.shortStability, S_MIN)
        val d = state.difficulty.coerceIn(D_MIN, D_MAX)

        val decay1 = -(w[23] * sFast.pow(w[33] - 0.3)).coerceIn(0.01, 0.95)
        val factor1 = exp(min(ln(w[25]) / decay1, 60.0)) - 1.0
        val b1 = 1 + factor1 * (time / sFast)
        val r1 = b1.pow(decay1)
        val dr1 = decay1 * b1.pow(decay1 - 1) * factor1 / sFast

        val decay2 = -w[24].coerceIn(0.01, 0.95)
        val factor2 = w[26].pow(1 / decay2) - 1
        val timescale = exp((d - 5) * (w[32] - 0.3))
        val b2 = 1 + factor2 * timescale * (time / s)
        val r2 = b2.pow(decay2)
        val dr2 = decay2 * b2.pow(decay2 - 1) * factor2 * timescale / s

        val weight1 = w[27] * sFast.pow(-w[29])
        val weight2 = w[28] * s.pow(w[30]) * exp((d - 5) * (w[31] - 0.5))
        val weightSum = max(weight1 + weight2, 1e-9)

        val retrievability = (weight1 * r1 + weight2 * r2) / weightSum
        val derivative = (weight1 * dr1 + weight2 * dr2) / weightSum
        return (retrievability * (1 - 2e-5) + 1e-5) to (derivative * (1 - 2e-5))
    }

    private fun shortComponentRecall(t: Double, sShort: Double): Double {
        val decay1 = -(w[23] * sShort.pow(w[33] - 0.3)).coerceIn(0.01, 0.95)
        val factor1 = exp(min(ln(w[25]) / decay1, 60.0)) - 1.0
        return (t / sShort * factor1 + 1.0).pow(decay1)
    }

    private fun retrievabilityInternal(t: Double, s: Double, sShort: Double, d: Double): Double {
        val r1 = shortComponentRecall(t, sShort)

        val decay2 = -w[24].coerceIn(0.01, 0.95)
        val factor2 = w[26].pow(1.0 / decay2) - 1.0
        val dTimescale = exp((d - 5.0) * (w[32] - 0.3))
        val r2 = (t / s * factor2 * dTimescale + 1.0).pow(decay2)

        val weight1 = w[27] * sShort.pow(-w[29])
        val weight2 = w[28] * s.pow(w[30]) * exp((d - 5.0) * (w[31] - 0.5))

        val retention = (weight1 * r1 + weight2 * r2) / (weight1 + weight2)
        return retention * (1.0 - 2e-5) + 1e-5
    }

    // ---------------------------------------------------------------------------------
    // Stability & difficulty
    // ---------------------------------------------------------------------------------

    /**
     * [start] selects the parameter block: 7 for long-term S, 15 for short-term S.
     */
    private fun nextStability(
        lastS: Double,
        lastD: Double,
        r: Double,
        grade: Int,
        start: Int
    ): Double {
        val hardPenalty = if (grade == 2) w[start + 6] else 1.0
        val easyBonus = if (grade == 4) w[start + 7] else 1.0

        val newSFail = w[start + 3] *
                ((lastS + 1.0).pow(w[start + 4]) - 1.0) *
                exp((1.0 - r) * w[start + 5])
        val postLapseStability = min(lastS, newSFail)

        if (grade == 1) return postLapseStability

        val stabilityIncrease = exp(w[start] - 1.5) *
                (11.0 - lastD) *
                lastS.pow(-w[start + 1]) *
                (exp((1.0 - r) * w[start + 2]) - 1.0) *
                hardPenalty *
                easyBonus + 1.0
        return max(postLapseStability, lastS * stabilityIncrease)
    }

    private fun initialDifficulty(grade: Int): Double {
        return w[4] - exp(w[5] * (grade - 1)) + 1
    }

    private fun nextDifficulty(lastD: Double, grade: Int, retention: Double): Double {
        var deltaD = -w[6] * (grade - 3)
        if (grade == 1) {
            // Surprise-weighted lapse
            deltaD *= (retention + 0.1)
        }
        val newD = lastD + deltaD * (10.0 - lastD) / 9.0
        val reverted = 0.01 * initialDifficulty(4) + 0.99 * newD
        return reverted.coerceIn(D_MIN, D_MAX)
    }

    companion object {

        const val PARAMETERS_COUNT = 34

        const val S_MIN = 0.0001
        const val S_MAX = 36500.0
        const val D_MIN = 1.0
        const val D_MAX = 10.0

        private const val LONG_BLOCK = 7
        private const val SHORT_BLOCK = 15

        private const val MIN_T = 1.0 / 86_400.0
        private const val NEWTON_ITERATIONS = 7
        private const val BISECTION_ITERATIONS = 50
        private const val NEWTON_ACCEPT_TOLERANCE = 1e-3
        private const val DESIRED_RETENTION_MIN = 0.0001
        private const val DESIRED_RETENTION_MAX = 0.9999

        /** Default FSRS-7 parameters (srs-benchmark models/fsrs_v7.py init_w). */
        val DEFAULT_PARAMETERS: List<Double> = listOf(
            // Initial stability
            0.1104, 2.2395, 3.9221, 11.7841,
            // Difficulty
            6.1686, 0.6457, 3.6807,
            // Long-term stability
            1.9795, 0.0, 1.3826, 0.7024, 0.5999, 0.8146, 0.6398, 1.0,
            // Short-term stability
            1.3207, 0.6707, 3.8668, 0.4416, 0.0934, 1.8631, 0.6162, 1.0869,
            // Forgetting curve
            0.1567, 0.0801, 0.2421, 0.9464, 0.1433, 0.7145, 0.0, 0.5667, 0.3734, 0.5333,
            0.3048
        )

        private val CLIP_LO = doubleArrayOf(
            0.0001, 0.0001, 0.0001, 0.0001, 1.0, 0.001, 0.1, 0.0, 0.0, 0.3, 0.01, 0.1, 0.0,
            0.0, 1.0, 0.0, 0.0, 0.5, 0.001, 0.001, 0.0, 0.0, 1.0, 0.01, 0.01, 0.2, 0.5, 0.01,
            0.1, 0.0, 0.1, 0.0, 0.0, 0.0
        )

        private val CLIP_HI = doubleArrayOf(
            50.0, 100.0, 100.0, 100.0, 10.0, 4.0, 4.0, 4.0, 1.2, 3.0, 1.5, 1.0, 3.5, 1.0,
            7.0, 4.0, 2.0, 6.0, 1.5, 1.0, 5.0, 1.0, 7.0, 0.25, 0.95, 0.85, 0.99, 1.0, 1.0,
            0.9, 1.1, 1.0, 0.6, 0.6
        )

        /** Applies the same parameter clamps as the reference FSRS7ParameterClipper. */
        fun clip(parameters: List<Double>): DoubleArray {
            require(parameters.size == PARAMETERS_COUNT) {
                "FSRS-7 expects $PARAMETERS_COUNT parameters, got ${parameters.size}"
            }
            val w = DoubleArray(PARAMETERS_COUNT) { parameters[it].coerceIn(CLIP_LO[it], CLIP_HI[it]) }
            w[1] = max(w[1], w[0])
            w[2] = max(w[2], w[1])
            w[3] = max(w[3], w[2])
            w[26] = max(w[26], w[25])
            return w
        }

    }

}
