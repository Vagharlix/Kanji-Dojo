import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import ua.syt0r.kanji.core.srs.SrsCard
import ua.syt0r.kanji.core.srs.SrsDueRules
import ua.syt0r.kanji.core.srs.StudyCalendar
import ua.syt0r.kanji.core.srs.fsrs.FsrsCard
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardParams
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Learning
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Review
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class SrsDueRulesTest {

    private val zone = TimeZone.UTC

    // Study days start at 4:00
    private val calendar = StudyCalendar(LocalTime(4, 0), zone)

    private fun time(day: Int, hour: Int, minute: Int = 0): Instant =
        LocalDateTime(2025, 5, day, hour, minute).toInstant(zone)

    private fun rules(now: Instant) = SrsDueRules(now, 20.minutes, calendar)

    private fun card(status: FsrsCardStatus, reviewedAt: Instant, interval: Duration) = SrsCard(
        FsrsCard(status, FsrsCardParams.Existing(5.0, 1.0, 1.0, reviewedAt), interval, 0, 1)
    )

    @Test
    fun reviewsAreDueFromTheStartOfTheStudyDay() {
        val card = card(Review, time(1, 22), 2.days)
        assertEquals(time(3, 4), rules(time(2, 12)).dueTime(card))
        assertFalse(rules(time(3, 3, 59)).isDue(card))
        assertTrue(rules(time(3, 4)).isDue(card))
        assertEquals(time(3, 4), rules(time(2, 12)).becomesDueAt(card))
    }

    @Test
    fun nightReviewsBelongToThePreviousStudyDay() {
        val card = card(Review, time(2, 1), 1.days)
        assertTrue(rules(time(2, 4)).isDue(card))
    }

    @Test
    fun learningCardsCanBeShownAhead() {
        val card = card(Learning, time(1, 12), 60.minutes)
        assertFalse(rules(time(1, 12, 39)).isDue(card))
        assertTrue(rules(time(1, 12, 40)).isDue(card))
        assertEquals(time(1, 12, 40), rules(time(1, 12, 10)).becomesDueAt(card))
        assertTrue(rules(time(1, 12, 10)).isIntraday(card))
    }

    @Test
    fun learningStepsThatEndAnotherDayWaitForItsStart() {
        val card = card(Learning, time(1, 20), 10.hours)
        assertEquals(time(2, 4), rules(time(1, 21)).dueTime(card))
        assertFalse(rules(time(1, 21)).isIntraday(card))
        assertFalse(rules(time(2, 3, 50)).isDue(card))
        assertTrue(rules(time(2, 4)).isDue(card))
    }

    @Test
    fun newCardsHaveNoDueTime() {
        val card = SrsCard(FsrsCard(FsrsCardStatus.New, FsrsCardParams.New, Duration.ZERO, 0, 0))
        assertNull(rules(time(1, 12)).dueTime(card))
        assertFalse(rules(time(1, 12)).isDue(card))
        assertNull(rules(time(1, 12)).becomesDueAt(card))
    }

    /** Le jour d'un changement d'heure, la journée commence quand même à l'heure choisie. */
    @Test
    fun studyDayStartsAtTheSameTimeWhenClocksChange() {
        val zone = TimeZone.of("Europe/Paris")
        val calendar = StudyCalendar(LocalTime(4, 0), zone)
        listOf(LocalDate(2026, 3, 29), LocalDate(2026, 10, 25), LocalDate(2026, 6, 1)).forEach {
            val start = calendar.start(it)
            assertEquals(LocalDateTime(it, LocalTime(4, 0)), start.toLocalDateTime(zone))
            assertEquals(it, calendar.date(start))
            assertEquals(it.minus(1, DateTimeUnit.DAY), calendar.date(start - 1.minutes))
        }
    }

}
