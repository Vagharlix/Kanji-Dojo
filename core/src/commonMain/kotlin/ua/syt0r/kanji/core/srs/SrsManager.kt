package ua.syt0r.kanji.core.srs

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import ua.syt0r.kanji.core.logger.Logger
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfigurationRepository
import ua.syt0r.kanji.core.srs.rwkv.RwkvService
import ua.syt0r.kanji.core.time.TimeUtils
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryRepository
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.measureTime

/** What every manager needs to tell which cards are due */
class SrsManagerDependencies(
    val dailyLimitManager: DailyLimitManager,
    val timeUtils: TimeUtils,
    val appPreferences: PreferencesContract.AppPreferences,
    val fsrsConfigurationRepository: FsrsConfigurationRepository,
    val srsScheduler: SrsScheduler,
    val srsCardRepository: SrsCardRepository,
    val rwkvService: RwkvService
)

abstract class SrsManager<ItemType, PracticeType, Deck>(
    deckChangesFlow: SharedFlow<Unit>,
    srsChangesFlow: SharedFlow<Unit>,
    private val dependencies: SrsManagerDependencies,
    private val reviewHistoryRepository: ReviewHistoryRepository,
    private val coroutineScope: CoroutineScope
) where PracticeType : ua.syt0r.kanji.core.srs.PracticeType,
        Deck : SrsDeckData<PracticeType, ItemType> {

    private var cache: SrsDecksData<Deck, PracticeType>? = null

    private val dailyLimitManager = dependencies.dailyLimitManager
    private val timeUtils = dependencies.timeUtils

    private lateinit var rules: StudyRules

    private var refreshJob: Job? = null

    private val _dataChangeFlow = MutableSharedFlow<Unit>()
    val dataChangeFlow: SharedFlow<Unit> = _dataChangeFlow

    init {
        merge(
            deckChangesFlow,
            srsChangesFlow,
            dailyLimitManager.changesFlow,
            dependencies.appPreferences.dailyResetTime.onModified.map { },
            dependencies.fsrsConfigurationRepository.changes,
            dependencies.rwkvService.changes
        )
            .onEach {
                cache = null
                _dataChangeFlow.emit(Unit)
            }
            .launchIn(coroutineScope)
    }

    protected abstract val practiceTypes: List<PracticeType>

    protected abstract fun getSrsKey(practiceType: PracticeType, item: ItemType): SrsCardKey

    protected abstract suspend fun getDeckDescriptors(): List<SrsDeckDescriptor<ItemType, PracticeType>>
    protected abstract suspend fun getDeckSortConfiguration(): DeckSortConfiguration
    protected abstract suspend fun getDeckLimit(
        configuration: DailyLimitConfiguration,
        newDoneToday: Int,
        dueDoneToday: Int
    ): DeckLimit.EnabledDeckLimit

    abstract suspend fun createDeck(
        deckDescriptor: SrsDeckDescriptor<ItemType, PracticeType>,
        deckLimit: DeckLimit,
        currentSrsDate: LocalDate
    ): Deck

    protected suspend fun createDeckDescriptor(
        id: Long,
        title: String,
        position: Int,
        items: List<ItemType>,
        resets: Map<SrsCardKey, List<Instant>>
    ): SrsDeckDescriptor<ItemType, PracticeType> {
        val historyStats = reviewHistoryRepository
            .getReviewHistoryStatsForKeys(keys = items.map { it.toString() })

        val itemsDataMap = practiceTypes.associateWith { practiceType ->
            val itemsData: Map<ItemType, SrsCardData> = items.associateWith { item ->
                val key = getSrsKey(practiceType, item)
                val card = dependencies.srsCardRepository.get(key)
                val practiceTypeStat = historyStats[key.itemKey]?.practiceTypeToDataMap
                    ?.get(key.practiceType)
                val firstReview = reviewHistoryRepository.firstReviewSinceReset(
                    key, card, practiceTypeStat?.firstReview, resets[key]
                )
                SrsCardData(
                    key = key,
                    card = card,
                    status = getSrsStatus(key, card),
                    lapses = card?.fsrsCard?.lapses ?: 0,
                    repeats = card?.fsrsCard?.repeats ?: 0,
                    firstReview = firstReview,
                    firstReviewSrsDate = firstReview?.toSrsDate(),
                    lastReview = card?.lastReview,
                    lastReviewSrsDate = card?.lastReview?.toSrsDate(),
                    expectedReviewDate = card?.expectedReview?.toSrsDate()
                )
            }
            PracticeTypeDeckData(itemsData = itemsData)
        }

        return SrsDeckDescriptor(
            id = id,
            title = title,
            position = position,
            lastReview = historyStats
                .flatMap { it.value.practiceTypeToDataMap.values }
                .maxOfOrNull { it.lastReview },
            items = items,
            itemsData = itemsDataMap
        )
    }

    private suspend fun getDecksComparator(): Comparator<SrsDeckDescriptor<ItemType, PracticeType>> {
        val deckSortConfiguration = getDeckSortConfiguration()
        return when {
            deckSortConfiguration.sortByReviewDate -> compareByDescending { it.lastReview }
            else -> compareByDescending { it.position }
        }
    }

    protected suspend fun getDecksInternal(): SrsDecksData<Deck, PracticeType> {
        cache?.let { return it }

        val practiceTypeValues = practiceTypes.map { it.srsPracticeType.value }.toSet()
        val now = timeUtils.now()
        val rulesTime = measureTime {
            rules = dependencies.srsScheduler.studyRules(
                cards = dependencies.srsCardRepository.getAll().keys
                    .filter { it.practiceType in practiceTypeValues },
                now = now
            )
        }
        Logger.d("rulesTime[$rulesTime]")

        val deckDescriptors: List<SrsDeckDescriptor<ItemType, PracticeType>>

        // TODO optimize
        val descriptorsLoadingTime = measureTime {
            deckDescriptors = getDeckDescriptors().sortedWith(getDecksComparator())
        }
        Logger.d("descriptorsLoadingTime[$descriptorsLoadingTime]")

        val cardsMap: Map<SrsCardKey, SrsCardData> = deckDescriptors
            .flatMap { deckDescriptor ->
                deckDescriptor.itemsData.flatMap { (_, data) ->
                    data.itemsData.map { (_, data) -> data }
                }
            }
            .associateBy { it.key }
            .toList()
            .sortedByDescending { (_, data) -> data.lastReview }
            .toMap()

        val currentSrsDate = rules.due.today

        val cardsReviewedToday: Map<SrsCardKey, SrsCardData> = cardsMap
            .filter { (_, cardData) -> cardData.lastReview?.toSrsDate() == currentSrsDate }

        val newCardsReviewedToday: Map<SrsCardKey, SrsCardData> = cardsReviewedToday
            .filter { (_, cardData) -> cardData.firstReview?.toSrsDate() == currentSrsDate }

        val dueCardsReviewedToday: Map<SrsCardKey, SrsCardData> =
            cardsReviewedToday.minus(newCardsReviewedToday.keys)

        val isDailyLimitEnabled = dailyLimitManager.isEnabled()
        val dailyLimitConfiguration = dailyLimitManager.getConfiguration()

        val deckLimit = when {
            !isDailyLimitEnabled -> DeckLimit.Disabled
            else -> getDeckLimit(
                configuration = dailyLimitConfiguration,
                newDoneToday = newCardsReviewedToday.size,
                dueDoneToday = dueCardsReviewedToday.size
            )
        }

        val decks = deckDescriptors.map { createDeck(it, deckLimit, currentSrsDate) }

        val dailyProgress: SrsDailyProgress<PracticeType> = getDailyProgress(
            newCardsReviewedToday = newCardsReviewedToday,
            dueCardsReviewedToday = dueCardsReviewedToday,
            decks = decks,
            deckLimit = deckLimit
        )

        return SrsDecksData(
            decks = decks,
            dailyLimitEnabled = isDailyLimitEnabled,
            dailyLimitConfiguration = dailyLimitConfiguration,
            dailyProgress = dailyProgress,
            uniqueCardsCount = decks.flatMap { it.items }.distinct().size
        ).also {
            cache = it
            scheduleRefresh(getNextRefreshTime(cardsMap.values, now))
        }
    }

    /** Earliest moment the counts change without any answer: a card that waited becomes due. */
    private fun getNextRefreshTime(cards: Collection<SrsCardData>, now: Instant): Instant? {
        // With RWKV-Instant nobody knows when a card becomes due, so that it's asked regularly
        val instantRefresh = if (rules.usesInstant) now + INSTANT_REFRESH_PERIOD else null
        val nextDue = cards
            .mapNotNull { data -> data.card?.let { rules.becomesDueAt(data.key, it) } }
            .minOrNull()
        return listOfNotNull(instantRefresh, nextDue).minOrNull()
    }

    private fun scheduleRefresh(time: Instant?) {
        refreshJob?.cancel()
        if (time == null) return
        refreshJob = coroutineScope.launch {
            delay((time - timeUtils.now()).coerceAtLeast(Duration.ZERO))
            cache = null
            // À part : le premier écran prévenu relance cette attente et l'annulerait,
            // avant que les autres écrans soient prévenus
            coroutineScope.launch { _dataChangeFlow.emit(Unit) }
        }
    }

    private fun Instant.toSrsDate(): LocalDate = rules.due.calendar.date(this)

    /** See [StudyRules]. */
    private fun getSrsStatus(key: SrsCardKey, srsCard: SrsCard?): SrsItemStatus =
        rules.status(key, srsCard)

    /**
     * Reviews that RWKV-Instant doesn't ask for but that are needed to reach the minimum
     * number of daily reviews of the deck: the ones with the lowest recall.
     */
    private fun getReviewsForMinimum(
        itemsData: Map<ItemType, SrsCardData>,
        done: List<ItemType>,
        dueCount: Int,
        today: LocalDate
    ): List<ItemType> {
        if (!rules.usesInstant) return emptyList()
        val reviewedToday = itemsData.values
            .count { it.lastReview?.toSrsDate() == today && it.firstReview?.toSrsDate() != today }
        val missing = rules.configuration.instant.minimumReviews - reviewedToday - dueCount
        if (missing <= 0) return emptyList()
        return done
            .filter { item ->
                val data = itemsData.getValue(item)
                rules.instantRecall(data.key, data.card!!) != null &&
                        !rules.due.isReviewedToday(data.card)
            }
            .sortedBy { itemsData.getValue(it).run { rules.instantRecall(key, card!!)!! } }
            .take(missing)
    }

    protected fun PracticeTypeDeckData<ItemType>.toProgress(
        deckLimit: DeckLimit,
        practiceType: PracticeType,
        today: LocalDate
    ): SrsDeckProgress<ItemType> {

        val done = mutableListOf<ItemType>()
        val due = mutableListOf<ItemType>()
        val new = mutableListOf<ItemType>()

        itemsData.forEach { (item, cardData) ->
            val list = when (cardData.status) {
                SrsItemStatus.Done -> done
                SrsItemStatus.Review -> due
                SrsItemStatus.New -> new
            }
            list.add(item)
        }

        val newToday: Int
        val dueToday: Int

        when (deckLimit) {
            is DeckLimit.Disabled -> {
                newToday = 0
                dueToday = 0
            }

            is DeckLimit.Combined -> {
                newToday = deckLimit.newDone
                dueToday = deckLimit.dueDone
            }

            is DeckLimit.Separate -> {
                val newTodayTmp = itemsData
                    .filter { it.value.firstReview?.toSrsDate() == today }
                newToday = newTodayTmp.size
                dueToday = itemsData
                    .filter { it.value.lastReview?.toSrsDate() == today }
                    .minus(newToday)
                    .size
            }
        }

        val practiceLimit = deckLimit.getLimit(practiceType)
        val newLeft = (practiceLimit.new - newToday).coerceAtLeast(0)
        val dueLeft = (practiceLimit.due - dueToday).coerceAtLeast(0)

        val (unlimited, limited) = rules
            .sortReviews(due) { itemsData.getValue(it).run { key to card!! } }
            .partition { itemsData.getValue(it).run { rules.ignoresReviewLimit(key, card!!) } }
        val pulledForward = getReviewsForMinimum(itemsData, done, due.size, today)

        return SrsDeckProgress(
            itemsData = itemsData,
            done = done,
            due = due,
            new = new,
            dailyNew = new.take(newLeft),
            dailyDue = unlimited + (limited + pulledForward).take(dueLeft),
            dailyDueUnlimited = unlimited.toSet()
        )
    }

    private fun getDailyProgress(
        newCardsReviewedToday: Map<SrsCardKey, SrsCardData>,
        dueCardsReviewedToday: Map<SrsCardKey, SrsCardData>,
        decks: List<Deck>,
        deckLimit: DeckLimit,
    ): SrsDailyProgress<PracticeType> {
        // Révisions auxquelles la limite ne s'applique pas
        val unlimitedDue: Map<PracticeType, Int> = practiceTypes.associateWith { practiceType ->
            decks
                .flatMap { deck -> deck.progressMap.getValue(practiceType).dailyDueUnlimited }
                .distinct()
                .size
        }

        val leftoversByPracticeTypeMap = practiceTypes.associateWith { practiceType ->
            val limit = deckLimit.getLimit(practiceType)
            val newReviewedByPracticeType = newCardsReviewedToday
                .filter { it.key.practiceType == practiceType.srsPracticeType.value }
            val dueReviewedByPracticeType = dueCardsReviewedToday
                .filter { it.key.practiceType == practiceType.srsPracticeType.value }
            val newLeft = (limit.new - newReviewedByPracticeType.size).coerceAtLeast(0)
            val dueLeft = (limit.due - dueReviewedByPracticeType.size).coerceAtLeast(0)
            DailyLeftover(
                new = decks
                    .flatMap { deck -> deck.progressMap.getValue(practiceType).dailyNew }
                    .distinct()
                    .size
                    .coerceAtMost(newLeft),
                due = decks
                    .map { deck -> deck.progressMap.getValue(practiceType) }
                    .let { progress ->
                        val unlimited = progress.flatMap { it.dailyDueUnlimited }.toSet()
                        val limited = progress.flatMap { it.dailyDue }.toSet() - unlimited
                        unlimited.size + limited.size.coerceAtMost(dueLeft)
                    }
            )
        }

        val leftoversList = leftoversByPracticeTypeMap.toList()

        val totalLeftover = when (deckLimit) {
            is DeckLimit.Combined -> DailyLeftover(
                new = leftoversList.sumOf { it.second.new }.coerceAtMost(deckLimit.limit.new),
                due = unlimitedDue.values.sum() + leftoversList
                    .sumOf { (practiceType, leftover) ->
                        leftover.due - unlimitedDue.getValue(practiceType)
                    }
                    .coerceAtMost(deckLimit.limit.due)
            )

            DeckLimit.Disabled,
            is DeckLimit.Separate -> DailyLeftover(
                new = leftoversList.sumOf { (practiceType, leftover) ->
                    val limit = deckLimit.getLimit(practiceType).new
                    leftover.new.coerceAtMost(limit)
                },
                due = leftoversList.sumOf { (practiceType, leftover) ->
                    val limit = deckLimit.getLimit(practiceType).due
                    val unlimited = unlimitedDue.getValue(practiceType)
                    unlimited + (leftover.due - unlimited).coerceAtMost(limit)
                }
            )
        }

        return SrsDailyProgress(
            newReviewed = newCardsReviewedToday.size,
            dueReviewed = dueCardsReviewedToday.size,
            leftoversByPracticeTypeMap = leftoversByPracticeTypeMap,
            totalLeftover = totalLeftover
        )
    }

    private companion object {
        val INSTANT_REFRESH_PERIOD = 10.minutes
    }

}
