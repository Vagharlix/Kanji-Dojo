package ua.syt0r.kanji.presentation.screen.main.screen.scheduler

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.srs.rwkv.RwkvStatus
import ua.syt0r.kanji.core.srs.fsrs.usesCurve
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import ua.syt0r.kanji.core.user_data.preferences.PreferencesReviewOrder
import ua.syt0r.kanji.core.user_data.preferences.PreferencesSchedulerMode
import ua.syt0r.kanji.presentation.common.AppOutlinedButton
import ua.syt0r.kanji.presentation.getMultiplatformViewModel
import ua.syt0r.kanji.presentation.screen.main.MainNavigationState
import ua.syt0r.kanji.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchedulerScreen(
    navigationState: MainNavigationState,
    viewModel: SchedulerScreenViewModel = getMultiplatformViewModel()
) {

    val preferences = koinInject<PreferencesContract.AppPreferences>()
    val mode by preferences.schedulerMode.collectValue()
    val instantDueDates by preferences.instantDueDates.collectValue()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.scheduler_title)) },
                navigationIcon = {
                    IconButton(onClick = { navigationState.navigateBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                    }
                }
            )
        }
    ) { paddingValues ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .wrapContentWidth()
                .widthIn(max = 480.dp)
                .padding(horizontal = 20.dp)
                .padding(bottom = 40.dp)
        ) {

            val isInstant = mode == PreferencesSchedulerMode.RwkvInstant
            val usesCurve = instantDueDates?.let { mode?.usesCurve(it) } ?: false

            ModeSection(preferences)
            if (isInstant || usesCurve) StatusSection(viewModel)
            ModelsSection(viewModel)

            SectionTitle(Res.string.scheduler_section_reviews)
            ChoiceRow(
                property = preferences.reviewOrder,
                title = Res.string.scheduler_review_order,
                description = Res.string.scheduler_review_order_description,
                options = PreferencesReviewOrder.entries
            ) {
                when (it) {
                    PreferencesReviewOrder.DueDate -> Res.string.scheduler_review_order_due_date
                    PreferencesReviewOrder.Retrievability ->
                        Res.string.scheduler_review_order_retrievability

                    PreferencesReviewOrder.Random -> Res.string.scheduler_review_order_random
                }
            }

            if (isInstant) InstantSection(preferences)
            if (usesCurve) CurveSection(viewModel, preferences)
            EvaluationSection(viewModel)

        }

    }

}

@Composable
private fun ModeSection(preferences: PreferencesContract.AppPreferences) {
    val scope = rememberCoroutineScope()
    val selected by preferences.schedulerMode.collectValue()

    PreferencesSchedulerMode.entries.forEach { mode ->
        val (title, description) = when (mode) {
            PreferencesSchedulerMode.Fsrs7 -> "FSRS-7" to Res.string.scheduler_mode_fsrs
            PreferencesSchedulerMode.RwkvInstant ->
                "RWKV-Instant" to Res.string.scheduler_mode_instant

            PreferencesSchedulerMode.RwkvCurve -> "RWKV-Curve" to Res.string.scheduler_mode_curve
        }
        val select = { scope.launch { preferences.schedulerMode.set(mode) }; Unit }
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = { Text(stringResource(description)) },
            leadingContent = { RadioButton(selected = mode == selected, onClick = select) },
            modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = select)
        )
    }
}

@Composable
private fun StatusSection(viewModel: SchedulerScreenViewModel) {
    val status by viewModel.status.collectAsState()

    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = when (val current = status) {
                RwkvStatus.Ready -> stringResource(Res.string.scheduler_status_ready)
                RwkvStatus.NoModel -> stringResource(Res.string.rwkv_banner_no_model)
                is RwkvStatus.Failed ->
                    stringResource(Res.string.rwkv_banner_failed) + "\n" + current.message.orEmpty()

                RwkvStatus.Idle, is RwkvStatus.Building ->
                    stringResource(Res.string.rwkv_banner_building)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = when (status) {
                is RwkvStatus.Failed, RwkvStatus.NoModel -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurface
            }
        )
        (status as? RwkvStatus.Building)?.let { building ->
            LinearProgressIndicator(
                progress = { building.progress },
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (status == RwkvStatus.Ready || status is RwkvStatus.Failed) {
            AppOutlinedButton(onClick = { viewModel.rebuild() }) {
                Text(stringResource(Res.string.scheduler_status_rebuild))
            }
        }
    }
}
