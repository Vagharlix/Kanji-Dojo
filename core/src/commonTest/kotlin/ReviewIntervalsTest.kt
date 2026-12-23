import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import ua.syt0r.kanji.core.srs.fsrs.DefaultFsrsScheduler
import ua.syt0r.kanji.core.srs.fsrs.FsrsCard
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardParams
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Learning
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Relearning
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Review
import ua.syt0r.kanji.core.srs.fsrs.FsrsSteps
import ua.syt0r.kanji.core.srs.fsrs.ReviewFuzz
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Règles d'intervalles. Les valeurs attendues viennent du code d'origine de ces règles, voir
 * THIRD_PARTY_NOTICES.md.
 */
class ReviewIntervalsTest {

    private val now: Instant = LocalDateTime(2025, 1, 10, 12, 0).toInstant(TimeZone.UTC)

    private fun intervals(
        vararg ideal: Double?,
        previous: Int? = null,
        sameDay: Boolean = true,
        maximum: Duration = 36500.days
    ) = DefaultFsrsScheduler(sameDayIntervals = sameDay, maxInterval = maximum)
        .intervals(ideal.toList(), previous)

    @Test
    fun betterAnswersGetLongerIntervals() {
        assertEquals(listOf(3, 4, 5, 6).map { it.days }, intervals(3.0, 3.0, 3.0, 3.0))
        assertEquals(listOf(null, null, 2.days, 3.days), intervals(null, null, 2.0, 2.0))
    }

    @Test
    fun intervalsUnderHalfADayStayOnTheSameDay() {
        assertEquals(
            listOf(864, 864, 21600, 34560).map { it.seconds },
            intervals(0.01, 0.005, 0.25, 0.4)
        )
        assertEquals(
            listOf(8640.seconds, 17280.seconds, 1.days, 2.days),
            intervals(0.1, 0.2, 1.2, 1.4)
        )
        assertEquals(
            listOf(21600.seconds, 1.days, 2.days, 3.days),
            intervals(0.25, 0.5, 0.75, 0.99)
        )
        assertEquals(
            listOf(1, 2, 3, 4).map { it.days },
            intervals(0.1, 0.2, 0.3, 0.4, sameDay = false)
        )
    }

    @Test
    fun maximumIntervalWins() {
        assertEquals(
            List(4) { 5.days },
            intervals(10.0, 11.0, 12.0, 13.0, previous = 30, maximum = 5.days)
        )
    }

    @Test
    fun successfulReviewsDontShrinkBecauseOfFuzz() {
        assertEquals(4, ReviewFuzz.minimumAfterSuccess(2.7269483, 4, 36500))
        assertEquals(0, ReviewFuzz.minimumAfterSuccess(2.7269483, 5, 36500))
        assertEquals(5, ReviewFuzz.minimumAfterSuccess(4.591988, 4, 36500))
    }

    @Test
    fun fuzzStaysAroundTheIdealInterval() {
        assertEquals(2 to 2, ReviewFuzz.bounds(2.0, 1, 36500))
        assertEquals(5 to 9, ReviewFuzz.bounds(7.0, 1, 36500))
        val days = (0L until 500).map { ReviewFuzz.Seeded(it, null).days(7.0, 1, 36500) }
        assertEquals((5..9).toSet(), days.toSet())
        // Same seed, same day
        val fuzz = ReviewFuzz.Seeded(42, null)
        assertEquals(fuzz.days(50.0, 1, 36500), fuzz.days(50.0, 1, 36500))
    }

    @Test
    fun loadBalancerPrefersQuietDays() {
        val load = mapOf(5 to 30, 6 to 30, 7 to 30, 8 to 0, 9 to 30)
        val days = (0L until 500)
            .map { ReviewFuzz.Seeded(it) { day -> load[day] ?: 0 }.days(7.0, 1, 36500) }
        assertTrue(days.count { it == 8 } > 480, "$days")
    }

    private fun card(status: FsrsCardStatus, interval: Duration, step: Int = 0, ago: Duration = interval) =
        FsrsCard(status, FsrsCardParams.Existing(5.0, 10.0, 10.0, now - ago), interval, 0, 3, step)

    private val scheduler = DefaultFsrsScheduler(
        learningSteps = listOf(1.minutes, 10.minutes),
        relearningSteps = listOf(10.minutes)
    )

    @Test
    fun newCardsFollowTheLearningSteps() {
        val first = scheduler.schedule(FsrsCard.New, now)
        assertEquals(1.minutes, first.again.interval)
        assertEquals(5.5.minutes, first.hard.interval)
        assertEquals(10.minutes, first.good.interval)
        assertEquals(1, first.good.step)
        assertEquals(Learning, first.good.status)
        assertEquals(Review, first.easy.status)

        val second = scheduler.schedule(first.good, now + 10.minutes)
        assertEquals(10.minutes, second.hard.interval)
        assertEquals(Review, second.good.status)
        assertTrue(second.good.interval >= 1.days)
    }

    @Test
    fun hardOnASingleStepIsLonger() {
        fun hard(step: Duration) = DefaultFsrsScheduler(learningSteps = listOf(step))
            .run { schedule(FsrsCard.New, now).hard.interval }
        assertEquals(15.minutes, hard(10.minutes))
        assertEquals(3.days, hard(2.days))
    }

    @Test
    fun forgottenCardsGoThroughTheRelearningSteps() {
        val review = card(Review, 20.days)
        val again = scheduler.schedule(review, now).again
        assertEquals(Relearning, again.status)
        assertEquals(10.minutes, again.interval)
        assertEquals(1, again.lapses)
        // Failing it again on the same day isn't another lapse
        assertEquals(0, scheduler.schedule(review, now, isRepeatedToday = true).again.lapses)

        // After the steps the model decides, on the same day only if the user allows it
        val good = scheduler
            .schedule(again, now + 10.minutes, modelIntervals = List(4) { 0.2 }).good
        assertEquals(Relearning, good.status)
        assertEquals(DefaultFsrsScheduler.NO_STEP_LEFT, good.step)
        assertEquals(1, good.lapses)
        val nextDay = DefaultFsrsScheduler(sameDayIntervals = false)
            .schedule(again, now + 10.minutes, modelIntervals = List(4) { 0.2 }).good
        assertEquals(Review, nextDay.status)
    }

    @Test
    fun modelIntervalsReplaceTheOnesOfFsrs() {
        val answers = scheduler
            .schedule(card(Review, 20.days), now, modelIntervals = listOf(1.0, 30.0, 45.0, 60.0))
        assertEquals(10.minutes, answers.again.interval)
        assertEquals(listOf(30, 45, 60).map { it.days }, answers.run { listOf(hard, good, easy) }.map { it.interval })
        // FSRS keeps following the card
        val fsrsAnswers = scheduler.schedule(card(Review, 20.days), now)
        assertEquals(fsrsAnswers.good.params, answers.good.params)
    }

    @Test
    fun shortModelIntervalsKeepTheCardInLearning() {
        val scheduler = DefaultFsrsScheduler()
        val answers = scheduler
            .schedule(card(Review, 20.days), now, modelIntervals = listOf(0.01, 0.1, 3.0, 9.0))
        assertEquals(Relearning, answers.again.status)
        assertEquals(Relearning, answers.hard.status)
        assertEquals(Review, answers.good.status)
        assertEquals(
            Learning,
            scheduler.schedule(FsrsCard.New, now, modelIntervals = listOf(0.1, 0.1, 0.1, 0.1))
                .good.status
        )
    }

    @Test
    fun parsesSteps() {
        assertEquals(listOf(1.minutes, 10.minutes), FsrsSteps.parse("1m 10m"))
        assertEquals(listOf(30.seconds, 5.minutes, 1.hours, 2.days), FsrsSteps.parse("30s 5 1h 2d"))
        assertEquals(listOf(10.minutes, 5.minutes), FsrsSteps.parse("10m 5m"))
        assertEquals(emptyList(), FsrsSteps.parse(""))
        assertNull(FsrsSteps.parse("0"))
        assertNull(FsrsSteps.parse("abc"))
    }

}
