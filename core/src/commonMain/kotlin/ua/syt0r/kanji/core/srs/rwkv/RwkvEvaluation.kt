package ua.syt0r.kanji.core.srs.rwkv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.datetime.Instant
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.srs.fsrs.Fsrs7
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfigurationRepository
import ua.syt0r.kanji.core.srs.fsrs.FsrsReviewRating
import kotlin.coroutines.coroutineContext
import kotlin.math.ln
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.measureTime
import kotlin.time.measureTimedValue
import ua.syt0r.kanji.core.srs.fsrs.cardKey

/**
 * Compares predictions with what the user really answered, by reading the history again from the
 * start: each review is predicted with nothing but the reviews before it.
 */
class RwkvEvaluation(
    private val store: RwkvModelStore,
    private val source: RwkvReviewSource,
    private val fsrsConfigurationRepository: FsrsConfigurationRepository
) {

    enum class Predictor { RwkvInstant, RwkvCurve, Fsrs7 }

    data class CalibrationPoint(val predicted: Double, val actual: Double, val reviews: Int)

    data class Score(
        val logLoss: Double,
        /** Same thing without the reviews of cards already seen on the same day */
        val logLossOtherDays: Double?,
        val calibration: List<CalibrationPoint>
    )

    data class Result(
        /** Predicted reviews */
        val reviews: Int,
        val cards: Int,
        val scores: Map<Predictor, Score>,
        /** Average time needed to predict one card on one thread */
        val predictionTime: Duration,
        /** Average time needed to learn from one answer */
        val answerTime: Duration,
        val statesBytes: Long
    )

    /** @return null when there is no model or nothing to predict */
    suspend fun evaluate(onProgress: (Float) -> Unit): Result? = withContext(Dispatchers.Default) {
        val instantModel = store.modelFor(RwkvRole.Instant) ?: return@withContext null
        val curveModel = store.modelFor(RwkvRole.Curve)
        val models = listOfNotNull(instantModel, curveModel).distinct()

        val runs = models.mapIndexed { index, model ->
            run(
                model = store.load(model),
                withInstant = model == instantModel,
                withCurve = model == curveModel,
                withFsrs = index == 0,
                onProgress = { onProgress((index + it) / models.size) }
            )
        }
        val first = runs.first()
        if (first.reviews == 0) return@withContext null

        Result(
            reviews = first.reviews,
            cards = first.cards,
            scores = runs.flatMap { it.scores.entries }.associate { it.key to it.value },
            predictionTime = first.predictionTime,
            answerTime = first.answerTime,
            statesBytes = runs.sumOf { it.statesBytes }
        )
    }

    private suspend fun run(
        model: RwkvModel,
        withInstant: Boolean,
        withCurve: Boolean,
        withFsrs: Boolean,
        onProgress: (Float) -> Unit
    ): Result {
        val configuration = fsrsConfigurationRepository.get()
        val fsrs = configuration.fsrs
        val calendar = source.calendar()
        val resets = source.resets()
        val reviews = source.all()

        val history = RwkvHistory(model)
        val predictor = history.Predictor()
        val collectors = buildMap {
            if (withInstant) put(Predictor.RwkvInstant, ScoreCollector())
            if (withCurve) put(Predictor.RwkvCurve, ScoreCollector())
            if (withFsrs) put(Predictor.Fsrs7, ScoreCollector())
        }
        val fsrsStates = HashMap<SrsCardKey, Pair<Fsrs7.MemoryState, Instant>>()

        var predictionTime = Duration.ZERO
        var answerTime = Duration.ZERO
        var predictions = 0
        var answers = 0

        reviews.forEachIndexed { index, item ->
            if (index % 64 == 0) {
                coroutineContext.ensureActive()
                onProgress(index.toFloat() / reviews.size)
            }
            val review = rwkvReview(history.entities, item, calendar, resets)
                ?: return@forEachIndexed
            val key = item.cardKey()
            val previous = fsrsStates[key]

            if (previous != null) {
                val (state, lastReview) = previous
                val isRecalled = item.grade > 1
                val isSameDay = calendar.dayNumber(lastReview) == review.day
                // The card was shown before it was answered
                val shownAt = maxOf(item.timestamp - item.duration, lastReview)
                val elapsed = shownAt - lastReview

                val (recall, time) = measureTimedValue {
                    predictor.recall(
                        review.ref,
                        shownAt.toEpochMilliseconds(),
                        calendar.dayNumber(shownAt)
                    )
                }
                predictionTime += time
                predictions++
                collectors[Predictor.RwkvInstant]?.add(recall.toDouble(), isRecalled, isSameDay)
                collectors[Predictor.RwkvCurve]?.let { collector ->
                    history.currentCurve(review.ref)?.let { curve ->
                        val seconds = elapsed.toDouble(DurationUnit.SECONDS)
                        collector.add(curve.recall(seconds), isRecalled, isSameDay)
                    }
                }
                collectors[Predictor.Fsrs7]?.add(
                    fsrs.retrievability(state, elapsed.toDouble(DurationUnit.DAYS)),
                    isRecalled,
                    isSameDay
                )
            }

            val rating = FsrsReviewRating.fromGrade(item.grade)
            val newState = if (previous == null) fsrs.initialState(rating)
            else fsrs.nextState(
                previous.first,
                (item.timestamp - previous.second).toDouble(DurationUnit.DAYS).coerceAtLeast(0.0),
                rating
            )
            fsrsStates[key] = newState to item.timestamp

            answerTime += measureTime { history.commit(review) }
            answers++
        }

        return Result(
            reviews = predictions,
            cards = fsrsStates.size,
            scores = if (predictions == 0) emptyMap() else collectors.mapValues { it.value.score() },
            predictionTime = if (predictions == 0) Duration.ZERO else predictionTime / predictions,
            answerTime = if (answers == 0) Duration.ZERO else answerTime / answers,
            statesBytes = history.statesSize()
        )
    }

    internal class ScoreCollector {

        private var loss = 0.0
        private var count = 0
        private var otherDaysLoss = 0.0
        private var otherDaysCount = 0
        private val predicted = DoubleArray(BINS)
        private val recalled = IntArray(BINS)
        private val counts = IntArray(BINS)

        fun add(prediction: Double, isRecalled: Boolean, isSameDay: Boolean) {
            val p = prediction.coerceIn(1e-5, 1 - 1e-5)
            val reviewLoss = -ln(if (isRecalled) p else 1 - p)
            loss += reviewLoss
            count++
            if (!isSameDay) {
                otherDaysLoss += reviewLoss
                otherDaysCount++
            }
            val bin = (p * BINS).toInt().coerceAtMost(BINS - 1)
            predicted[bin] += p
            counts[bin]++
            if (isRecalled) recalled[bin]++
        }

        fun score() = Score(
            logLoss = loss / count,
            logLossOtherDays = if (otherDaysCount == 0) null else otherDaysLoss / otherDaysCount,
            calibration = (0 until BINS).filter { counts[it] >= MIN_REVIEWS_PER_POINT }.map {
                CalibrationPoint(
                    predicted = predicted[it] / counts[it],
                    actual = recalled[it].toDouble() / counts[it],
                    reviews = counts[it]
                )
            }
        )

    }

    private companion object {
        const val BINS = 20
        /** With fewer reviews the observed rate mostly shows luck */
        const val MIN_REVIEWS_PER_POINT = 10
    }

}
