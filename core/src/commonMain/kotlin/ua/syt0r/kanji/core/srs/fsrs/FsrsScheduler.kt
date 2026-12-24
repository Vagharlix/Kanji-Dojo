package ua.syt0r.kanji.core.srs.fsrs

import kotlinx.datetime.Instant
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Learning
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.New
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Relearning
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Review
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Again
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Good
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Hard
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit

const val DEFAULT_DESIRED_RETENTION = 0.9
const val MIN_DESIRED_RETENTION = 0.70
const val MAX_DESIRED_RETENTION = 0.99

// With the default FSRS-7 parameters intervals explode below ~85% (a new card answered
// Good would wait months) and collapse to seconds above ~97%; the UI warns outside this range
const val RECOMMENDED_MIN_DESIRED_RETENTION = 0.85
const val RECOMMENDED_MAX_DESIRED_RETENTION = 0.97

interface FsrsScheduler {

    /**
     * @param modelIntervals ideal intervals in days for each answer, from Again to Easy, given by
     * another model than FSRS. FSRS memory states are updated in any case.
     * @param isRepeatedToday the card was already answered today: failing it again isn't
     * another lapse
     */
    fun schedule(
        card: FsrsCard,
        reviewTime: Instant,
        desiredRetention: Double = DEFAULT_DESIRED_RETENTION,
        modelIntervals: List<Double>? = null,
        isRepeatedToday: Boolean = false
    ): FsrsAnswers

}

/**
 * Turns memory states into intervals. Origine de ces règles et licence : THIRD_PARTY_NOTICES.md.
 *
 * - New, learning and relearning cards follow the steps. Again goes back to the first one, Hard
 *   repeats the current one (on the first one: halfway to the second, or 1.5x a single one),
 *   Good moves to the next one and Easy skips them.
 * - Without a step left, the interval comes from the model. Below half a day it's kept as it is
 *   and the card stays in learning ([sameDayIntervals]), otherwise it's a number of days.
 * - Good is always longer than Hard, and Easy longer than Good, by at least a day.
 * - Days are fuzzed ([fuzz]) but the interval of a card that keeps being remembered doesn't
 *   shrink because of it.
 */
class DefaultFsrsScheduler(
    private val fsrs: Fsrs7 = Fsrs7(),
    private val maxInterval: Duration = 36500.days,
    private val learningSteps: List<Duration> = emptyList(),
    private val relearningSteps: List<Duration> = emptyList(),
    private val sameDayIntervals: Boolean = true,
    private val fuzz: ReviewFuzz = ReviewFuzz.None
) : FsrsScheduler {

    private val maxDays = maxInterval.inWholeDays.toInt().coerceAtLeast(1)

    override fun schedule(
        card: FsrsCard,
        reviewTime: Instant,
        desiredRetention: Double,
        modelIntervals: List<Double>?,
        isRepeatedToday: Boolean
    ): FsrsAnswers {
        val retention = desiredRetention.coerceIn(MIN_DESIRED_RETENTION, MAX_DESIRED_RETENTION)
        val states = FsrsReviewRating.entries.map { nextMemoryState(card, it, reviewTime) }
        val stepDelays = FsrsReviewRating.entries.map { stepAfter(card, it) }
        val intervals = intervals(
            ideal = FsrsReviewRating.entries.mapIndexed { index, _ ->
                when {
                    stepDelays[index] != null -> null
                    else -> modelIntervals?.get(index) ?: fsrs.interval(states[index], retention)
                }
            },
            previousDays = when (card.status) {
                Review -> card.interval.toDouble(DurationUnit.DAYS).roundToInt()
                else -> null
            }
        )

        val answers = FsrsReviewRating.entries.mapIndexed { index, rating ->
            val state = states[index]
            val step = stepDelays[index]
            val interval = step?.delay ?: intervals[index]!!
            val isLapse = rating == Again && card.status == Review && !isRepeatedToday
            FsrsCard(
                status = when {
                    step == null && interval >= 1.days -> Review
                    card.status == Review || card.status == Relearning -> Relearning
                    else -> Learning
                },
                params = FsrsCardParams.Existing(
                    difficulty = state.difficulty,
                    stability = state.longStability,
                    shortStability = state.shortStability,
                    reviewTime = reviewTime
                ),
                interval = interval,
                lapses = if (isLapse) card.lapses + 1 else card.lapses,
                repeats = card.repeats + 1,
                step = when {
                    step != null -> step.index
                    interval >= 1.days -> 0
                    else -> NO_STEP_LEFT
                }
            )
        }
        return FsrsAnswers(answers[0], answers[1], answers[2], answers[3])
    }

    private fun nextMemoryState(
        card: FsrsCard,
        rating: FsrsReviewRating,
        reviewTime: Instant
    ): Fsrs7.MemoryState = when (val params = card.params) {
        FsrsCardParams.New -> fsrs.initialState(rating)
        is FsrsCardParams.Existing -> {
            val elapsedDays = (reviewTime - params.reviewTime)
                .toDouble(DurationUnit.DAYS)
                .coerceAtLeast(0.0)
            fsrs.nextState(params.memoryState, elapsedDays, rating)
        }
    }

    private class Step(val index: Int, val delay: Duration)

    /** Null when the interval has to come from the model. */
    private fun stepAfter(card: FsrsCard, rating: FsrsReviewRating): Step? {
        val steps = when (card.status) {
            New, Learning -> learningSteps
            Review, Relearning -> relearningSteps
        }
        if (steps.isEmpty()) return null
        if (rating == Again) return Step(0, steps[0])
        if (card.status == Review) return null

        val current = if (card.status == New) 0 else card.step.coerceAtLeast(0)
        if (current > steps.lastIndex) return null
        return when (rating) {
            Hard -> Step(current, if (current == 0) hardOnFirstStep(steps) else steps[current])
            Good -> steps.getOrNull(current + 1)?.let { Step(current + 1, it) }
            else -> null
        }
    }

    private fun hardOnFirstStep(steps: List<Duration>): Duration {
        val delay = steps.getOrNull(1)
            ?.let { (steps[0] + it) / 2 }
            ?: minOf(steps[0] * 1.5, steps[0] + 1.days)
        return if (delay > 1.days) delay.toDouble(DurationUnit.DAYS).roundToInt().days else delay
    }

    /**
     * @param ideal days from Again to Easy, null for the answers that follow a step
     * @param previousDays current interval of a review card, null for the other ones
     */
    internal fun intervals(ideal: List<Double?>, previousDays: Int?): List<Duration?> {
        var longestDelay = Duration.ZERO
        var longestDays = 0
        return ideal.mapIndexed { index, interval ->
            if (interval == null) return@mapIndexed null

            if (sameDayIntervals && interval < LONGEST_SAME_DAY_INTERVAL) {
                val seconds = (interval * SECONDS_PER_DAY).toLong().coerceAtLeast(1).seconds
                longestDelay = maxOf(longestDelay, seconds)
                return@mapIndexed longestDelay
            }

            val minimum = (longestDays + 1).coerceAtMost(maxDays)
            val days = when {
                previousDays == null ->
                    fuzz.days(interval.roundToInt().coerceAtLeast(1).toDouble(), minimum, maxDays)

                index == 0 -> interval.coerceIn(minimum.toDouble(), maxDays.toDouble()).roundToInt()
                else -> fuzz.days(
                    interval = interval,
                    minimum = ReviewFuzz.minimumAfterSuccess(interval, previousDays, maxDays)
                        .coerceIn(minimum, maxDays),
                    maximum = maxDays
                )
            }
            longestDays = days
            days.days
        }
    }

    companion object {

        /** Step of a learning card whose interval came from the model */
        const val NO_STEP_LEFT = 1000

        private const val LONGEST_SAME_DAY_INTERVAL = 0.5
        private const val SECONDS_PER_DAY = 86_400.0

    }

}

/** Retrievability of a reviewed card at [time] according to FSRS-7. */
fun Fsrs7.retrievability(params: FsrsCardParams.Existing, time: Instant): Double {
    val elapsedDays = (time - params.reviewTime).toDouble(DurationUnit.DAYS)
    return retrievability(params.memoryState, elapsedDays)
}
