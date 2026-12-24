package ua.syt0r.kanji.presentation.screen.main.screen.practice_common

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import ua.syt0r.kanji.core.analytics.AnalyticsManager
import ua.syt0r.kanji.core.debounceFirst
import ua.syt0r.kanji.core.srs.SessionCard
import ua.syt0r.kanji.core.srs.SessionRules
import ua.syt0r.kanji.core.srs.SessionStep
import ua.syt0r.kanji.core.srs.SrsAnswers
import ua.syt0r.kanji.core.srs.SrsCard
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.srs.SrsCardRepository
import ua.syt0r.kanji.core.srs.SrsItemStatus
import ua.syt0r.kanji.core.srs.SrsScheduler
import ua.syt0r.kanji.core.srs.StudyRules
import ua.syt0r.kanji.core.srs.answeredAt
import ua.syt0r.kanji.core.time.TimeUtils
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryRepository
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds


interface PracticeQueue<State, Descriptor> {

    val state: StateFlow<State>

    suspend fun initialize(items: List<Descriptor>)
    suspend fun submitAnswer(answer: PracticeAnswer)
    fun immediateFinish()

}

interface PracticeQueueItem<T : PracticeQueueItem<T>> {

    val srsCardKey: SrsCardKey
    val srsCard: SrsCard
    val deckId: Long
    val repeats: Int
    val totalMistakes: Int
    val data: Deferred<Any>

    fun copyForRepeat(answer: PracticeAnswer): T

}

data class PracticeQueueProgress(
    val pending: Int,
    val repeats: Int,
    val completed: Int
)

interface PracticeSummaryItem {
    val totalReviews: Deferred<Int>
    val nextInterval: Duration
}

abstract class BasePracticeQueue<State, Descriptor, QueueItem, SummaryItem>(
    private val practiceScope: CoroutineScope,
    protected val timeUtils: TimeUtils,
    protected val srsScheduler: SrsScheduler,
    protected val srsCardRepository: SrsCardRepository,
    private val reviewHistoryRepository: ReviewHistoryRepository,
    analyticsManager: AnalyticsManager
) : PracticeQueue<State, Descriptor>
        where QueueItem : PracticeQueueItem<QueueItem>,
              SummaryItem : PracticeSummaryItem {

    /**
     * Current card first. Answered cards stay at the end because they may come back,
     * see [SessionRules].
     */
    protected open lateinit var queue: MutableList<QueueItem>
    protected val summaryItems = mutableMapOf<SrsCardKey, SummaryItem>()

    protected lateinit var practiceStartInstant: Instant
    private lateinit var currentReviewStartInstant: Instant

    private val submittedAnswersChannel = Channel<PracticeAnswer>()

    private val _state: MutableStateFlow<State> = MutableStateFlow(value = this.getLoadingState())
    override val state: StateFlow<State> = _state

    private val reviewReporter = PracticeReviewReporter(analyticsManager)

    init {
        submittedAnswersChannel.consumeAsFlow()
            .debounceFirst()
            .onEach { handleAnswer(it) }
            .launchIn(practiceScope)
    }

    protected abstract suspend fun Descriptor.toQueueItem(): QueueItem
    protected abstract fun createSummaryItem(
        queueItem: QueueItem,
        totalReviews: Deferred<Int>
    ): SummaryItem

    private var answersCount = 0
    private val otherAnswersBefore = HashMap<SrsCardKey, Int>()

    /** Cards that the user chose although they weren't due, null until it's known */
    private var forcedCards: Set<SrsCardKey>? = null

    private var progress = PracticeQueueProgress(0, 0, 0)
    private var isFinished = false

    protected abstract fun getLoadingState(): State
    protected abstract fun getWaitingState(until: Instant): State
    protected abstract suspend fun getReviewState(item: QueueItem, answers: PracticeAnswers): State
    protected abstract fun getSummaryState(): State

    override suspend fun initialize(items: List<Descriptor>) {
        practiceStartInstant = timeUtils.now()
        queue = items.map { it.toQueueItem() }.toMutableList()
        countEarlierAnswers()
        updateState()
    }

    override suspend fun submitAnswer(answer: PracticeAnswer) {
        submittedAnswersChannel.send(answer)
    }

    override fun immediateFinish() {
        isFinished = true
        val isLoading = summaryItems.any { it.value.totalReviews.isCompleted.not() }
        if (isLoading) {
            _state.value = getLoadingState()
            practiceScope.launch {
                summaryItems.forEach { it.value.totalReviews.await() }
                _state.value = getSummaryState()
            }
        } else _state.value = getSummaryState()
    }

    protected fun getProgress(): PracticeQueueProgress = progress

    private fun getAnswers(answers: SrsAnswers): PracticeAnswers {
        return PracticeAnswers(
            again = PracticeAnswer(answers.again),
            hard = PracticeAnswer(answers.hard),
            good = PracticeAnswer(answers.good),
            easy = PracticeAnswer(answers.easy),
            passFailMode = answers.passFailMode
        )
    }

    private suspend fun handleAnswer(submittedAnswer: PracticeAnswer) {
        val item = queue.removeFirstOrNull() ?: return
        val instant = timeUtils.now()
        val reviewDuration = instant - currentReviewStartInstant

        // Les délais partent de la réponse, pas du moment où la carte est apparue
        val answer = submittedAnswer.run { copy(srsAnswer = srsAnswer.answeredAt(instant)) }
        val updatedItem = item.copyForRepeat(answer)

        // Saved first, the choice of the next card may depend on this answer
        srsCardRepository.update(item.srsCardKey, answer.srsAnswer.card)
        saveReviewHistory(item, answer, instant, reviewDuration)
        saveSummaryData(updatedItem)

        answersCount++
        otherAnswersBefore[item.srsCardKey] = -answersCount
        queue.add(updatedItem)

        updateState()
        reviewReporter.reportReview(updatedItem, answer, reviewDuration)
    }

    private suspend fun updateState() {
        while (!isFinished) {
            val rules = getStudyRules()
            val sessionRules = SessionRules(rules)
            val cards = queue.map { it.toSessionCard(rules) }
            progress = sessionRules.repeatsCount(cards).let { repeats ->
                PracticeQueueProgress(
                    pending = sessionRules.pendingCount(cards),
                    repeats = repeats,
                    completed = (summaryItems.size - repeats).coerceAtLeast(0)
                )
            }

            when (val step = sessionRules.next(cards)) {
                is SessionStep.Show -> {
                    if (step.index != 0) queue.add(0, queue.removeAt(step.index))
                    showItem(queue.first())
                    return
                }

                is SessionStep.Wait -> {
                    _state.value = getWaitingState(step.until)
                    delay((step.until - timeUtils.now()).coerceAtLeast(MIN_WAIT))
                }

                // Cards that aren't due yet come back in another session
                SessionStep.Finished -> immediateFinish()
            }
        }
    }

    private suspend fun showItem(item: QueueItem) {
        if (!item.data.isCompleted) {
            _state.value = getLoadingState()
        }
        val srsAnswers = srsScheduler.answers(
            key = item.srsCardKey,
            deckId = item.deckId,
            card = item.srsCard,
            reviewTime = timeUtils.now()
        )

        item.data.await()
        if (isFinished) return
        currentReviewStartInstant = timeUtils.now()

        _state.value = getReviewState(item, getAnswers(srsAnswers))

        queue.drop(1).firstOrNull { !it.data.isCompleted }?.data?.start()
    }

    private suspend fun getStudyRules(): StudyRules {
        val reviewedCards = queue.filter { it.srsCard.lastReview != null }.map { it.srsCardKey }
        val rules = srsScheduler.studyRules(reviewedCards, timeUtils.now())
        if (rules.usesInstant && forcedCards == null) {
            forcedCards = queue
                .filter {
                    it.repeats == 0 &&
                            rules.status(it.srsCardKey, it.srsCard) == SrsItemStatus.Done
                }
                .map { it.srsCardKey }
                .toSet()
        }
        return rules
    }

    private fun QueueItem.toSessionCard(rules: StudyRules) = SessionCard(
        key = srsCardKey,
        card = srsCard,
        isUntouched = repeats == 0,
        otherAnswers = answersCount + (otherAnswersBefore[srsCardKey] ?: 0),
        isForced = rules.usesInstant && forcedCards?.contains(srsCardKey) == true
    )

    /** At least one answer was given to each card reviewed later, before this session */
    private suspend fun countEarlierAnswers() {
        val reviewTimes = srsCardRepository.getAll().values.mapNotNull { it.lastReview }.sorted()
        queue.forEach { item ->
            val lastReview = item.srsCard.lastReview ?: return@forEach
            val position = reviewTimes.binarySearch(lastReview)
            if (position >= 0) {
                otherAnswersBefore[item.srsCardKey] = reviewTimes.lastIndex - position
            }
        }
    }

    private fun saveSummaryData(queueItem: QueueItem) {
        val summaryItem = createSummaryItem(
            queueItem = queueItem,
            totalReviews = practiceScope.async {
                queueItem.srsCardKey.run {
                    reviewHistoryRepository.getTotalReviewCount(itemKey, practiceType).toInt()
                }
            }
        )
        summaryItems[queueItem.srsCardKey] = summaryItem
    }

    private suspend fun saveReviewHistory(
        queueItem: QueueItem,
        answer: PracticeAnswer,
        reviewStart: Instant,
        reviewDuration: Duration
    ) {
        val item = ReviewHistoryItem(
            key = queueItem.srsCardKey.itemKey,
            practiceType = queueItem.srsCardKey.practiceType,
            timestamp = reviewStart,
            duration = reviewDuration,
            grade = answer.srsAnswer.grade,
            mistakes = answer.mistakes,
            deckId = queueItem.deckId
        )
        reviewHistoryRepository.addReview(item)
    }

    private companion object {
        val MIN_WAIT = 100.milliseconds
    }

}

private class PracticeReviewReporter<T : PracticeQueueItem<*>>(
    private val analyticsManager: AnalyticsManager
) {

    fun reportReview(
        item: T,
        answer: PracticeAnswer,
        reviewDuration: Duration
    ) {
        analyticsManager.sendEvent("review") {
            put("key", item.srsCardKey.itemKey)
            put("practice_type", item.srsCardKey.practiceType)
            put("duration", reviewDuration.inWholeMilliseconds)
            put("mistakes", answer.mistakes)
            put("repeats", item.srsCard.fsrsCard.repeats)
            put("lapses", item.srsCard.fsrsCard.lapses)
        }
    }

}
