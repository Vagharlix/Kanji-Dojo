package ua.syt0r.kanji.core.srs

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.DurationUnit

/**
 * When a card is due according to its saved date:
 * - intervals in days end at the start of a study day, whatever the time of the last review
 * - so do learning steps that end on another study day
 * - other learning cards are due at their exact time, or a bit earlier ([learnAhead]) once there
 *   is nothing else to study
 */
class SrsDueRules(
    val now: Instant,
    private val learnAhead: Duration,
    val calendar: StudyCalendar
) {

    val today: LocalDate = calendar.date(now)
    val todayStart: Instant = calendar.start(today)
    val nextDayStart: Instant = calendar.start(today.plus(1, DateTimeUnit.DAY))

    fun isLearning(card: SrsCard): Boolean = card.fsrsCard.status.let {
        it == FsrsCardStatus.Learning || it == FsrsCardStatus.Relearning
    }

    fun isReviewedToday(card: SrsCard): Boolean = card.lastReview?.let { it >= todayStart } ?: false

    /** Null for a new card. */
    fun dueTime(card: SrsCard): Instant? {
        val lastReview = card.lastReview ?: return null
        val exact = lastReview + card.interval
        if (!isLearning(card)) {
            // Intervals shorter than that come from previous versions of the app
            if (card.interval < SHORTEST_DAY_INTERVAL) return exact
            val days = card.interval.toDouble(DurationUnit.DAYS).roundToInt().coerceAtLeast(1)
            return calendar.start(calendar.date(lastReview).plus(days, DateTimeUnit.DAY))
        }
        val dueDate = calendar.date(exact)
        return if (dueDate > calendar.date(lastReview)) calendar.start(dueDate) else exact
    }

    /** Learning card that comes back later in the same study day */
    fun isIntraday(card: SrsCard): Boolean = isLearning(card) && isReviewedToday(card) &&
            dueTime(card)?.let { it < nextDayStart } ?: false

    /** Includes learning cards that may be shown ahead. New cards aren't due. */
    fun isDue(card: SrsCard): Boolean {
        val due = dueTime(card) ?: return false
        return due <= now || (isIntraday(card) && due <= now + learnAhead)
    }

    /** The moment a card that isn't due yet becomes due, null for new and due cards. */
    fun becomesDueAt(card: SrsCard): Instant? {
        val due = dueTime(card) ?: return null
        return when {
            isDue(card) -> null
            isIntraday(card) -> due - learnAhead
            else -> due
        }
    }

    private companion object {
        val SHORTEST_DAY_INTERVAL = 12.hours
    }

}
