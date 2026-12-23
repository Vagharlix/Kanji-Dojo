package ua.syt0r.kanji.core.srs.fsrs

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Chooses the day of a review around its ideal interval, so that cards don't move in groups.
 * Origine de ces calculs et licence : THIRD_PARTY_NOTICES.md.
 */
interface ReviewFuzz {

    /** @return whole days, from [minimum] to [maximum] */
    fun days(interval: Double, minimum: Int, maximum: Int): Int

    /** Ideal intervals, only rounded */
    object None : ReviewFuzz {
        override fun days(interval: Double, minimum: Int, maximum: Int): Int =
            interval.roundToInt().coerceIn(min(minimum, maximum), maximum)
    }

    /**
     * Fuzz and load balancer. The result only depends on [seed] and on the other cards,
     * so that the interval shown on a button is the one that the card gets.
     * @param load number of reviews due in some days, null to ignore it
     */
    class Seeded(private val seed: Long, private val load: ((Int) -> Int)?) : ReviewFuzz {

        override fun days(interval: Double, minimum: Int, maximum: Int): Int {
            val random = Random(seed)
            val lowest = min(minimum, maximum)
            val (first, last) = bounds(interval, lowest, maximum)

            val isBalanced = load != null &&
                    interval <= MAX_BALANCED_INTERVAL && lowest <= MAX_BALANCED_INTERVAL
            if (!isBalanced) {
                return floor(first + random.nextDouble() * (1 + last - first)).toInt()
            }

            // Quiet and close days are more likely
            val weights = (first..last).map { days ->
                val reviews = load!!(days)
                if (reviews == 0) 1.0 else reviews.toDouble().pow(-2.15) * days.toDouble().pow(-3)
            }
            var position = random.nextDouble() * weights.sum()
            weights.forEachIndexed { index, weight ->
                position -= weight
                if (position < 0) return first + index
            }
            return last
        }

    }

    companion object {

        private const val MAX_BALANCED_INTERVAL = 90

        /** Days between which a review may be moved */
        internal fun bounds(interval: Double, minimum: Int, maximum: Int): Pair<Int, Int> {
            val ideal = interval.coerceIn(minimum.toDouble(), maximum.toDouble())
            val delta = delta(ideal)
            val first = (ideal - delta).roundToInt().coerceIn(minimum, maximum)
            val last = (ideal + delta).roundToInt().coerceIn(minimum, maximum)
            return if (first == last && last in 3 until maximum) first to last + 1
            else first to last
        }

        private fun delta(interval: Double): Double {
            if (interval < 2.5) return 0.0
            fun part(start: Double, end: Double, factor: Double) =
                factor * max(min(interval, end) - start, 0.0)
            return 1.0 + part(2.5, 7.0, 0.15) + part(7.0, 20.0, 0.1) +
                    part(20.0, Double.POSITIVE_INFINITY, 0.05)
        }

        /**
         * Smallest interval after a successful review, so that the fuzz alone never makes the
         * intervals of a card shrink.
         */
        internal fun minimumAfterSuccess(interval: Double, previous: Int, maximum: Int): Int {
            val (_, last) = bounds(interval, 1, maximum)
            return when {
                interval.roundToInt() > previous -> previous + 1
                previous <= last -> previous
                else -> 0
            }
        }

    }

}
