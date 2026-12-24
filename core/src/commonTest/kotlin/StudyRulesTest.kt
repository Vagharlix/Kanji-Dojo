import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import ua.syt0r.kanji.core.srs.SessionCard
import ua.syt0r.kanji.core.srs.SessionRules
import ua.syt0r.kanji.core.srs.SessionStep
import ua.syt0r.kanji.core.srs.SrsCard
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.srs.SrsDueRules
import ua.syt0r.kanji.core.srs.SrsItemStatus
import ua.syt0r.kanji.core.srs.StudyCalendar
import ua.syt0r.kanji.core.srs.StudyRules
import ua.syt0r.kanji.core.srs.fsrs.DefaultFsrsScheduler
import ua.syt0r.kanji.core.srs.fsrs.Fsrs7
import ua.syt0r.kanji.core.srs.fsrs.FsrsCard
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardParams
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Learning
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Relearning
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus.Review
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfiguration
import ua.syt0r.kanji.core.srs.fsrs.InstantConfiguration
import ua.syt0r.kanji.core.user_data.preferences.PreferencesReviewOrder
import ua.syt0r.kanji.core.user_data.preferences.PreferencesSchedulerMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Choice of the cards, by date and with RWKV-Instant. */
class StudyRulesTest {

    private val zone = TimeZone.UTC
    private val now: Instant = LocalDateTime(2025, 5, 10, 12, 0).toInstant(zone)

    private fun key(name: String) = SrsCardKey(name, 0)

    private fun card(
        status: FsrsCardStatus = Review,
        ago: Duration = 5.days,
        interval: Duration = 10.days,
        step: Int = 0
    ) = SrsCard(
        FsrsCard(status, FsrsCardParams.Existing(5.0, 1.0, 1.0, now - ago), interval, 0, 1, step)
    )

    private val newCard = SrsCard(FsrsCard.New)

    /** @param recall null when dates decide */
    private fun rules(
        recall: Map<String, Float>?,
        instant: InstantConfiguration = InstantConfiguration(),
        order: PreferencesReviewOrder = PreferencesReviewOrder.DueDate
    ) = StudyRules(
        configuration = FsrsConfiguration(
            fsrs = Fsrs7(),
            parameters = Fsrs7.DEFAULT_PARAMETERS.toList(),
            desiredRetention = 0.9,
            maxInterval = 36500.days,
            passFailMode = false,
            learningSteps = listOf(1.minutes, 10.minutes),
            relearningSteps = listOf(10.minutes),
            mode = PreferencesSchedulerMode.RwkvInstant,
            instant = instant,
            reviewOrder = order
        ),
        due = SrsDueRules(now, 20.minutes, StudyCalendar(LocalTime(0, 0), zone)),
        recall = recall?.mapKeys { key(it.key) }
    )

    private fun session(name: String, card: SrsCard, answered: Boolean = false, others: Int = 9, forced: Boolean = false) =
        SessionCard(key(name), card, !answered, others, forced)

    private fun StudyRules.next(vararg cards: SessionCard) = SessionRules(this).next(cards.toList())

    @Test
    fun recallDecidesInsteadOfDates() {
        val rules = rules(mapOf("low" to 0.9f, "high" to 0.91f))
        // Not due before 5 days, but forgotten according to RWKV
        assertEquals(SrsItemStatus.Review, rules.status(key("low"), card()))
        // Overdue, but remembered according to RWKV
        assertEquals(SrsItemStatus.Done, rules.status(key("high"), card(interval = 1.days)))
        assertEquals(SrsItemStatus.New, rules.status(key("new"), null))
        // No prediction: the date decides
        assertEquals(SrsItemStatus.Review, rules.status(key("other"), card(interval = 1.days)))
    }

    @Test
    fun datesAreUsedWhenRwkvDoesNotAnswer() {
        val rules = rules(recall = null)
        assertEquals(SrsItemStatus.Done, rules.status(key("low"), card()))
        assertEquals(SrsItemStatus.Review, rules.status(key("high"), card(interval = 1.days)))
    }

    @Test
    fun stepsOfTheUserAreRespected() {
        val rules = rules(mapOf("a" to 0.1f))
        val waiting = card(Relearning, ago = 1.minutes, interval = 60.minutes)
        assertEquals(SrsItemStatus.Done, rules.status(key("a"), waiting))
        // Short interval of FSRS without a step: RWKV decides
        val generated = card(
            status = Learning,
            ago = 1.minutes,
            interval = 60.minutes,
            step = DefaultFsrsScheduler.NO_STEP_LEFT
        )
        assertEquals(SrsItemStatus.Review, rules.status(key("a"), generated))
    }

    @Test
    fun sameDayReviewsCanBeDisabled() {
        val answered = card(ago = 60.minutes)
        val recall = mapOf("a" to 0.5f)
        assertEquals(SrsItemStatus.Review, rules(recall).status(key("a"), answered))
        val instant = InstantConfiguration(sameDayReviews = false)
        assertEquals(SrsItemStatus.Done, rules(recall, instant).status(key("a"), answered))
    }

    @Test
    fun sessionByDates() {
        val rules = rules(recall = null)
        val failed = session("failed", card(Relearning, 12.minutes, 10.minutes), answered = true)
        val waiting = session("wait", card(Relearning, 1.minutes, 10.minutes), answered = true)
        val later = session("later", card(Relearning, 1.minutes, 60.minutes), answered = true)
        val passed = session("passed", card(ago = 1.minutes), answered = true)
        val due = session("due", card(interval = 1.days))
        val new = session("new", newCard)

        // Delay over: before everything else
        assertEquals(SessionStep.Show(2), rules.next(due, new, failed, waiting))
        // Otherwise after everything else
        assertEquals(SessionStep.Show(1), rules.next(waiting, new, due))
        assertEquals(SessionStep.Show(1), rules.next(passed, waiting))
        assertEquals(SessionStep.Finished, rules.next(passed, later))
        SessionRules(rules).run {
            val cards = listOf(due, new, failed, waiting, passed)
            assertEquals(2, pendingCount(cards))
            assertEquals(2, repeatsCount(cards))
        }
    }

    @Test
    fun cardsLeaveTheSessionWhenTheirRecallRises() {
        val rules = rules(mapOf("a" to 0.95f, "b" to 0.8f))
        assertEquals(
            SessionStep.Show(1),
            rules.next(session("a", card()), session("b", card()))
        )
        // Unless the user chose them although they weren't due
        assertEquals(
            SessionStep.Show(0),
            rules.next(session("a", card(), forced = true), session("b", card()))
        )
    }

    @Test
    fun repeatsAreSpaced() {
        val rules = rules(mapOf("a" to 0.5f, "b" to 0.5f))
        val recent = card(ago = 40.seconds)
        val veryRecent = card(ago = 10.seconds)

        // Other cards first when too few answers were given since
        assertEquals(
            SessionStep.Show(1),
            rules.next(
                session("a", recent, answered = true, others = 4),
                session("b", card())
            )
        )
        assertEquals(
            SessionStep.Show(0),
            rules.next(
                session("a", recent, answered = true, others = 5),
                session("b", card())
            )
        )
        // Nothing else is left: only the time matters
        assertEquals(
            SessionStep.Show(0),
            rules.next(session("a", recent, answered = true, others = 0))
        )
        assertEquals(
            SessionStep.Wait(now + 20.seconds),
            rules.next(session("a", veryRecent, answered = true, others = 0))
        )
        // A long pause isn't worth waiting for
        val patient = InstantConfiguration(minTimeBetweenRepeats = 10.minutes)
        assertEquals(
            SessionStep.Finished,
            rules(mapOf("a" to 0.5f), patient)
                .next(session("a", veryRecent, answered = true, others = 0))
        )
    }

    @Test
    fun lowestRecallFirst() {
        val recall = mapOf("a" to 0.8f, "b" to 0.3f, "c" to 0.5f)
        val rules = rules(recall, order = PreferencesReviewOrder.Retrievability)
        val cards = arrayOf(
            session("new", newCard),
            session("a", card()),
            session("b", card()),
            session("c", card())
        )
        // New cards keep their place
        assertEquals(SessionStep.Show(0), rules.next(*cards))
        assertEquals(SessionStep.Show(1), rules.next(*cards.drop(1).toTypedArray()))
        val sorted = rules.sortReviews(listOf("a", "b", "c")) { key(it) to card() }
        assertEquals(listOf("b", "c", "a"), sorted)
    }

    @Test
    fun newCardsBeforeTheMinimum() {
        val instant = InstantConfiguration(minimumReviews = 5, newCardsIgnoreMinimum = true)
        val cards = arrayOf(session("a", card(), forced = true), session("new", newCard))
        assertEquals(SessionStep.Show(1), rules(mapOf("a" to 0.95f), instant).next(*cards))
        assertEquals(SessionStep.Show(0), rules(mapOf("a" to 0.95f)).next(*cards))
    }

    @Test
    fun reviewLimitExceptions() {
        val rules = rules(mapOf("a" to 0.5f))
        // Learning cards of the day are never limited
        assertTrue(rules.ignoresReviewLimit(key("x"), card(Relearning, 1.minutes, 10.minutes)))
        assertFalse(rules.ignoresReviewLimit(key("a"), card(ago = 60.minutes)))
        val unlimited = rules(mapOf("a" to 0.5f), InstantConfiguration(sameDayIgnoresLimit = true))
        assertTrue(unlimited.ignoresReviewLimit(key("a"), card(ago = 60.minutes)))
        assertFalse(unlimited.ignoresReviewLimit(key("a"), card()))
    }

}
