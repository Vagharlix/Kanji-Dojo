package ua.syt0r.kanji.presentation.screen.main.screen.practice_common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.practice_waiting_message
import ua.syt0r.kanji.practice_waiting_title

/** Shown when the remaining cards were answered too recently to be repeated already. */
@Composable
fun PracticeWaitingUI(until: Instant) {

    val secondsLeft by produceState(initialValue = secondsUntil(until), until) {
        while (value > 0) {
            delay(200)
            value = secondsUntil(until)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
    ) {
        Text(
            text = stringResource(Res.string.practice_waiting_title, secondsLeft),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(Res.string.practice_waiting_message),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
    }

}

private fun secondsUntil(time: Instant): Int =
    ((time - Clock.System.now()).inWholeMilliseconds + 999).coerceAtLeast(0).div(1000).toInt()
