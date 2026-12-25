package ua.syt0r.kanji.core.srs

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.datetime.LocalDate
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryRepository
import ua.syt0r.kanji.core.user_data.database.VocabPracticeRepository
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import kotlin.time.Instant

interface VocabSrsManager {
    val dataChangeFlow: SharedFlow<Unit>
    suspend fun getDecks(): VocabSrsDecksData
    suspend fun getDeck(deckId: Long): VocabSrsDeck
}

typealias VocabSrsDecksData = SrsDecksData<VocabSrsDeck, VocabPracticeType>
typealias VocabSrsDeckDescriptor = SrsDeckDescriptor<Long, VocabPracticeType>
typealias VocabSrsDeckProgress = SrsDeckProgress<Long>

data class VocabSrsDeck(
    override val id: Long,
    override val title: String,
    override val position: Int,
    override val items: List<Long>,
    override val lastReview: Instant?,
    override val progressMap: Map<VocabPracticeType, VocabSrsDeckProgress>
) : SrsDeckData<VocabPracticeType, Long>

class DefaultVocabSrsManager(
    private val practiceRepository: VocabPracticeRepository,
    private val srsCardRepository: SrsCardRepository,
    dependencies: SrsManagerDependencies,
    private val appPreferences: PreferencesContract.AppPreferences,
    reviewHistoryRepository: ReviewHistoryRepository,
    coroutineScope: CoroutineScope
) : SrsManager<Long, VocabPracticeType, VocabSrsDeck>(
    deckChangesFlow = practiceRepository.changesFlow,
    srsChangesFlow = srsCardRepository.changesFlow,
    dependencies = dependencies,
    reviewHistoryRepository = reviewHistoryRepository,
    coroutineScope = coroutineScope
), VocabSrsManager {

    override val practiceTypes: List<VocabPracticeType> = VocabPracticeType.entries

    override fun getSrsKey(practiceType: VocabPracticeType, item: Long): SrsCardKey =
        practiceType.toSrsKey(item)

    override suspend fun getDecks(): VocabSrsDecksData {
        return getDecksInternal()
    }

    override suspend fun getDeck(deckId: Long): VocabSrsDeck {
        return getDecksInternal().decks.first { it.id == deckId }
    }

    override suspend fun getDeckDescriptors(): List<VocabSrsDeckDescriptor> {
        val resets = srsCardRepository.getResets()
        return practiceRepository.getDecks().map {
            createDeckDescriptor(
                id = it.id,
                title = it.title,
                position = it.position,
                items = practiceRepository.getCardIdList(it.id),
                resets = resets
            )
        }
    }

    override suspend fun getDeckSortConfiguration(): DeckSortConfiguration {
        return DeckSortConfiguration(
            sortByReviewDate = appPreferences.vocabDashboardSortByTime.get()
        )
    }

    override suspend fun getDeckLimit(
        configuration: DailyLimitConfiguration,
        newDoneToday: Int,
        dueDoneToday: Int
    ): DeckLimit.EnabledDeckLimit {
        return when {
            configuration.isVocabLimitCombined -> DeckLimit.Combined(
                limit = configuration.vocabCombinedLimit,
                newDone = newDoneToday,
                dueDone = dueDoneToday
            )

            else -> DeckLimit.Separate(
                limitsMap = configuration.vocabSeparatedLimit
            )
        }
    }

    override suspend fun createDeck(
        deckDescriptor: VocabSrsDeckDescriptor,
        deckLimit: DeckLimit,
        currentSrsDate: LocalDate
    ): VocabSrsDeck {
        return VocabSrsDeck(
            id = deckDescriptor.id,
            title = deckDescriptor.title,
            position = deckDescriptor.position,
            lastReview = deckDescriptor.lastReview,
            items = deckDescriptor.items,
            progressMap = deckDescriptor.itemsData.mapValues { (practiceType, deckData) ->
                deckData.toProgress(deckLimit, practiceType, currentSrsDate)
            }
        )
    }

}