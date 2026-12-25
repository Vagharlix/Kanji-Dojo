package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common

import kotlinx.coroutines.flow.Flow
import ua.syt0r.kanji.core.srs.SrsDeckData
import ua.syt0r.kanji.core.srs.SrsDecksData
import ua.syt0r.kanji.core.suspended_property.SuspendedProperty
import ua.syt0r.kanji.presentation.common.ScreenPracticeType

/** Ce qui change entre les decks de lettres et ceux de vocabulaire. */
interface DeckDashboardSource<Item, DataType, Type : ScreenPracticeType> {

    val dataChangeFlow: Flow<Unit>
    val practiceTypes: Map<DataType, Type>
    val sortByTime: SuspendedProperty<Boolean>

    suspend fun getDecks(): SrsDecksData<out SrsDeckData<DataType, Item>, DataType>
    suspend fun mergeDecks(title: String, deckIds: List<Long>)
    suspend fun updateDeckPositions(deckIdToPositionMap: Map<Long, Int>)

    suspend fun getSelectedPracticeType(): Type
    suspend fun setSelectedPracticeType(practiceType: Type)

}
