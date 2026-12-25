package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.vocab_dashboard

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import ua.syt0r.kanji.core.srs.VocabPracticeType
import ua.syt0r.kanji.core.srs.VocabSrsDecksData
import ua.syt0r.kanji.core.srs.VocabSrsManager
import ua.syt0r.kanji.core.suspended_property.SuspendedProperty
import ua.syt0r.kanji.core.time.TimeUtils
import ua.syt0r.kanji.core.user_data.database.VocabPracticeRepository
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import ua.syt0r.kanji.presentation.common.ScreenVocabPracticeType
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common.DeckDashboardSource
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common.DeckDashboardViewModel

class VocabDashboardViewModel(
    viewModelScope: CoroutineScope,
    source: VocabDashboardSource,
    timeUtils: TimeUtils
) : DeckDashboardViewModel<Long, VocabPracticeType, ScreenVocabPracticeType>(
    viewModelScope = viewModelScope,
    source = source,
    timeUtils = timeUtils
)

class VocabDashboardSource(
    private val srsManager: VocabSrsManager,
    private val practiceRepository: VocabPracticeRepository,
    private val appPreferences: PreferencesContract.AppPreferences
) : DeckDashboardSource<Long, VocabPracticeType, ScreenVocabPracticeType> {

    override val dataChangeFlow: Flow<Unit> = srsManager.dataChangeFlow

    override val practiceTypes: Map<VocabPracticeType, ScreenVocabPracticeType> =
        ScreenVocabPracticeType.entries.associateBy { it.dataType }

    override val sortByTime: SuspendedProperty<Boolean> = appPreferences.vocabDashboardSortByTime

    override suspend fun getDecks(): VocabSrsDecksData = srsManager.getDecks()

    override suspend fun mergeDecks(title: String, deckIds: List<Long>) =
        practiceRepository.mergeDecks(title, deckIds)

    override suspend fun updateDeckPositions(deckIdToPositionMap: Map<Long, Int>) =
        practiceRepository.updateDeckPositions(deckIdToPositionMap)

    override suspend fun getSelectedPracticeType(): ScreenVocabPracticeType =
        ScreenVocabPracticeType.from(appPreferences.vocabDashboardPracticeType.get())

    override suspend fun setSelectedPracticeType(practiceType: ScreenVocabPracticeType) =
        appPreferences.vocabDashboardPracticeType.set(practiceType.preferencesType)

}
