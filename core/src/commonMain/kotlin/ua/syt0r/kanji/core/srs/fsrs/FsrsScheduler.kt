package ua.syt0r.kanji.core.srs.fsrs

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Learning
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.New
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Relearning
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Review
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Again
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Easy
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Good
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Hard
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.DurationUnit

const val DEFAULT_DESIRED_RETENTION = 0.9
const val MIN_DESIRED_RETENTION = 0.70
const val MAX_DESIRED_RETENTION = 0.99

// With the default FSRS-7 parameters intervals explode below ~85% (a new card answered
// Good would wait months) and collapse to seconds above ~97%; the UI warns outside this range
const val RECOMMENDED_MIN_DESIRED_RETENTION = 0.85
const val RECOMMENDED_MAX_DESIRED_RETENTION = 0.97

interface FsrsScheduler {

    fun newCard(): FsrsCard

    fun schedule(
        card: FsrsCard,
        reviewTime: Instant,
        desiredRetention: Double = DEFAULT_DESIRED_RETENTION
    ): FsrsAnswers

}

/** How review intervals of 3 days and more are randomised (jiten.moe fuzz). */
sealed interface FsrsFuzz {

    /** No fuzz: the exact FSRS interval. */
    data object None : FsrsFuzz

    /** A uniformly random day within the fuzz window. */
    class Random(val random: kotlin.random.Random = kotlin.random.Random.Default) : FsrsFuzz

    /**
     * Load balancing: the least loaded day within the fuzz window, ties going to the day
     * closest to the exact interval. [load] gives the number of reviews already scheduled
     * for a local day.
     */
    class Balanced(
        val load: (LocalDate) -> Int,
        val timeZone: TimeZone = TimeZone.currentSystemDefault()
    ) : FsrsFuzz

}

/**
 * Schedules cards exactly like jiten.moe (Jiten.Core FsrsScheduler, FSRS-7):
 *
 * - New cards are learning cards at step 0. Again goes back to the first step, Hard repeats
 *   the current step (on the first one: 1.5x a single step, or halfway between the first
 *   two), Good moves to the next step and graduates after the last one, Easy graduates.
 *   Without steps a card graduates on any answer.
 * - A review card answered Again goes through the relearning steps (or, without them, stays
 *   a review card); any other answer keeps it a review card.
 * - Graduating and review intervals are FSRS-7's exact intervals in fractional days (at least
 *   one minute, at most [maxInterval]), with [minimumReviewInterval] as a floor (one day with
 *   day boundary scheduling). Review intervals of 3 days and more are fuzzed ([fuzz]).
 * - Memory states are updated by FSRS-7 on every review, with fractional elapsed time.
 */
class DefaultFsrsScheduler(
    private val fsrs: Fsrs7 = Fsrs7(),
    private val maxInterval: Duration = 36500.days,
    private val learningSteps: List<Duration> = emptyList(),
    private val relearningSteps: List<Duration> = emptyList(),
    private val minimumReviewInterval: Duration = Duration.ZERO,
    private val fuzz: FsrsFuzz = FsrsFuzz.None
) : FsrsScheduler {

    override fun newCard() = FsrsCard(
        status = New,
        params = FsrsCardParams.New,
        interval = Duration.ZERO,
        lapses = 0,
        repeats = 0
    )

    override fun schedule(
        card: FsrsCard,
        reviewTime: Instant,
        desiredRetention: Double
    ): FsrsAnswers {
        val retention = desiredRetention.coerceIn(MIN_DESIRED_RETENTION, MAX_DESIRED_RETENTION)
        val answers = FsrsReviewRating.entries.associateWith { rating ->
            review(card, rating, reviewTime, retention)
        }
        return FsrsAnswers(
            again = answers.getValue(Again).card,
            hard = answers.getValue(Hard).card,
            good = answers.getValue(Good).card,
            easy = answers.getValue(Easy).card,
            previewIntervals = answers.mapValues { it.value.previewInterval }
        )
    }

    private class Outcome(val card: FsrsCard, val previewInterval: Duration)

    private fun review(
        card: FsrsCard,
        rating: FsrsReviewRating,
        reviewTime: Instant,
        retention: Double
    ): Outcome {
        val state = when (val params = card.params) {
            FsrsCardParams.New -> fsrs.initialState(rating)
            is FsrsCardParams.Existing -> {
                val elapsedDays = (reviewTime - params.reviewTime)
                    .toDouble(DurationUnit.DAYS)
                    .coerceAtLeast(0.0)
                fsrs.nextState(params.memoryState, elapsedDays, rating)
            }
        }

        // A new card is a learning card at its first step
        val transition = when (card.status) {
            New -> stepsTransition(Learning, 0, learningSteps, rating, state, retention)
            Learning -> stepsTransition(Learning, card.step, learningSteps, rating, state, retention)
            Relearning -> stepsTransition(Relearning, card.step, relearningSteps, rating, state, retention)
            Review -> when {
                rating == Again && relearningSteps.isNotEmpty() ->
                    Transition(relearningSteps[0], Relearning, 0)

                else -> Transition(reviewInterval(state, retention), Review, 0)
            }
        }

        val interval = when (transition.status) {
            Review -> applyFuzz(transition.interval, reviewTime)
            else -> transition.interval
        }

        val isLapse = rating == Again && card.status == Review
        val updatedCard = FsrsCard(
            status = transition.status,
            params = FsrsCardParams.Existing(
                difficulty = state.difficulty,
                stability = state.longStability,
                shortStability = state.shortStability,
                reviewTime = reviewTime
            ),
            interval = interval,
            lapses = if (isLapse) card.lapses + 1 else card.lapses,
            repeats = card.repeats + 1,
            step = transition.step
        )
        return Outcome(updatedCard, previewInterval = transition.interval)
    }

    private class Transition(val interval: Duration, val status: FsrsCardStatus, val step: Int)

    /** Jiten CalculateLearningInterval / CalculateRelearningInterval. */
    private fun stepsTransition(
        status: FsrsCardStatus,
        currentStep: Int,
        steps: List<Duration>,
        rating: FsrsReviewRating,
        state: Fsrs7.MemoryState,
        retention: Double
    ): Transition {
        fun graduate() = Transition(reviewInterval(state, retention), Review, 0)

        if (steps.isEmpty() || (currentStep >= steps.size && rating != Again)) return graduate()

        val step = currentStep.coerceAtLeast(0)
        return when (rating) {
            Again -> Transition(steps[0], status, 0)
            Hard -> Transition(hardDelay(steps, step), status, step)
            Good -> when {
                step + 1 >= steps.size -> graduate()
                else -> Transition(steps[step + 1], status, step + 1)
            }

            Easy -> graduate()
        }
    }

    /** Jiten HandleHardRating. */
    private fun hardDelay(steps: List<Duration>, step: Int): Duration = when {
        step == 0 && steps.size == 1 -> steps[0] * 1.5
        step == 0 -> (steps[0] + steps[1]) / 2
        else -> steps[step.coerceAtMost(steps.lastIndex)]
    }

    /** Jiten NextIntervalDays: exact fractional days, at least a minute, capped, floored. */
    private fun reviewInterval(state: Fsrs7.MemoryState, retention: Double): Duration {
        val maxDays = maxInterval.toDouble(DurationUnit.DAYS)
        val minDays = minimumReviewInterval.toDouble(DurationUnit.DAYS)
        val days = max(
            fsrs.interval(state, retention).coerceIn(MIN_REVIEW_INTERVAL_DAYS, maxDays),
            minDays
        )
        return (days * MILLIS_PER_DAY).roundToLong().milliseconds
    }

    /** Jiten FsrsHelper.ApplyFuzzing: whole days are fuzzed, the fraction of a day is kept. */
    private fun applyFuzz(interval: Duration, reviewTime: Instant): Duration {
        if (fuzz == FsrsFuzz.None) return interval
        val intervalDays = interval.inWholeDays.toInt()
        if (intervalDays < 2.5) return interval

        val dayFraction = interval - intervalDays.days
        val maxDays = maxInterval.inWholeDays.toInt()
        val (minFuzz, maxFuzz) = fuzzRange(intervalDays, maxDays)

        val days = when (fuzz) {
            is FsrsFuzz.Random -> fuzz.random.nextInt(minFuzz, maxFuzz + 1)
            is FsrsFuzz.Balanced -> {
                val anchor = reviewTime + dayFraction
                var bestDays = intervalDays
                var bestCost = Double.MAX_VALUE
                var bestDistance = Int.MAX_VALUE
                for (candidate in minFuzz..maxFuzz) {
                    val day = (anchor + candidate.days).toLocalDateTime(fuzz.timeZone).date
                    val cost = (fuzz.load(day) + 1).toDouble()
                    val distance = abs(candidate - intervalDays)
                    if (cost < bestCost - COST_EPSILON ||
                        (abs(cost - bestCost) <= COST_EPSILON && distance < bestDistance)
                    ) {
                        bestCost = cost
                        bestDistance = distance
                        bestDays = candidate
                    }
                }
                bestDays
            }

            FsrsFuzz.None -> intervalDays
        }
        return minOf(days.days + dayFraction, maxInterval)
    }

    companion object {

        /** Jiten MinReviewIntervalDays: never due again the instant it was answered. */
        private const val MIN_REVIEW_INTERVAL_DAYS = 1.0 / 1_440.0
        private const val MILLIS_PER_DAY = 86_400_000.0
        private const val COST_EPSILON = 1e-9

        /** Jiten FsrsConstants.FuzzRanges: (start, end, factor) in days. */
        private val FUZZ_RANGES = listOf(
            Triple(2.5, 7.0, 0.15),
            Triple(7.0, 20.0, 0.1),
            Triple(20.0, Double.POSITIVE_INFINITY, 0.05)
        )

        /** Jiten GetFuzzRange; C# Math.Round rounds half to even, like kotlin.math.round. */
        internal fun fuzzRange(intervalDays: Int, maximumInterval: Int): Pair<Int, Int> {
            var delta = 1.0
            FUZZ_RANGES.forEach { (start, end, factor) ->
                delta += factor * max(min(intervalDays.toDouble(), end) - start, 0.0)
            }
            var minInterval = max(2, round(intervalDays - delta).toInt())
            val maxInterval = min(round(intervalDays + delta).toInt(), maximumInterval)
            minInterval = min(minInterval, maxInterval)
            return minInterval to maxInterval
        }

    }

}

/** Retrievability of a reviewed card at [time] according to FSRS-7. */
fun Fsrs7.retrievability(params: FsrsCardParams.Existing, time: Instant): Double {
    val elapsedDays = (time - params.reviewTime).toDouble(DurationUnit.DAYS)
    return retrievability(params.memoryState, elapsedDays)
}
