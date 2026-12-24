package ua.syt0r.kanji.core.srs

import kotlinx.datetime.Instant
import ua.syt0r.kanji.core.user_data.preferences.PreferencesReviewOrder
import kotlin.time.Duration.Companion.minutes

/** A card of a running session */
data class SessionCard(
    val key: SrsCardKey,
    val card: SrsCard,
    /** Not answered in this session yet */
    val isUntouched: Boolean,
    /** Answers given to other cards since the last one to this card */
    val otherAnswers: Int = 0,
    /** Chosen by the user although it isn't due: shown in any case */
    val isForced: Boolean = false
) {
    val isNew: Boolean get() = card.lastReview == null
}

sealed interface SessionStep {
    data class Show(val index: Int) : SessionStep
    data class Wait(val until: Instant) : SessionStep
    data object Finished : SessionStep
}

/**
 * Order of the cards during a session:
 * 1. learning cards, once their delay is over
 * 2. new cards and reviews, in the order of the session, together with the cards that
 *    RWKV-Instant wants to show again
 * 3. learning cards whose delay ends soon
 *
 * RWKV-Instant doesn't repeat a card too soon: other answers and some time are needed in
 * between, but answers aren't required when nothing else is left.
 */
class SessionRules(private val rules: StudyRules) {

    private val due = rules.due
    private val instant = rules.configuration.instant

    fun next(cards: List<SessionCard>): SessionStep {
        val steps = cards.withIndex()
            .filter { (_, card) -> isWaitingForDate(card) }
            .sortedBy { (_, card) -> due.dueTime(card.card) }
        val readySteps = steps.filter { (_, card) -> due.dueTime(card.card)!! <= due.now }
        val aheadSteps = steps.filter { (_, card) -> due.dueTime(card.card)!! > due.now }
            .filter { (_, card) -> due.isDue(card.card) }
        val candidates = readySteps + mainCards(cards) + aheadSteps
        if (candidates.isEmpty()) return SessionStep.Finished

        val rested = candidates.filter { (_, card) -> earliestRepeat(card) <= due.now }
        val next = rested.firstOrNull { (_, card) -> hasEnoughOtherAnswers(card) }
            ?: rested.firstOrNull()
        if (next != null) return SessionStep.Show(next.index)

        val until = candidates.minOf { (_, card) -> earliestRepeat(card) }
        return if (until - due.now <= LONGEST_WAIT) SessionStep.Wait(until)
        else SessionStep.Finished
    }

    /** Cards that weren't answered yet and will be shown */
    fun pendingCount(cards: List<SessionCard>): Int =
        cards.count { it.isUntouched && (isWaitingForDate(it) || isMainCard(it)) }

    /** Answered cards that come back today */
    fun repeatsCount(cards: List<SessionCard>): Int =
        cards.count { !it.isUntouched && (isWaitingForDate(it) || isMainCard(it)) }

    /** Learning card that comes back at its date, unless the user chose to see it anyway */
    private fun isWaitingForDate(card: SessionCard): Boolean =
        !card.isNew && rules.instantRecall(card.key, card.card) == null &&
                due.isIntraday(card.card) &&
                (!card.isUntouched || due.isDue(card.card))

    private fun isMainCard(card: SessionCard): Boolean {
        if (card.isNew) return true
        if (isWaitingForDate(card)) return false
        val recall = rules.instantRecall(card.key, card.card) ?: return card.isUntouched
        if (card.isUntouched && card.isForced) return true
        return rules.isBelowTarget(recall) && rules.canBeShownToday(card.card)
    }

    private fun mainCards(cards: List<SessionCard>): List<IndexedValue<SessionCard>> {
        val mainCards = cards.withIndex().filter { (_, card) -> isMainCard(card) }

        // Reviews that only serve to reach the daily minimum come after everything else
        val ordered = when {
            rules.usesInstant && instant.newCardsIgnoreMinimum ->
                mainCards.sortedBy { (_, card) -> !card.isNew && card.isForced }

            else -> mainCards
        }
        if (rules.configuration.reviewOrder != PreferencesReviewOrder.Retrievability) return ordered

        // New cards keep their places, reviews are ranked in the other ones
        val ranked = ordered.filterNot { (_, card) -> card.isNew }
            .sortedBy { (_, card) -> rules.retrievability(card.key, card.card) }
            .iterator()
        return ordered.map { if (it.value.isNew) it else ranked.next() }
    }

    private fun isSpaced(card: SessionCard): Boolean =
        rules.usesInstant && !card.isNew && due.isReviewedToday(card.card)

    private fun hasEnoughOtherAnswers(card: SessionCard): Boolean =
        !isSpaced(card) || card.otherAnswers >= instant.minAnswersBetweenRepeats

    private fun earliestRepeat(card: SessionCard): Instant = when {
        isSpaced(card) -> card.card.lastReview!! + instant.minTimeBetweenRepeats
        else -> Instant.DISTANT_PAST
    }

    private companion object {
        /** With a longer delay it's better to end the session, the card will be due later */
        val LONGEST_WAIT = 1.minutes
    }

}
