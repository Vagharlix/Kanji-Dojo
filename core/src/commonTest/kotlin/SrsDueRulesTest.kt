import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import ua.syt0r.kanji.core.srs.SrsCard
import ua.syt0r.kanji.core.srs.SrsDueRules
import ua.syt0r.kanji.core.srs.fsrs.FsrsCard
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardParams
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** Due rules of jiten.moe (SrsDueWindow, StudyController). */
class SrsDueRulesTest {

    private val zone = TimeZone.UTC
    private val now: Instant = LocalDateTime(2025, 5, 1, 12, 0).toInstant(zone)

    private fun rules(dayBoundary: Boolean = false) = SrsDueRules.create(
        now = now,
        learnAhead = 20.minutes,
        dayBoundaryScheduling = dayBoundary,
        dailyResetTime = LocalTime(0, 0),
        timeZone = zone
    )

    private fun card(status: FsrsCardStatus, reviewedAgo: Duration, interval: Duration) = SrsCard(
        FsrsCard(status, FsrsCardParams.Existing(5.0, 1.0, 1.0, now - reviewedAgo), interval, 0, 1)
    )

    private fun newCard() = SrsCard(
        FsrsCard(FsrsCardStatus.New, FsrsCardParams.New, Duration.ZERO, 0, 0)
    )

    @Test
    fun reviewCardsAreDueAtTheirExactTime() {
        val rules = rules()
        assertTrue(rules.isDue(card(FsrsCardStatus.Review, 2.days, 1.days)))
        // Due in 3 hours: not due yet, not even with learn ahead
        assertFalse(rules.isDue(card(FsrsCardStatus.Review, 1.hours, 4.hours)))
        assertFalse(rules.isDue(card(FsrsCardStatus.Review, 1.minutes, 10.minutes)))
    }

    @Test
    fun learningCardsCanBeShownWithinTheLearnAheadLimit() {
        val rules = rules()
        assertTrue(rules.isDue(card(FsrsCardStatus.Learning, 1.minutes, 10.minutes)))
        assertTrue(rules.isDue(card(FsrsCardStatus.Relearning, 1.minutes, 21.minutes)))
        assertFalse(rules.isDue(card(FsrsCardStatus.Learning, 1.minutes, 30.minutes)))
    }

    @Test
    fun dayBoundarySchedulingMakesReviewsDueForTheWholeDay() {
        val rules = rules(dayBoundary = true)
        // Due tonight, last reviewed yesterday: due now
        assertTrue(rules.isDue(card(FsrsCardStatus.Review, 1.days, 1.days + 6.hours)))
        // Graded today, due in a few hours: waits for its real due time
        assertFalse(rules.isDue(card(FsrsCardStatus.Review, 1.hours, 4.hours)))
        // Due tomorrow: not due
        assertFalse(rules.isDue(card(FsrsCardStatus.Review, 1.days, 2.days + 1.hours)))
    }

    @Test
    fun sessionOrder() {
        val rules = rules()
        val items = listOf(
            card(FsrsCardStatus.Learning, 1.minutes, 15.minutes) to false, // learn ahead
            newCard() to true,                                              // untouched
            card(FsrsCardStatus.Learning, 11.minutes, 10.minutes) to false  // due now
        )
        assertEquals(2, rules.nextIndex(items))
        assertEquals(1, rules.nextIndex(items.take(2)))
        assertEquals(0, rules.nextIndex(items.take(1)))

        // Answered review due in hours: never shown early, the session ends
        assertNull(rules.nextIndex(listOf(card(FsrsCardStatus.Review, 1.minutes, 3.hours) to false)))
        assertNull(rules.nextIndex(listOf(card(FsrsCardStatus.Learning, 1.minutes, 1.hours) to false)))
    }

    @Test
    fun becomesDueAt() {
        val rules = rules()
        val learning = card(FsrsCardStatus.Learning, 1.minutes, 1.hours)
        assertEquals(now - 1.minutes + 1.hours - 20.minutes, rules.becomesDueAt(learning))
        val review = card(FsrsCardStatus.Review, 1.hours, 5.hours)
        assertEquals(now + 4.hours, rules.becomesDueAt(review))
    }

}
