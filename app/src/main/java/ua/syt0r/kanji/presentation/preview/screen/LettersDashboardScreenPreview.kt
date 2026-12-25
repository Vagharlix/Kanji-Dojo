package ua.syt0r.kanji.presentation.preview.screen

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import ua.syt0r.kanji.presentation.common.ScreenLetterPracticeType
import ua.syt0r.kanji.presentation.common.theme.AppTheme
import ua.syt0r.kanji.presentation.common.ui.kanji.PreviewKanji
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common.DeckDashboardContent
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common.DeckDashboardItem
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common.DeckDashboardListMode
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common.DeckDashboardListState
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common.DeckDashboardPracticeTypeItem
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common.DeckDashboardScreenUI
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.dashboard_common.DeckStudyProgress
import kotlin.random.Random
import kotlin.time.Duration.Companion.days


private fun randomKanjiList(count: Int) = (0 until count).map { PreviewKanji.randomKanji() }

private fun randomStudyProgress(): DeckStudyProgress<String> {
    return DeckStudyProgress(
        completed = randomKanjiList(Random.nextInt(1, 6)),
        due = randomKanjiList(Random.nextInt(1, 6)),
        new = randomKanjiList(Random.nextInt(1, 30)),
        dailyNew = emptyList(),
        dailyDue = emptyList(),
        all = emptyList()
    )
}

private fun getLoadedContent(
    itemsCount: Int
): DeckDashboardContent<String, ScreenLetterPracticeType> {
    val practiceTypeItems = ScreenLetterPracticeType.entries
        .map { DeckDashboardPracticeTypeItem(it, Random.nextBoolean()) }
    return DeckDashboardContent(
        listState = DeckDashboardListState(
            items = (0 until itemsCount).map {
                DeckDashboardItem(
                    deckId = Random.nextLong(),
                    title = "Grade $it",
                    position = 1,
                    elapsedSinceLastReview = 1.days,
                    studyProgress = ScreenLetterPracticeType.entries
                        .associateWith { randomStudyProgress() }
                )
            },
            sortByReviewTime = false,
            showDailyNewIndicator = true,
            mode = mutableStateOf(DeckDashboardListMode.Browsing),
        ),
        practiceTypeItems = practiceTypeItems,
        selectedPracticeTypeItem = mutableStateOf(practiceTypeItems.first()),
    )
}

@Composable
private fun ScreenPreview(
    content: DeckDashboardContent<String, ScreenLetterPracticeType> = getLoadedContent(10),
    useDarkTheme: Boolean = false,
) {
    AppTheme(useDarkTheme) {
        Surface {
            DeckDashboardScreenUI(
                content = rememberUpdatedState(newValue = content),
                mergeDecks = { },
                sortDecks = { },
                navigateToDeckDetails = {},
                navigateToDeckEdit = {},
                startQuickPractice = { _, _, _ -> },
                createDeck = {}
            )
        }
    }
}

@Preview
@Composable
private fun EmptyPreview() {
    ScreenPreview(
        content = getLoadedContent(0)
    )
}

@Preview
@Composable
fun LightPreview() {
    ScreenPreview()
}

@Preview(device = Devices.PIXEL_C)
@Composable
private fun TabletDarkPreview() {
    ScreenPreview(useDarkTheme = true)
}