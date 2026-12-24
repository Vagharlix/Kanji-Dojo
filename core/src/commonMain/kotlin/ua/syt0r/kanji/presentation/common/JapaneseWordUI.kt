package ua.syt0r.kanji.presentation.common

import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ua.syt0r.kanji.core.app_data.data.JapaneseWord
import ua.syt0r.kanji.core.app_data.data.VocabReading
import ua.syt0r.kanji.core.app_data.data.formattedVocabDefinition
import ua.syt0r.kanji.presentation.common.ui.ClickableFuriganaText
import ua.syt0r.kanji.presentation.common.ui.FuriganaText

@Composable
fun JapaneseWordUI(
    index: Int,
    onClick: (() -> Unit)? = null,
    addWordToVocabDeckClick: (() -> Unit)? = null,
    headline: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {

    val trailingContent: @Composable (() -> Unit)?

    if (addWordToVocabDeckClick != null) {
        trailingContent = {
            IconButton(
                onClick = addWordToVocabDeckClick,
                modifier = Modifier.offset(AppListItemDefaults.ClickableTrailingOffset)
            ) {
                Icon(Icons.Default.AddCircleOutline, null)
            }
        }
    } else {
        trailingContent = null
    }

    AppListItem(
        modifier = modifier,
        leadingContent = { Text((index + 1).toString()) },
        headlineContent = headline,
        trailingContent = trailingContent,
        onClick = onClick
    )

}

@Composable
fun JapaneseWordUI(
    index: Int,
    word: JapaneseWord,
    onClick: (() -> Unit)? = null,
    onFuriganaClick: ((String) -> Unit)? = null,
    addWordToVocabDeckClick: (() -> Unit)? = null,
    headline: @Composable () -> Unit = {
        FuriganaWordHeadline(word.reading, word.combinedGlossary(), onFuriganaClick)
    },
    modifier: Modifier = Modifier
) = JapaneseWordUI(
    index = index,
    onClick = onClick,
    addWordToVocabDeckClick = addWordToVocabDeckClick,
    headline = headline,
    modifier = modifier
)

@Composable
fun FuriganaWordHeadline(
    reading: VocabReading,
    glossary: String,
    onFuriganaClick: ((String) -> Unit)? = null
) {
    val furigana = formattedVocabDefinition(reading, glossary)
    if (onFuriganaClick != null) ClickableFuriganaText(furigana, onFuriganaClick)
    else FuriganaText(furigana)
}
