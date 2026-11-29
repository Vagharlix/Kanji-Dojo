package ua.syt0r.kanji.core.srs

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import ua.syt0r.kanji.core.srs.fsrs.FsrsCardStatus
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * When a card is due, like jiten.moe (SrsDueWindow + StudyController):
 * - review cards are due at their exact due time ([reviewCutoff] = now); with day boundary
 *   scheduling, for the whole day (until the next day starts), except a review card already
 *   graded today, which waits for its real due time
 * - learning and relearning cards may also be shown up to the learn ahead limit early
 *   ([learningCutoff]), never past the end of the day
 */
class SrsDueRules(
    val now: Instant,
    val reviewCutoff: Instant,
    val learningCutoff: Instant,
    private val todayStart: Instant,
    private val dayBoundaryScheduling: Boolean
) {

    fun dueTime(card: SrsCard): Instant? = card.expectedReview

    fun isLearning(card: SrsCard): Boolean = card.fsrsCard.status.let {
        it == FsrsCardStatus.Learning || it == FsrsCardStatus.Relearning
    }

    /** New cards (never reviewed) are not "due", they are new. */
    fun isDue(card: SrsCard): Boolean {
        val due = dueTime(card) ?: return false
        return when {
            isLearning(card) -> due <= learningCutoff
            due <= now -> true
            !dayBoundaryScheduling -> false
            else -> due <= reviewCutoff && (card.lastReview?.let { it < todayStart } ?: true)
        }
    }

    /** The moment a card that isn't due yet becomes due, null if not today. */
    fun becomesDueAt(card: SrsCard): Instant? {
        val due = dueTime(card) ?: return null
        if (isDue(card)) return null
        return when {
            isLearning(card) -> maxOf(due - (learningCutoff - now), now)
            else -> due
        }
    }

    /**
     * Index of the card to study next among the session's [items], null when none can be
     * shown now (the session is over). Like jiten.moe: due learning cards first, then the
     * other cards in their order, then learning cards within the learn ahead limit.
     * Untouched items (not answered yet in this session) were picked by the user and are
     * always shown.
     */
    fun nextIndex(items: List<Pair<SrsCard, Boolean>>): Int? {
        val tiers = items.mapIndexedNotNull { index, (card, untouched) ->
            val due = dueTime(card)
            val tier = when {
                untouched -> 1
                due == null -> 1
                isLearning(card) && due <= reviewCutoff -> 0
                isLearning(card) && due <= learningCutoff -> 2
                !isLearning(card) && isDue(card) -> 1
                else -> return@mapIndexedNotNull null
            }
            Triple(index, tier, due)
        }
        val best = tiers.minOfOrNull { it.second } ?: return null
        val candidates = tiers.filter { it.second == best }
        return when (best) {
            1 -> candidates.first().first
            else -> candidates.minBy { it.third ?: Instant.DISTANT_PAST }.first
        }
    }

    companion object {

        fun create(
            now: Instant,
            learnAhead: Duration,
            dayBoundaryScheduling: Boolean,
            dailyResetTime: LocalTime,
            timeZone: TimeZone = TimeZone.currentSystemDefault()
        ): SrsDueRules {
            val local = now.toLocalDateTime(timeZone)
            val srsDate = if (local.time < dailyResetTime) {
                local.date.minus(1, DateTimeUnit.DAY)
            } else {
                local.date
            }
            val resetOffset = dailyResetTime.toMillisecondOfDay().milliseconds
            val todayStart = srsDate.atStartOfDayIn(timeZone) + resetOffset
            val nextDayStart = srsDate.plus(1, DateTimeUnit.DAY).atStartOfDayIn(timeZone) +
                    resetOffset

            val reviewCutoff = if (dayBoundaryScheduling) nextDayStart else now
            val learnAheadEnd = minOf(now + learnAhead, nextDayStart)
            return SrsDueRules(
                now = now,
                reviewCutoff = reviewCutoff,
                learningCutoff = maxOf(learnAheadEnd, reviewCutoff),
                todayStart = todayStart,
                dayBoundaryScheduling = dayBoundaryScheduling
            )
        }

    }

}
