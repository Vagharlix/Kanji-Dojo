package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.letters_dashboard

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import ua.syt0r.kanji.core.srs.LetterPracticeType
import ua.syt0r.kanji.core.srs.LetterSrsDecksData
import ua.syt0r.kanji.core.srs.LetterSrsManager
import ua.syt0r.kanji.core.suspended_property.SuspendedProperty
import ua.syt0r.kanji.core.time.TimeUtils
import ua.syt0r.kanji.core.user_data.database.LetterPracticeRepository
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import ua.syt0r.kanji.presentation.common.ScreenLetterPracticeType
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common.DeckDashboardSource
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common.DeckDashboardViewModel

class LettersDashboardViewModel(
    viewModelScope: CoroutineScope,
    source: LettersDashboardSource,
    timeUtils: TimeUtils
) : DeckDashboardViewModel<String, LetterPracticeType, ScreenLetterPracticeType>(
    viewModelScope = viewModelScope,
    source = source,
    timeUtils = timeUtils
)

class LettersDashboardSource(
    private val srsManager: LetterSrsManager,
    private val practiceRepository: LetterPracticeRepository,
    private val appPreferences: PreferencesContract.AppPreferences
) : DeckDashboardSource<String, LetterPracticeType, ScreenLetterPracticeType> {

    override val dataChangeFlow: Flow<Unit> = srsManager.dataChangeFlow

    override val practiceTypes: Map<LetterPracticeType, ScreenLetterPracticeType> =
        ScreenLetterPracticeType.entries.associateBy { it.dataType }

    override val sortByTime: SuspendedProperty<Boolean> = appPreferences.letterDashboardSortByTime

    override suspend fun getDecks(): LetterSrsDecksData = srsManager.getDecks()

    override suspend fun mergeDecks(title: String, deckIds: List<Long>) =
        practiceRepository.createDeckAndMerge(title, deckIds)

    override suspend fun updateDeckPositions(deckIdToPositionMap: Map<Long, Int>) =
        practiceRepository.updateDeckPositions(deckIdToPositionMap)

    override suspend fun getSelectedPracticeType(): ScreenLetterPracticeType =
        ScreenLetterPracticeType.from(appPreferences.letterDashboardPracticeType.get())

    override suspend fun setSelectedPracticeType(practiceType: ScreenLetterPracticeType) =
        appPreferences.letterDashboardPracticeType.set(practiceType.preferencesType)

}
