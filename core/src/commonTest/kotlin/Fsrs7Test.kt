import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import ua.syt0r.kanji.core.srs.StudyCalendar
import ua.syt0r.kanji.core.srs.fsrs.DefaultFsrsScheduler
import ua.syt0r.kanji.core.srs.fsrs.Fsrs7
import ua.syt0r.kanji.core.srs.fsrs.FsrsAnswers
import ua.syt0r.kanji.core.srs.fsrs.FsrsCard
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardParams
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus
import ua.syt0r.kanji.core.srs.fsrs.FsrsHistoryReplay
import ua.syt0r.kanji.core.srs.fsrs.FsrsPrediction
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewLog
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Again
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Easy
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Good
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating.Hard
import ua.syt0r.kanji.core.srs.fsrs.predictions
import ua.syt0r.kanji.core.srs.fsrs.retrievability
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.DurationUnit

class Fsrs7Test {

    private val fsrs = Fsrs7()
    private val scheduler = DefaultFsrsScheduler(fsrs)
    private val start: Instant = LocalDateTime(2025, 1, 1, 12, 0).toInstant(TimeZone.UTC)

    private fun assertClose(expected: Double, actual: Double, tolerance: Double = 1e-6) {
        assertTrue(abs(expected - actual) <= tolerance, "expected $expected, got $actual")
    }

    @Test
    fun initialStateMatchesParameters() {
        val state = fsrs.initialState(Good)
        assertClose(3.9221, state.longStability)
        assertClose(3.9221 * 0.8, state.shortStability)
        assertClose(3.5307239813, state.difficulty)
    }

    /**
     * Expected values calculated independently from the published FSRS-7 formulas, with the
     * default parameters.
     */
    @Test
    fun stateTransitionsMatchReferenceFormulas() {
        var state = fsrs.initialState(Good)
        val steps = listOf(
            Triple(10.0 / 1440, Good, doubleArrayOf(0.9734484662, 5.6914894568, 32.2381559865, 3.4977167432)),
            Triple(1.0, Good, doubleArrayOf(0.9575567788, 9.8599282802, 197.3838183326, 3.4650395775)),
            Triple(3.5, Again, doubleArrayOf(0.9600872440, 2.3089584560, 0.7684991756, 9.0423638159)),
            Triple(2.0, Easy, doubleArrayOf(0.7899372664, 4.7694951902, 33.9455945017, 8.5665153141)),
        )
        steps.forEach { (elapsed, rating, expected) ->
            assertClose(expected[0], fsrs.retrievability(state, elapsed), 1e-8)
            state = fsrs.nextState(state, elapsed, rating)
            assertClose(expected[1], state.longStability, 1e-6)
            assertClose(expected[2], state.shortStability, 1e-6)
            assertClose(expected[3], state.difficulty, 1e-6)
        }
        val interval = fsrs.interval(state, 0.9)
        assertClose(1.2334, interval, 0.01)
        assertClose(0.9, fsrs.retrievability(state, interval), 1e-3)
    }

    @Test
    fun intervalHitsDesiredRetention() {
        listOf(0.85, 0.9, 0.95, 0.97).forEach { retention ->
            var state = fsrs.initialState(Good)
            repeat(4) {
                val interval = fsrs.interval(state, retention)
                assertTrue(interval < 36500.0, "interval capped for retention $retention")
                assertClose(retention, fsrs.retrievability(state, interval), 1e-3)
                state = fsrs.nextState(state, interval, Good)
            }
        }
    }

    @Test
    fun retrievabilityIsOneRightAfterReviewAndDecreases() {
        val state = fsrs.initialState(Hard)
        // FSRS-7 rescales recall to [1e-5, 1 - 1e-5]
        assertClose(1.0, fsrs.retrievability(state, 0.0), 1e-4)
        var previous = 1.0
        listOf(0.01, 0.1, 1.0, 10.0, 100.0).forEach {
            val r = fsrs.retrievability(state, it)
            assertTrue(r < previous)
            previous = r
        }
    }

    @Test
    fun higherRetentionGivesShorterIntervals() {
        val state = fsrs.nextState(fsrs.initialState(Good), 3.0, Good)
        assertTrue(fsrs.interval(state, 0.95) < fsrs.interval(state, 0.9))
        assertTrue(fsrs.interval(state, 0.9) < fsrs.interval(state, 0.8))
    }

    @Test
    fun goodReviewsGrowIntervals() {
        var card = FsrsCard.New
        var time = start
        val intervals = mutableListOf<Double>()
        repeat(8) {
            card = scheduler.schedule(card, time).good
            intervals.add(card.interval.toDouble(DurationUnit.DAYS))
            time += card.interval
        }
        println("Good intervals (days): $intervals")
        intervals.zipWithNext().forEach { (a, b) -> assertTrue(b > a, "intervals $intervals") }
        assertEquals(FsrsCardStatus.Review, card.status)
    }

    @Test
    fun lapsesOnlyCountForgottenReviewCards() {
        var card = FsrsCard.New
        var time = start
        // Get the card to review state
        while (card.status != FsrsCardStatus.Review) {
            card = scheduler.schedule(card, time).good
            time += card.interval
        }
        val lapsesBefore = card.lapses

        val good = scheduler.schedule(card, time).good
        assertEquals(lapsesBefore, good.lapses)

        val again = scheduler.schedule(card, time).again
        assertEquals(lapsesBefore + 1, again.lapses)
        // Forgotten soon again: without steps, FSRS brings it back on the same day
        assertEquals(FsrsCardStatus.Relearning, again.status)
        assertTrue(again.interval < 12.hours)
        assertEquals(lapsesBefore + 1, scheduler.schedule(again, time + again.interval).again.lapses)
    }

    @Test
    fun replayMatchesManualScheduling() {
        val logs = listOf(
            FsrsReviewLog(start, Good.grade),
            FsrsReviewLog(start + 10.minutes, Good.grade),
            FsrsReviewLog(start + 2.days, Again.grade),
            FsrsReviewLog(start + 2.days + 5.minutes, Good.grade),
            FsrsReviewLog(start + 5.days, Easy.grade),
        )
        var card = FsrsCard.New
        val predictions = logs.mapNotNull { log ->
            val prediction = (card.params as? FsrsCardParams.Existing)?.let {
                FsrsPrediction(log, it.reviewTime, fsrs.retrievability(it, log.timestamp))
            }
            card = scheduler.schedule(card, log.timestamp).get(FsrsReviewRating.fromGrade(log.grade))
            prediction
        }
        assertEquals(card, FsrsHistoryReplay(scheduler).replay(logs.shuffled()))
        assertEquals(predictions, fsrs.predictions(logs.shuffled()))

        val params = card.params as FsrsCardParams.Existing
        assertClose(1.0, fsrs.retrievability(params, params.reviewTime), 1e-4)
    }

    /** Rater deux fois une carte le même jour compte pour un seul oubli, comme en révision. */
    @Test
    fun replayCountsOneLapsePerDay() {
        val logs = listOf(
            FsrsReviewLog(start, Good.grade),
            FsrsReviewLog(start + 5.days, Again.grade),
            FsrsReviewLog(start + 5.days + 10.minutes, Again.grade),
            FsrsReviewLog(start + 6.days, Again.grade)
        )
        val replay = FsrsHistoryReplay(
            scheduler = DefaultFsrsScheduler(fsrs, sameDayIntervals = false),
            calendar = StudyCalendar(LocalTime(4, 0), TimeZone.UTC)
        )
        assertEquals(2, replay.replay(logs)!!.lapses)
    }

    private fun FsrsAnswers.get(rating: FsrsReviewRating): FsrsCard = when (rating) {
        Again -> again
        Hard -> hard
        Good -> good
        Easy -> easy
    }


}
