package ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import ua.syt0r.kanji.presentation.common.ScreenPracticeType
import ua.syt0r.kanji.presentation.common.rememberExtraListSpacerState
import ua.syt0r.kanji.presentation.common.theme.snapSizeTransform
import ua.syt0r.kanji.presentation.common.ui.FancyLoading

/** @param content `null` pendant le chargement */
@Composable
fun <Item, Type : ScreenPracticeType> DeckDashboardScreenUI(
    content: State<DeckDashboardContent<Item, Type>?>,
    mergeDecks: (DecksMergeRequestData) -> Unit,
    sortDecks: (DecksSortRequestData) -> Unit,
    navigateToDeckDetails: (DeckDashboardItem<Item, Type>) -> Unit,
    navigateToDeckEdit: (DeckDashboardItem<Item, Type>) -> Unit,
    startQuickPractice: (DeckDashboardItem<Item, Type>, Type, List<Item>) -> Unit,
    createDeck: () -> Unit
) {

    val extraListSpacerState = rememberExtraListSpacerState()

    Box(
        modifier = Modifier.fillMaxSize()
    ) {

        AnimatedContent(
            targetState = content.value,
            transitionSpec = { fadeIn() togetherWith fadeOut() using snapSizeTransform() },
            modifier = Modifier.fillMaxSize()
        ) { loadedContent ->

            when (loadedContent) {
                null -> FancyLoading(Modifier.fillMaxSize().wrapContentSize())
                else -> {
                    if (loadedContent.listState.items.isEmpty()) {
                        DeckDashboardEmptyState()
                    } else {
                        val practiceType = remember {
                            derivedStateOf { loadedContent.selectedPracticeTypeItem.value.practiceType }
                        }
                        DeckDashboardLoadedStateContainer(extraListSpacerState) {

                            if (loadedContent.listState.items.size > 1) {
                                deckDashboardListModeButtons(
                                    listState = loadedContent.listState,
                                    mergeDecks = mergeDecks,
                                    sortDecks = sortDecks
                                )
                            }

                            when (val currentMode = loadedContent.listState.mode.value) {
                                is DeckDashboardListMode.Browsing -> {
                                    loadedContent.listState.addBrowseItems(
                                        scope = this,
                                        practiceType = practiceType,
                                        showNewIndicator = loadedContent.listState.showDailyNewIndicator,
                                        navigateToDetails = navigateToDeckDetails,
                                        navigateToEdit = navigateToDeckEdit,
                                        navigateToPractice = startQuickPractice
                                    )
                                }

                                is DeckDashboardListMode.MergeMode -> {
                                    loadedContent.listState.addMergeItems(
                                        scope = this,
                                        listMode = currentMode
                                    )
                                }

                                is DeckDashboardListMode.SortMode -> {
                                    loadedContent.listState.addSortItems(
                                        scope = this,
                                        listMode = currentMode
                                    )
                                }
                            }
                        }
                    }
                }
            }

        }

        AnimatedContent(
            targetState = content.value,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = Modifier.align(Alignment.BottomCenter)
                .onGloballyPositioned { extraListSpacerState.updateOverlay(it) }
                .fillMaxWidth()
        ) { loadedContent ->

            when (loadedContent) {
                null -> Box(Modifier.fillMaxWidth())
                else -> DeckDashboardBottomBar(
                    items = loadedContent.practiceTypeItems,
                    selectedItem = loadedContent.selectedPracticeTypeItem,
                    onFabClick = createDeck
                )
            }

        }

    }

}

private fun <Item, Type : ScreenPracticeType> DeckDashboardListState<Item, Type>.addBrowseItems(
    scope: LazyListScope,
    practiceType: State<Type>,
    showNewIndicator: Boolean,
    navigateToDetails: (DeckDashboardItem<Item, Type>) -> Unit,
    navigateToEdit: (DeckDashboardItem<Item, Type>) -> Unit,
    navigateToPractice: (DeckDashboardItem<Item, Type>, Type, List<Item>) -> Unit,
) = scope.apply {

    items(
        items = items,
        key = { DeckDashboardListMode.Browsing::class.simpleName to it.deckId }
    ) { item ->

        val studyProgress = remember {
            derivedStateOf { item.studyProgress.getValue(practiceType.value) }
        }

        DeckDashboardListItem(
            itemKey = item.deckId,
            title = item.title,
            elapsedSinceLastReview = item.elapsedSinceLastReview,
            showNewIndicator = showNewIndicator,
            studyProgress = studyProgress.value,
            onDetailsClick = { navigateToDetails(item) },
            onEditClick = { navigateToEdit(item) },
            navigateToPractice = { navigateToPractice(item, practiceType.value, it) }
        )

    }

}
