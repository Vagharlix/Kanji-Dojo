package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import ua.syt0r.kanji.core.RefreshableData
import ua.syt0r.kanji.core.refreshableDataFlow
import ua.syt0r.kanji.core.srs.SrsDeckProgress
import ua.syt0r.kanji.core.time.TimeUtils
import ua.syt0r.kanji.presentation.LifecycleAwareViewModel
import ua.syt0r.kanji.presentation.LifecycleState
import ua.syt0r.kanji.presentation.common.ScreenPracticeType
import kotlin.time.Duration.Companion.seconds

@OptIn(FlowPreview::class)
abstract class DeckDashboardViewModel<Item, DataType, Type : ScreenPracticeType>(
    private val viewModelScope: CoroutineScope,
    private val source: DeckDashboardSource<Item, DataType, Type>,
    private val timeUtils: TimeUtils
) : LifecycleAwareViewModel {

    private val sortRequestsChannel = Channel<DecksSortRequestData>()

    private val _content = MutableStateFlow<DeckDashboardContent<Item, Type>?>(null)

    /** `null` pendant le chargement. */
    val content: StateFlow<DeckDashboardContent<Item, Type>?> = _content

    override val lifecycleState: MutableStateFlow<LifecycleState> =
        MutableStateFlow(LifecycleState.Hidden)

    init {

        refreshableDataFlow(
            dataChangeFlow = source.dataChangeFlow,
            lifecycleState = lifecycleState,
            valueProvider = { loadListState() }
        )
            .onEach { data ->
                _content.value = when (data) {
                    is RefreshableData.Loading -> null
                    is RefreshableData.Loaded -> createContent(data.value)
                }
            }
            .launchIn(viewModelScope)

        sortRequestsChannel.consumeAsFlow()
            // To avoid infinite loading when rapidly clicking on apply sort button
            .debounce(1.seconds)
            .onEach { updateDecksOrder(it) }
            .launchIn(viewModelScope)
    }

    fun mergeDecks(data: DecksMergeRequestData) {
        _content.value = null
        viewModelScope.launch { source.mergeDecks(data.title, data.deckIds) }
    }

    fun sortDecks(data: DecksSortRequestData) {
        _content.value = null
        viewModelScope.launch { sortRequestsChannel.send(data) }
    }

    private suspend fun loadListState(): DeckDashboardListState<Item, Type> {
        val decksData = source.getDecks()
        val now = timeUtils.now()
        return DeckDashboardListState(
            items = decksData.decks.map { deck ->
                DeckDashboardItem(
                    deckId = deck.id,
                    title = deck.title,
                    position = deck.position,
                    elapsedSinceLastReview = deck.lastReview?.let { now - it },
                    studyProgress = deck.progressMap
                        .map { (type, progress) ->
                            source.practiceTypes.getValue(type) to progress.toStudyProgress()
                        }
                        .toMap()
                )
            },
            sortByReviewTime = source.sortByTime.get(),
            showDailyNewIndicator = decksData.dailyLimitEnabled,
            mode = mutableStateOf(DeckDashboardListMode.Browsing)
        )
    }

    private suspend fun createContent(
        listState: DeckDashboardListState<Item, Type>
    ): DeckDashboardContent<Item, Type> {
        val practiceTypeItems = source.practiceTypes.values.map { practiceType ->
            DeckDashboardPracticeTypeItem(
                practiceType = practiceType,
                hasPendingReviews = listState.items.any {
                    it.studyProgress.getValue(practiceType).run {
                        dailyNew.isNotEmpty() || dailyDue.isNotEmpty()
                    }
                }
            )
        }

        val selectedPracticeType = source.getSelectedPracticeType()
        val selectedItemState = mutableStateOf(
            practiceTypeItems.first { it.practiceType == selectedPracticeType }
        )

        snapshotFlow { selectedItemState.value }
            .map { it.practiceType }
            .onEach { source.setSelectedPracticeType(it) }
            .launchIn(viewModelScope)

        return DeckDashboardContent(
            listState = listState,
            practiceTypeItems = practiceTypeItems,
            selectedPracticeTypeItem = selectedItemState
        )
    }

    private suspend fun updateDecksOrder(data: DecksSortRequestData) {
        source.sortByTime.set(data.sortByTime)
        source.updateDeckPositions(
            deckIdToPositionMap = data.reorderedList.reversed()
                .mapIndexed { index, item -> item.deckId to index }
                .toMap()
        )
    }

    private fun SrsDeckProgress<Item>.toStudyProgress() = DeckStudyProgress(
        all = itemsData.keys.toList(),
        completed = done,
        due = due,
        new = new,
        dailyNew = dailyNew,
        dailyDue = dailyDue
    )

}
