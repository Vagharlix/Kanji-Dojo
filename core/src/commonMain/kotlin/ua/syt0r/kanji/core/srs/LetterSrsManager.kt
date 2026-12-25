package ua.syt0r.kanji.core.srs

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.datetime.LocalDate
import ua.syt0r.kanji.core.user_data.database.LetterPracticeRepository
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryRepository
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import kotlin.time.Instant

interface LetterSrsManager {
    val dataChangeFlow: SharedFlow<Unit>
    suspend fun getDecks(): LetterSrsDecksData
    suspend fun getDeck(deckId: Long): LetterSrsDeck
}

typealias LetterSrsDecksData = SrsDecksData<LetterSrsDeck, LetterPracticeType>
typealias LetterSrsDeckDescriptor = SrsDeckDescriptor<String, LetterPracticeType>
typealias LetterSrsDeckProgress = SrsDeckProgress<String>

data class LetterSrsDeck(
    override val id: Long,
    override val title: String,
    override val position: Int,
    override val items: List<String>,
    override val lastReview: Instant?,
    override val progressMap: Map<LetterPracticeType, LetterSrsDeckProgress>
) : SrsDeckData<LetterPracticeType, String>

class DefaultLetterSrsManager(
    private val practiceRepository: LetterPracticeRepository,
    private val srsCardRepository: SrsCardRepository,
    dependencies: SrsManagerDependencies,
    private val appPreferences: PreferencesContract.AppPreferences,
    reviewHistoryRepository: ReviewHistoryRepository,
    coroutineScope: CoroutineScope
) : SrsManager<String, LetterPracticeType, LetterSrsDeck>(
    deckChangesFlow = practiceRepository.changesFlow,
    srsChangesFlow = srsCardRepository.changesFlow,
    dependencies = dependencies,
    reviewHistoryRepository = reviewHistoryRepository,
    coroutineScope = coroutineScope
), LetterSrsManager {

    override val practiceTypes: List<LetterPracticeType> = LetterPracticeType.entries

    override fun getSrsKey(practiceType: LetterPracticeType, item: String): SrsCardKey =
        practiceType.toSrsKey(item)

    override suspend fun getDecks(): LetterSrsDecksData {
        return getDecksInternal()
    }

    override suspend fun getDeck(deckId: Long): LetterSrsDeck {
        return getDecksInternal().decks.first { it.id == deckId }
    }

    override suspend fun getDeckDescriptors(): List<LetterSrsDeckDescriptor> {
        val resets = srsCardRepository.getResets()
        return practiceRepository.getDecks().map {
            createDeckDescriptor(
                id = it.id,
                title = it.name,
                position = it.position,
                items = practiceRepository.getDeckCharacters(it.id),
                resets = resets
            )
        }
    }

    override suspend fun getDeckSortConfiguration(): DeckSortConfiguration {
        return DeckSortConfiguration(
            sortByReviewDate = appPreferences.letterDashboardSortByTime.get()
        )
    }

    override suspend fun getDeckLimit(
        configuration: DailyLimitConfiguration,
        newDoneToday: Int,
        dueDoneToday: Int
    ): DeckLimit.EnabledDeckLimit {
        return when {
            configuration.isLetterLimitCombined -> DeckLimit.Combined(
                limit = configuration.letterCombinedLimit,
                newDone = newDoneToday,
                dueDone = dueDoneToday
            )

            else -> DeckLimit.Separate(
                limitsMap = configuration.letterSeparatedLimit
            )
        }
    }

    override suspend fun createDeck(
        deckDescriptor: LetterSrsDeckDescriptor,
        deckLimit: DeckLimit,
        currentSrsDate: LocalDate
    ): LetterSrsDeck {
        return LetterSrsDeck(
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
