package ua.syt0r.kanji.presentation.screen.main.screen.scheduler

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import ua.syt0r.kanji.core.user_data.preferences.PreferencesInstantDueDates
import ua.syt0r.kanji.presentation.common.AppOutlinedButton
import ua.syt0r.kanji.*

@Composable
internal fun InstantSection(preferences: PreferencesContract.AppPreferences) {
    SectionTitle(Res.string.scheduler_section_instant)

    ChoiceRow(
        property = preferences.instantDueDates,
        title = Res.string.scheduler_instant_due_dates,
        description = Res.string.scheduler_instant_due_dates_description,
        options = PreferencesInstantDueDates.entries
    ) {
        when (it) {
            PreferencesInstantDueDates.Fsrs7 -> Res.string.scheduler_due_dates_fsrs
            PreferencesInstantDueDates.RwkvCurve -> Res.string.scheduler_due_dates_curve
        }
    }
    SwitchRow(
        property = preferences.instantSameDayReviews,
        title = Res.string.scheduler_instant_same_day,
        description = Res.string.scheduler_instant_same_day_description
    )
    NumberRow(
        property = preferences.instantMinAnswersBetweenRepeats,
        title = Res.string.scheduler_instant_min_answers,
        description = Res.string.scheduler_instant_min_answers_description,
        range = 0..999
    )
    NumberRow(
        property = preferences.instantMinSecondsBetweenRepeats,
        title = Res.string.scheduler_instant_min_seconds,
        description = Res.string.scheduler_instant_min_seconds_description,
        range = 0..3600
    )
    SwitchRow(
        property = preferences.instantSameDayIgnoresLimit,
        title = Res.string.scheduler_instant_ignore_limit,
        description = Res.string.scheduler_instant_ignore_limit_description
    )
    NumberRow(
        property = preferences.instantMinimumReviews,
        title = Res.string.scheduler_instant_minimum,
        description = Res.string.scheduler_instant_minimum_description,
        range = 0..9999
    )
    SwitchRow(
        property = preferences.instantNewCardsIgnoreMinimum,
        title = Res.string.scheduler_instant_new_first,
        description = Res.string.scheduler_instant_new_first_description
    )
}

@Composable
internal fun CurveSection(
    viewModel: SchedulerScreenViewModel,
    preferences: PreferencesContract.AppPreferences
) {
    val state by viewModel.rescheduleState.collectAsState()
    var showDialog by remember { mutableStateOf(false) }

    SectionTitle(Res.string.scheduler_section_curve)
    SwitchRow(
        property = preferences.curveOrderedAnswers,
        title = Res.string.scheduler_curve_ordered,
        description = Res.string.scheduler_curve_ordered_description
    )
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AppOutlinedButton(
            enabled = state != RescheduleState.Running,
            onClick = { showDialog = true }
        ) {
            Text(stringResource(Res.string.scheduler_curve_reschedule))
        }
        when (val current = state) {
            RescheduleState.Idle -> Unit
            RescheduleState.Running -> LinearProgressIndicator(Modifier.fillMaxWidth())
            is RescheduleState.Done -> Text(
                stringResource(Res.string.scheduler_curve_reschedule_done, current.movedCards)
            )

            RescheduleState.Unavailable -> Text(
                text = stringResource(Res.string.scheduler_curve_reschedule_unavailable),
                color = MaterialTheme.colorScheme.error
            )
        }
    }

    if (showDialog) {
        ConfirmationDialog(
            title = stringResource(Res.string.scheduler_curve_reschedule),
            message = stringResource(Res.string.scheduler_curve_reschedule_message),
            onConfirm = { viewModel.reschedule() },
            onDismiss = { showDialog = false }
        )
    }
}
