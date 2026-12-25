package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common

import androidx.compose.runtime.MutableState
import ua.syt0r.kanji.presentation.common.ScreenPracticeType
import kotlin.time.Duration


data class DeckStudyProgress<T>(
    val all: List<T>,
    val completed: List<T>,
    val due: List<T>,
    val new: List<T>,
    val dailyNew: List<T>,
    val dailyDue: List<T>,
) {

    fun completionPercentage(): Float = when {
        all.isEmpty() -> 100f
        else -> (completed.size + due.size).toFloat() / all.size * 100
    }

}

data class DeckDashboardItem<Item, Type : ScreenPracticeType>(
    val deckId: Long,
    val title: String,
    val position: Int,
    val elapsedSinceLastReview: Duration?,
    val studyProgress: Map<Type, DeckStudyProgress<Item>>
)

data class DeckDashboardContent<Item, Type : ScreenPracticeType>(
    val listState: DeckDashboardListState<Item, Type>,
    val practiceTypeItems: List<DeckDashboardPracticeTypeItem<Type>>,
    val selectedPracticeTypeItem: MutableState<DeckDashboardPracticeTypeItem<Type>>
)

data class DeckDashboardListState<Item, Type : ScreenPracticeType>(
    val items: List<DeckDashboardItem<Item, Type>>,
    val sortByReviewTime: Boolean,
    val showDailyNewIndicator: Boolean,
    val mode: MutableState<DeckDashboardListMode>
)

sealed interface DeckDashboardListMode {

    object Browsing : DeckDashboardListMode

    data class MergeMode(
        val selected: MutableState<Set<Long>>,
        val title: MutableState<String>
    ) : DeckDashboardListMode

    data class SortMode(
        val reorderedList: MutableState<List<DeckDashboardItem<*, *>>>,
        val sortByReviewTime: MutableState<Boolean>
    ) : DeckDashboardListMode

}

data class DecksMergeRequestData(
    val title: String,
    val deckIds: List<Long>
)

data class DecksSortRequestData(
    val reorderedList: List<DeckDashboardItem<*, *>>,
    val sortByTime: Boolean
)