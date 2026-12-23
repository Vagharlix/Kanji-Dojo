package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.stats

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import ua.syt0r.kanji.core.srs.LetterPracticeType
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.srs.StudyCalendar
import ua.syt0r.kanji.core.srs.VocabPracticeType
import ua.syt0r.kanji.core.srs.fsrs.Fsrs7
import ua.syt0r.kanji.core.srs.fsrs.FsrsCard
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardParams
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus
import ua.syt0r.kanji.core.srs.fsrs.logsByCard
import ua.syt0r.kanji.core.srs.fsrs.predictions
import ua.syt0r.kanji.core.srs.fsrs.retrievability
import ua.syt0r.kanji.core.srs.fsrs.splitAtResets
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem
import kotlin.time.Duration.Companion.days
import kotlin.time.DurationUnit

/**
 * Computes FSRS based statistics (true retention, forecast, memory state distributions)
 * from review history and current card states. Pure logic, no IO.
 */
class FsrsStatsCalculator(
    private val fsrs: Fsrs7 = Fsrs7()
) {

    class Input(
        val reviews: List<ReviewHistoryItem>,
        val cards: Map<SrsCardKey, FsrsCard>,
        val now: Instant,
        val calendar: StudyCalendar,
        val desiredRetention: Double,
        /** Progress reset times per card; each reset starts a new learning sequence */
        val resets: Map<SrsCardKey, List<Instant>> = emptyMap()
    ) {
        val today: LocalDate = calendar.date(now)
    }

    private class CountedReview(
        val practiceType: Long,
        val date: LocalDate,
        val elapsedDays: Double,
        val passed: Boolean,
        val predicted: Double
    )

    fun calculate(input: Input): Map<StatsFilter, FsrsStats> {
        val countedReviews = countedReviews(input)
        return StatsFilter.entries.associateWith { filter ->
            val matches = filter.predicate()
            calculateForFilter(
                input = input,
                cards = input.cards.filterKeys { matches(it.practiceType) },
                countedReviews = countedReviews.filter { matches(it.practiceType) }
            )
        }
    }

    fun heatmap(
        reviews: List<ReviewHistoryItem>,
        today: LocalDate,
        calendar: StudyCalendar
    ): HeatmapSummary {
        val dateToCount = reviews.groupingBy { calendar.date(it.timestamp) }.eachCount()
        if (dateToCount.isEmpty()) {
            return HeatmapSummary(emptyMap(), 0, 0.0, 0, 0)
        }

        val studiedDates = dateToCount.keys.sorted()
        val firstDate = studiedDates.first()
        val totalDays = (firstDate.daysUntil(today) + 1).coerceAtLeast(1)

        var longest = 0
        var running = 0
        var previous: LocalDate? = null
        studiedDates.forEach { date ->
            running = if (previous != null && previous!!.plus(1, DateTimeUnit.DAY) == date) {
                running + 1
            } else 1
            longest = maxOf(longest, running)
            previous = date
        }

        // Streak continues through today even if today's reviews aren't done yet
        var current = 0
        var cursor = if (dateToCount.containsKey(today)) today else today.minus(1, DateTimeUnit.DAY)
        while (dateToCount.containsKey(cursor)) {
            current++
            cursor = cursor.minus(1, DateTimeUnit.DAY)
        }

        return HeatmapSummary(
            dateToReviewCount = dateToCount,
            dailyAverage = (reviews.size.toDouble() / studiedDates.size).let { kotlin.math.round(it).toInt() },
            daysLearnedRatio = studiedDates.size.toDouble() / totalDays,
            longestStreak = longest,
            currentStreak = current
        )
    }

    /**
     * Reviews that count for true retention: every review of a card except its first one,
     * and only the first review on a given day (same-day repeats are excluded).
     */
    private fun countedReviews(input: Input): List<CountedReview> =
        input.reviews.logsByCard().flatMap { (key, logs) ->
            splitAtResets(logs, input.resets[key].orEmpty())
                .flatMap { fsrs.predictions(it) }
                .mapNotNull { (log, previousReview, retrievability) ->
                    val date = input.calendar.date(log.timestamp)
                    if (input.calendar.date(previousReview) == date) return@mapNotNull null
                    CountedReview(
                        practiceType = key.practiceType,
                        date = date,
                        elapsedDays = (log.timestamp - previousReview).toDouble(DurationUnit.DAYS),
                        passed = log.grade > 1,
                        predicted = retrievability
                    )
                }
        }

    private fun calculateForFilter(
        input: Input,
        cards: Map<SrsCardKey, FsrsCard>,
        countedReviews: List<CountedReview>
    ): FsrsStats {
        val reviewedCards = cards.values.mapNotNull { card ->
            (card.params as? FsrsCardParams.Existing)?.let { card to it }
        }

        val retrievabilities = reviewedCards.map { (_, params) ->
            fsrs.retrievability(params, input.now).coerceIn(0.0, 1.0)
        }

        // Learning by state: review intervals can be shorter than a day with FSRS-7
        fun FsrsCard.isLearning() = status == FsrsCardStatus.Learning ||
                status == FsrsCardStatus.Relearning
        val cardCounts = CardCounts(
            learning = reviewedCards.count { (card, _) -> card.isLearning() },
            young = reviewedCards.count { (card, _) ->
                !card.isLearning() && card.interval < MATURE_DAYS.days
            },
            mature = reviewedCards.count { (card, _) ->
                !card.isLearning() && card.interval >= MATURE_DAYS.days
            }
        )

        var overdue = 0
        val forecast = IntArray(FORECAST_DAYS)
        reviewedCards.forEach { (card, params) ->
            val dueDate = input.calendar.date(params.reviewTime + card.interval)
            val dayIndex = input.today.daysUntil(dueDate)
            if (dayIndex < 0) overdue++
            val index = dayIndex.coerceAtLeast(0)
            if (index < forecast.size) forecast[index]++
        }

        val stabilityDistribution = StabilityBucket.entries.associateWith { 0 }.toMutableMap()
        reviewedCards.forEach { (_, params) ->
            val bucket = stabilityBucket(params.stability)
            stabilityDistribution[bucket] = stabilityDistribution.getValue(bucket) + 1
        }

        val difficultyDistribution = IntArray(10)
        reviewedCards.forEach { (_, params) ->
            difficultyDistribution[bucketIndex(normalizedDifficulty(params.difficulty))]++
        }

        val retrievabilityDistribution = IntArray(10)
        retrievabilities.forEach { retrievabilityDistribution[bucketIndex(it)]++ }

        return FsrsStats(
            desiredRetention = input.desiredRetention,
            cardCounts = cardCounts,
            averageRetrievability = retrievabilities.takeIf { it.isNotEmpty() }?.average(),
            estimatedKnown = retrievabilities.sum(),
            averageStability = reviewedCards.takeIf { it.isNotEmpty() }
                ?.map { it.second.stability }?.average(),
            averageDifficulty = reviewedCards.takeIf { it.isNotEmpty() }
                ?.map { normalizedDifficulty(it.second.difficulty) }?.average(),
            trueRetention = RetentionPeriod.entries.map { period ->
                trueRetentionRow(period, input.today, countedReviews)
            },
            overdue = overdue,
            forecast = forecast.toList(),
            stabilityDistribution = stabilityDistribution,
            difficultyDistribution = difficultyDistribution.toList(),
            retrievabilityDistribution = retrievabilityDistribution.toList()
        )
    }

    private fun trueRetentionRow(
        period: RetentionPeriod,
        today: LocalDate,
        reviews: List<CountedReview>
    ): TrueRetentionRow {
        val range: (LocalDate) -> Boolean = when (period) {
            RetentionPeriod.Today -> { date -> date == today }
            RetentionPeriod.Yesterday -> { date -> date == today.minus(1, DateTimeUnit.DAY) }
            RetentionPeriod.Week -> lastDays(today, 7)
            RetentionPeriod.Month -> lastDays(today, 30)
            RetentionPeriod.Year -> lastDays(today, 365)
            RetentionPeriod.AllTime -> { _ -> true }
        }
        val periodReviews = reviews.filter { range(it.date) }
        val (young, mature) = periodReviews.partition { it.elapsedDays < MATURE_DAYS }
        return TrueRetentionRow(
            period = period,
            young = young.toPassFail(),
            mature = mature.toPassFail(),
            predicted = periodReviews.takeIf { it.isNotEmpty() }?.map { it.predicted }?.average()
        )
    }

    private fun lastDays(today: LocalDate, days: Int): (LocalDate) -> Boolean {
        val start = today.minus(days - 1, DateTimeUnit.DAY)
        return { date -> date >= start && date <= today }
    }

    private fun List<CountedReview>.toPassFail() = PassFail(
        passed = count { it.passed },
        failed = count { !it.passed }
    )

    private fun StatsFilter.predicate(): (Long) -> Boolean = when (this) {
        StatsFilter.All -> { _ -> true }
        StatsFilter.Letters -> { type -> type in LetterPracticeType.srsPracticeTypeValues }
        StatsFilter.Words -> { type -> type in VocabPracticeType.srsPracticeTypeValues }
    }

    private fun stabilityBucket(stabilityDays: Double): StabilityBucket = when {
        stabilityDays < 1 -> StabilityBucket.LessThanDay
        stabilityDays < 7 -> StabilityBucket.Week
        stabilityDays < 21 -> StabilityBucket.ThreeWeeks
        stabilityDays < 90 -> StabilityBucket.ThreeMonths
        stabilityDays < 365 -> StabilityBucket.Year
        else -> StabilityBucket.MoreThanYear
    }

    /** Maps FSRS difficulty (1..10) to 0..1. */
    private fun normalizedDifficulty(difficulty: Double): Double {
        return ((difficulty - Fsrs7.D_MIN) / (Fsrs7.D_MAX - Fsrs7.D_MIN)).coerceIn(0.0, 1.0)
    }

    private fun bucketIndex(value: Double): Int = (value * 10).toInt().coerceIn(0, 9)

    companion object {
        const val MATURE_DAYS = 21
        private const val FORECAST_DAYS = 30
    }

}
