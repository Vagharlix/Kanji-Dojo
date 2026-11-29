import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import ua.syt0r.kanji.core.srs.fsrs.DefaultFsrsScheduler
import ua.syt0r.kanji.core.srs.fsrs.Fsrs7
import ua.syt0r.kanji.core.srs.fsrs.FsrsAnswers
import ua.syt0r.kanji.core.srs.fsrs.FsrsCard
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardParams
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus
import ua.syt0r.kanji.core.srs.fsrs.FsrsFuzz
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Again
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Easy
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Good
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Hard
import ua.syt0r.kanji.core.srs.fsrs.FsrsSteps
import kotlin.math.abs
import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit

/**
 * The scheduling behaviour of jiten.moe, ported from its own tests
 * (Sirush/Jiten: Jiten.Tests/FsrsSchedulerV7Tests.cs and FsrsTests.cs).
 */
class JitenConformanceTest {

    private val fsrs = Fsrs7()
    private val start: Instant = LocalDateTime(2026, 3, 1, 9, 0).toInstant(TimeZone.UTC)
    private val utc = TimeZone.UTC

    private fun scheduler(
        learningSteps: List<Duration> = listOf(10.minutes),
        relearningSteps: List<Duration> = listOf(10.minutes),
        minimumReviewInterval: Duration = Duration.ZERO,
        fuzz: FsrsFuzz = FsrsFuzz.None
    ) = DefaultFsrsScheduler(
        fsrs = fsrs,
        learningSteps = learningSteps,
        relearningSteps = relearningSteps,
        minimumReviewInterval = minimumReviewInterval,
        fuzz = fuzz
    )

    private fun reviewCard(stability: Double, difficulty: Double, fast: Double) = FsrsCard(
        status = FsrsCardStatus.Review,
        params = FsrsCardParams.Existing(difficulty, stability, fast, start),
        interval = 1.days,
        lapses = 0,
        repeats = 1
    )

    private fun FsrsAnswers.get(rating: FsrsReviewRating) = when (rating) {
        Again -> again
        Hard -> hard
        Good -> good
        Easy -> easy
    }

    private fun Duration.days() = toDouble(DurationUnit.DAYS)

    // ---- FsrsSchedulerV7Tests ----

    @Test
    fun reviewsFollowTheModelWithFractionalElapsedTime() {
        val scheduler = scheduler()
        val times = listOf(start, start + 10.minutes, start + 30.hours, start + 5.5.days)
        val ratings = listOf(Again, Good, Good, Hard)

        var card = scheduler.schedule(scheduler.newCard(), times[0]).get(ratings[0])
        var state = fsrs.initialState(ratings[0])
        for (i in 1 until times.size) {
            state = fsrs.nextState(state, (times[i] - times[i - 1]).days(), ratings[i])
            card = scheduler.schedule(card, times[i]).get(ratings[i])
            val params = card.params as FsrsCardParams.Existing
            assertTrue(abs(params.stability - state.longStability) < 1e-12)
            assertTrue(abs(params.shortStability - state.shortStability) < 1e-12)
            assertTrue(abs(params.difficulty - state.difficulty) < 1e-12)
        }
    }

    @Test
    fun reviewIntervalIsTheFractionalSolveOfTheFullState() {
        val updated = scheduler().schedule(reviewCard(12.0, 7.0, 3.0), start + 10.days).good
        val solve = fsrs.interval((updated.params as FsrsCardParams.Existing).memoryState, 0.9)
        assertTrue(abs(updated.interval.days() - solve) < 1e-6)
        assertNotEquals(round(solve), solve)
    }

    @Test
    fun reviewIntervalCanFallUnderADay() {
        val scheduler = scheduler(relearningSteps = emptyList())
        val updated = scheduler.schedule(reviewCard(2.0, 8.0, 1.0), start + 2.days, 0.95).again
        assertTrue(updated.interval >= 1.minutes && updated.interval < 1.days)
    }

    @Test
    fun reviewIntervalNeverFallsUnderAMinute() {
        val scheduler = scheduler(learningSteps = emptyList())
        val updated = scheduler.schedule(scheduler.newCard(), start, 0.99).again
        assertTrue(abs((updated.interval - 1.minutes).inWholeMilliseconds) <= 1)
    }

    @Test
    fun minuteReviewIntervalIsNotAStep() {
        val answers = scheduler().schedule(reviewCard(0.4254, 9.76, 5.0), start + 15.seconds)
        assertTrue(answers.good.interval < 20.minutes)
        assertEquals(FsrsCardStatus.Review, answers.good.status)
        assertEquals(FsrsCardStatus.Review, answers.easy.status)
        assertEquals(FsrsCardStatus.Relearning, answers.again.status)
    }

    @Test
    fun minimumReviewIntervalFloorsReviewGradesButNotSteps() {
        val answers = scheduler(minimumReviewInterval = 1.days)
            .schedule(reviewCard(0.4254, 9.76, 5.0), start + 15.seconds)
        assertEquals(1.days, answers.good.interval)
        assertEquals(1.days, answers.hard.interval)
        assertEquals(10.minutes, answers.again.interval)
    }

    // ---- FsrsTests: learning steps ----

    private val twoSteps = scheduler(learningSteps = listOf(1.minutes, 10.minutes))

    @Test
    fun learningStepsGoodProgressesThroughSteps() {
        var card = twoSteps.schedule(twoSteps.newCard(), start).good
        assertEquals(FsrsCardStatus.Learning, card.status)
        assertEquals(1, card.step)
        assertEquals(10.minutes, card.interval)

        card = twoSteps.schedule(card, start + 10.minutes).good
        assertEquals(FsrsCardStatus.Review, card.status)
        assertTrue(card.interval >= 1.days)
    }

    @Test
    fun learningStepsAgainHardEasy() {
        val answers = twoSteps.schedule(twoSteps.newCard(), start)
        assertEquals(1.minutes, answers.again.interval)
        assertEquals(0, answers.again.step)
        assertEquals(330.seconds, answers.hard.interval) // ~5.5 minutes
        assertEquals(0, answers.hard.step)
        assertEquals(FsrsCardStatus.Review, answers.easy.status)
        assertTrue(answers.easy.interval >= 1.days)
    }

    @Test
    fun noLearningStepsGoesDirectlyToReview() {
        val scheduler = scheduler(learningSteps = emptyList())
        val card = scheduler.schedule(scheduler.newCard(), start).again
        assertEquals(FsrsCardStatus.Review, card.status)
    }

    @Test
    fun relearningSteps() {
        val scheduler = scheduler(relearningSteps = listOf(30.minutes, 1.hours))
        var card = scheduler.schedule(reviewCard(10.0, 5.0, 8.0), start + 10.days).again
        assertEquals(FsrsCardStatus.Relearning, card.status)
        assertEquals(30.minutes, card.interval)
        assertEquals(1, card.lapses)

        card = scheduler.schedule(card, start + 10.days + 30.minutes).good
        assertEquals(FsrsCardStatus.Relearning, card.status)
        assertEquals(1, card.step)
        assertEquals(1.hours, card.interval)

        card = scheduler.schedule(card, start + 10.days + 90.minutes).good
        assertEquals(FsrsCardStatus.Review, card.status)
    }

    @Test
    fun noRelearningStepsStaysInReview() {
        val scheduler = scheduler(relearningSteps = emptyList())
        val card = scheduler.schedule(reviewCard(10.0, 5.0, 8.0), start + 10.days).again
        assertEquals(FsrsCardStatus.Review, card.status)
        assertEquals(1, card.lapses)
    }

    @Test
    fun defaultSingleTenMinuteStepGraduatesOnGood() {
        val scheduler = scheduler()
        val answers = scheduler.schedule(scheduler.newCard(), start)
        assertEquals(FsrsCardStatus.Review, answers.good.status)
        assertEquals(10.minutes, answers.again.interval)
        assertEquals(15.minutes, answers.hard.interval) // 1.5x a single step
    }

    @Test
    fun stepPastShortenedListGraduates() {
        val scheduler = scheduler()
        val card = FsrsCard(
            status = FsrsCardStatus.Learning,
            params = FsrsCardParams.Existing(5.0, 1.0, 1.0, start),
            interval = 10.minutes,
            lapses = 0,
            repeats = 4,
            step = 3
        )
        val answers = scheduler.schedule(card, start + 10.minutes)
        assertEquals(FsrsCardStatus.Review, answers.hard.status)
        assertEquals(FsrsCardStatus.Review, answers.good.status)
    }

    @Test
    fun stepValidation() {
        assertEquals(emptyList(), FsrsSteps.parse(""))
        assertEquals(listOf(10.minutes), FsrsSteps.parse("10"))
        assertEquals(listOf(1.minutes, 10.minutes, 60.minutes, 240.minutes), FsrsSteps.parse("1 10 60 240"))
        assertNull(FsrsSteps.parse("10 5"))          // must increase
        assertNull(FsrsSteps.parse("10 10"))         // must increase
        assertNull(FsrsSteps.parse("0"))             // at least 1 minute
        assertNull(FsrsSteps.parse("1440"))          // under 12 hours
        assertNull(FsrsSteps.parse("1 2 3 4 5"))     // at most 4
    }

    // ---- FsrsTests: fuzz and load balancing ----

    private val anchor: Instant = LocalDateTime(2026, 1, 1, 12, 0).toInstant(TimeZone.UTC)

    /** A review card whose exact interval is [days] days (fuzz is applied to Review results). */
    private fun fuzzed(days: Double, fuzz: FsrsFuzz): Duration {
        // Solve the stability giving this interval, then review it right away
        val scheduler = scheduler(fuzz = fuzz)
        val exact = scheduler(fuzz = FsrsFuzz.None)
        var low = 0.01
        var high = 10_000.0
        repeat(80) {
            val mid = (low + high) / 2
            val interval = exact.schedule(reviewCard(mid, 5.0, mid * 0.8), anchor).good.interval.days()
            if (interval < days) low = mid else high = mid
        }
        val card = reviewCard(high, 5.0, high * 0.8)
        val exactInterval = exact.schedule(card, anchor).good.interval
        val result = scheduler.schedule(card, anchor).good.interval
        assertEquals(exactInterval.inWholeDays, days.toLong())
        return result
    }

    private fun load(vararg busyDays: Int): (LocalDate) -> Int = { date ->
        val offset = ((date.toEpochDays() - anchor.toLocalDateTime(utc).date.toEpochDays()))
        if (offset in busyDays) 5 else 0
    }

    @Test
    fun fuzzRangeMatchesJiten() {
        assertEquals(27 to 33, DefaultFsrsScheduler.fuzzRange(30, 36500))
        assertEquals(2 to 4, DefaultFsrsScheduler.fuzzRange(3, 36500))
        assertEquals(27 to 30, DefaultFsrsScheduler.fuzzRange(30, 30))
    }

    @Test
    fun loadBalancingFlatLoadReturnsTheExactInterval() {
        val result = fuzzed(30.3, FsrsFuzz.Balanced(load(), utc))
        assertEquals(30, result.inWholeDays.toInt())
    }

    @Test
    fun loadBalancingPicksTheLeastLoadedDayWithinTheWindow() {
        val result = fuzzed(30.3, FsrsFuzz.Balanced(load(27, 28, 29, 30, 31, 32), utc))
        assertEquals(33, result.inWholeDays.toInt())
    }

    @Test
    fun fuzzMovesByWholeDaysAndKeepsTheTimeOfDay() {
        val exact = fuzzed(30.3, FsrsFuzz.None)
        val random = fuzzed(30.3, FsrsFuzz.Random(kotlin.random.Random(7)))
        assertEquals(exact - exact.inWholeDays.days, random - random.inWholeDays.days)
        assertTrue(random.inWholeDays in 27..33)
    }

    @Test
    fun shortIntervalsAreNotFuzzed() {
        val exact = fuzzed(2.4, FsrsFuzz.None)
        assertEquals(exact, fuzzed(2.4, FsrsFuzz.Random(kotlin.random.Random(1))))
    }

}
