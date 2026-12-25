package ua.syt0r.kanji.core.srs

import ua.syt0r.kanji.core.srs.fsrs.FsrsCardParams
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfiguration
import ua.syt0r.kanji.core.srs.fsrs.retrievability
import ua.syt0r.kanji.core.user_data.preferences.PreferencesReviewOrder
import kotlin.time.Instant

/**
 * Decides which cards can be studied at a given moment.
 *
 * With RWKV-Instant a card is due when its chance to be recalled is at or below the desired
 * retention, whatever its saved date, except while it waits for a step chosen by the user.
 * Otherwise, or when RWKV can't answer, cards are due according to their dates.
 */
class StudyRules(
    val configuration: FsrsConfiguration,
    val due: SrsDueRules,
    /** Chance to recall each card according to RWKV-Instant, null when dates are used */
    private val recall: Map<SrsCardKey, Float>? = null
) {

    val usesInstant: Boolean = recall != null

    /** Null when the date of the card decides */
    fun instantRecall(key: SrsCardKey, card: SrsCard): Float? =
        if (configuration.isOnStep(card.fsrsCard)) null else recall?.get(key)

    fun isBelowTarget(recall: Float): Boolean = recall <= configuration.desiredRetention

    /** False when the card can't come back today because the user doesn't want it */
    fun canBeShownToday(card: SrsCard): Boolean =
        configuration.instant.sameDayReviews || !due.isReviewedToday(card)

    fun status(key: SrsCardKey, card: SrsCard?): SrsItemStatus {
        if (card?.lastReview == null) return SrsItemStatus.New
        val recall = instantRecall(key, card)
        val isDue = when {
            recall != null -> isBelowTarget(recall) && canBeShownToday(card)
            else -> due.isDue(card)
        }
        return if (isDue) SrsItemStatus.Review else SrsItemStatus.Done
    }

    /** Null when the card is new, already due, or when nobody can tell */
    fun becomesDueAt(key: SrsCardKey, card: SrsCard): Instant? = when {
        instantRecall(key, card) != null -> null
        else -> due.becomesDueAt(card)
    }

    /** The daily review limit doesn't apply to learning cards nor to what the user excluded */
    fun ignoresReviewLimit(key: SrsCardKey, card: SrsCard): Boolean = when {
        instantRecall(key, card) == null -> due.isIntraday(card)
        else -> configuration.instant.sameDayIgnoresLimit && due.isReviewedToday(card)
    }

    /** RWKV's estimate when it's used to choose cards, FSRS-7's otherwise */
    fun retrievability(key: SrsCardKey, card: SrsCard): Double =
        recall?.get(key)?.toDouble()
            ?: (card.fsrsCard.params as? FsrsCardParams.Existing)
                ?.let { configuration.fsrs.retrievability(it, due.now) }
            ?: 0.0

    /** Order of the reviews, which matters when a limit only lets some of them in */
    fun <T> sortReviews(items: List<T>, card: (T) -> Pair<SrsCardKey, SrsCard>): List<T> =
        when (configuration.reviewOrder) {
            PreferencesReviewOrder.DueDate ->
                items.sortedByKey { due.dueTime(card(it).second) ?: due.now }

            PreferencesReviewOrder.Retrievability ->
                items.sortedByKey { card(it).let { (key, card) -> retrievability(key, card) } }

            // Same order for the whole day
            PreferencesReviewOrder.Random -> items.sortedByKey {
                (card(it).first.hashCode() xor due.today.toEpochDays().toInt()) * 0x9E3779B1.toInt()
            }
        }

    /** Comme sortedBy, mais la clé, longue à calculer, ne l'est qu'une fois par carte. */
    private inline fun <T, K : Comparable<K>> List<T>.sortedByKey(key: (T) -> K): List<T> =
        map { it to key(it) }.sortedBy { it.second }.map { it.first }

}
