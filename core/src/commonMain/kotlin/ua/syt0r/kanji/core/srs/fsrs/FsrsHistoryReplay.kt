package ua.syt0r.kanji.core.srs.fsrs

import kotlinx.datetime.Instant
import kotlin.time.DurationUnit
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.srs.StudyCalendar
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem

/** A single logged review, as stored in review history. */
data class FsrsReviewLog(
    val timestamp: Instant,
    val grade: Int
)

/** Une révision passée et ce que FSRS en attendait juste avant. */
data class FsrsPrediction(
    val log: FsrsReviewLog,
    val previousReview: Instant,
    val retrievability: Double
)

/** Révisions d'une carte par date, sans celles dont la note n'existe pas. */
private fun ratedLogs(logs: List<FsrsReviewLog>): List<Pair<FsrsReviewLog, FsrsReviewRating>> =
    logs.sortedBy { it.timestamp }.mapNotNull { log ->
        FsrsReviewRating.entries.firstOrNull { it.grade == log.grade }?.let { log to it }
    }

/** Ce que FSRS attendait de chaque révision d'une carte, sauf la première qu'il ne prédit pas. */
fun Fsrs7.predictions(logs: List<FsrsReviewLog>): List<FsrsPrediction> {
    val result = ArrayList<FsrsPrediction>(logs.size)
    var previous: Pair<Fsrs7.MemoryState, Instant>? = null
    ratedLogs(logs).forEach { (log, rating) ->
        val state = previous?.let { (state, previousReview) ->
            val elapsedDays = (log.timestamp - previousReview).toDouble(DurationUnit.DAYS)
            result.add(FsrsPrediction(log, previousReview, retrievability(state, elapsedDays)))
            nextState(state, elapsedDays, rating)
        }
        previous = (state ?: initialState(rating)) to log.timestamp
    }
    return result
}

/**
 * Rebuilds FSRS-7 card states by replaying a card's review log from scratch.
 *
 * @param calendar sert à ne compter qu'un oubli par jour, comme pendant les révisions
 */
class FsrsHistoryReplay(
    private val scheduler: FsrsScheduler = DefaultFsrsScheduler(),
    private val calendar: StudyCalendar? = null
) {

    /** @return null sans révision */
    fun replay(
        logs: List<FsrsReviewLog>,
        desiredRetention: Double = DEFAULT_DESIRED_RETENTION
    ): FsrsCard? = ratedLogs(logs).fold(null as FsrsCard?) { card, (log, rating) ->
        val previousReview = (card?.params as? FsrsCardParams.Existing)?.reviewTime
        val answers = scheduler.schedule(
            card = card ?: FsrsCard.New,
            reviewTime = log.timestamp,
            desiredRetention = desiredRetention,
            isRepeatedToday = calendar != null && previousReview != null &&
                    calendar.date(previousReview) == calendar.date(log.timestamp)
        )
        when (rating) {
            FsrsReviewRating.Again -> answers.again
            FsrsReviewRating.Hard -> answers.hard
            FsrsReviewRating.Good -> answers.good
            FsrsReviewRating.Easy -> answers.easy
        }
    }

}

/** Révisions par carte */
fun List<ReviewHistoryItem>.logsByCard(): Map<SrsCardKey, List<FsrsReviewLog>> = groupBy(
    keySelector = { it.cardKey() },
    valueTransform = { FsrsReviewLog(it.timestamp, it.grade) }
)

fun ReviewHistoryItem.cardKey() = SrsCardKey(key, practiceType)

/**
 * Splits a card's review logs at its progress resets: FSRS treats every reset as a fresh
 * start, so each segment is an independent learning sequence. The last segment is the
 * card's current one. Segments can be empty (e.g. reset and not reviewed since).
 */
fun splitAtResets(logs: List<FsrsReviewLog>, resets: List<Instant>): List<List<FsrsReviewLog>> {
    val sorted = logs.sortedBy { it.timestamp }
    if (resets.isEmpty()) return listOf(sorted)
    val boundaries = resets.sorted()
    return (0..boundaries.size).map { index ->
        val from = boundaries.getOrNull(index - 1)
        val to = boundaries.getOrNull(index)
        sorted.filter { log ->
            (from == null || log.timestamp > from) && (to == null || log.timestamp <= to)
        }
    }
}

/** Reviews since the card's last reset, the ones that define its current memory state. */
fun reviewsSinceLastReset(logs: List<FsrsReviewLog>, resets: List<Instant>): List<FsrsReviewLog> =
    splitAtResets(logs, resets).last()
