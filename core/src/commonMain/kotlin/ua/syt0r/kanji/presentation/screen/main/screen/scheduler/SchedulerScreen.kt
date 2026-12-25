package ua.syt0r.kanji.presentation.screen.main.screen.scheduler

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.srs.rwkv.RwkvEvaluation
import ua.syt0r.kanji.core.srs.rwkv.RwkvEvaluation.Predictor
import ua.syt0r.kanji.core.srs.rwkv.RwkvModelFile
import ua.syt0r.kanji.core.srs.rwkv.RwkvStatus
import ua.syt0r.kanji.core.suspended_property.SuspendedProperty
import ua.syt0r.kanji.core.srs.fsrs.usesCurve
import ua.syt0r.kanji.core.user_data.preferences.PreferencesContract
import ua.syt0r.kanji.core.user_data.preferences.PreferencesInstantDueDates
import ua.syt0r.kanji.core.user_data.preferences.PreferencesReviewOrder
import ua.syt0r.kanji.core.user_data.preferences.PreferencesSchedulerMode
import ua.syt0r.kanji.presentation.common.AppFilterChip
import ua.syt0r.kanji.presentation.common.AppOutlinedButton
import ua.syt0r.kanji.presentation.common.MultiplatformDialog
import ua.syt0r.kanji.presentation.common.PickedFileType
import ua.syt0r.kanji.presentation.common.rememberFilePicker
import ua.syt0r.kanji.presentation.common.resources.string.formatDecimal
import ua.syt0r.kanji.presentation.common.resources.string.resolveString
import ua.syt0r.kanji.presentation.getMultiplatformViewModel
import ua.syt0r.kanji.presentation.screen.main.MainNavigationState
import ua.syt0r.kanji.presentation.screen.main.screen.home.screen.settings.SettingsSwitchRow
import ua.syt0r.kanji.*
import kotlin.time.DurationUnit

private const val INSTANT_MODEL_URL =
    "https://raw.githubusercontent.com/JSchoreels/anki/main/qt/aqt/rwkv_inference/sm113/weights.f32.bin"
private const val CURVE_MODEL_URL =
    "https://raw.githubusercontent.com/JSchoreels/anki/main/qt/aqt/rwkv_inference/sm118/weights.f32.bin"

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelsSection(viewModel: SchedulerScreenViewModel) {
    val models by viewModel.models.collectAsState()
    val importState by viewModel.importState.collectAsState()
    val uriHandler = LocalUriHandler.current
    val openFilePicker = rememberFilePicker(PickedFileType.Any) { viewModel.import(it) }
    var modelToDelete by remember { mutableStateOf<RwkvModelFile?>(null) }

    SectionTitle(Res.string.scheduler_section_models)

    models.forEach { model ->
        ListItem(
            headlineContent = { Text(model.kind.title) },
            supportingContent = { Text(model.sha256.take(12)) },
            trailingContent = {
                IconButton(onClick = { modelToDelete = model }) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(Res.string.scheduler_model_delete)
                    )
                }
            }
        )
    }

    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(Res.string.scheduler_models_description),
            style = MaterialTheme.typography.bodyMedium
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppOutlinedButton(onClick = { uriHandler.openUri(INSTANT_MODEL_URL) }) {
                Text(stringResource(Res.string.scheduler_model_download_instant))
            }
            AppOutlinedButton(onClick = { uriHandler.openUri(CURVE_MODEL_URL) }) {
                Text(stringResource(Res.string.scheduler_model_download_curve))
            }
            AppOutlinedButton(
                enabled = importState != ImportState.Importing,
                onClick = openFilePicker
            ) {
                Text(stringResource(Res.string.scheduler_model_import))
            }
        }
        when (val state = importState) {
            ImportState.Idle, ImportState.Importing -> Unit
            is ImportState.Imported -> Text(
                text = stringResource(Res.string.scheduler_model_imported, state.kind.title),
                style = MaterialTheme.typography.bodyMedium
            )

            ImportState.InvalidFile -> Text(
                text = stringResource(Res.string.scheduler_model_invalid),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        }
    }

    modelToDelete?.let { model ->
        ConfirmationDialog(
            title = stringResource(Res.string.scheduler_model_delete),
            message = stringResource(Res.string.scheduler_model_delete_message, model.kind.title),
            onConfirm = { viewModel.delete(model) },
            onDismiss = { modelToDelete = null }
        )
    }
}

@Composable
private fun InstantSection(preferences: PreferencesContract.AppPreferences) {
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
private fun CurveSection(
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

@Composable
private fun EvaluationSection(viewModel: SchedulerScreenViewModel) {
    val state by viewModel.evaluationState.collectAsState()
    val models by viewModel.models.collectAsState()

    SectionTitle(Res.string.scheduler_section_measure)

    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(Res.string.scheduler_measure_description),
            style = MaterialTheme.typography.bodyMedium
        )

        when (val current = state) {
            is EvaluationState.Running -> {
                LinearProgressIndicator(
                    progress = { current.progress },
                    modifier = Modifier.fillMaxWidth()
                )
                AppOutlinedButton(onClick = { viewModel.cancelEvaluation() }) {
                    Text(resolveString { settings.pickerDialogCancel })
                }
            }

            else -> AppOutlinedButton(
                enabled = models.isNotEmpty(),
                onClick = { viewModel.evaluate() }
            ) {
                Text(stringResource(Res.string.scheduler_measure_start))
            }
        }

        when (val current = state) {
            EvaluationState.Idle, is EvaluationState.Running -> Unit
            EvaluationState.NothingToMeasure ->
                Text(stringResource(Res.string.scheduler_measure_nothing))

            is EvaluationState.Failed ->
                Text(current.message, color = MaterialTheme.colorScheme.error)

            is EvaluationState.Done -> EvaluationResult(current.result)
        }
    }
}

@Composable
private fun EvaluationResult(result: RwkvEvaluation.Result) {

    val predictors = listOf(Predictor.Fsrs7, Predictor.RwkvInstant, Predictor.RwkvCurve)
        .filter { it in result.scores }

    Text(
        text = stringResource(Res.string.scheduler_measure_counts, result.reviews, result.cards),
        style = MaterialTheme.typography.bodyMedium
    )

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ResultRow(
            name = stringResource(Res.string.scheduler_measure_error),
            first = stringResource(Res.string.scheduler_measure_all),
            second = stringResource(Res.string.scheduler_measure_other_days),
            isHeader = true
        )
        val scores = predictors.associateWith { result.scores.getValue(it) }
        val best = scores.values.minOf { it.logLoss }
        val bestOtherDays = scores.values.mapNotNull { it.logLossOtherDays }.minOrNull()
        scores.forEach { (predictor, score) ->
            ResultRow(
                name = predictor.title,
                first = formatDecimal(score.logLoss, 4),
                second = score.logLossOtherDays?.let { formatDecimal(it, 4) } ?: "–",
                isFirstBest = score.logLoss == best,
                isSecondBest = score.logLossOtherDays != null &&
                        score.logLossOtherDays == bestOtherDays
            )
        }
    }

    Text(
        text = stringResource(
            Res.string.scheduler_measure_speed,
            formatDecimal(result.predictionTime.toDouble(DurationUnit.MILLISECONDS), 2),
            formatDecimal(result.answerTime.toDouble(DurationUnit.MILLISECONDS), 2),
            formatDecimal(result.statesBytes / 1_000_000.0, 1)
        ),
        style = MaterialTheme.typography.bodyMedium
    )

    CalibrationChart(
        series = predictors.associateWith { result.scores.getValue(it).calibration }
    )

}

@Composable
private fun ResultRow(
    name: String,
    first: String,
    second: String,
    isHeader: Boolean = false,
    isFirstBest: Boolean = false,
    isSecondBest: Boolean = false
) {
    val style = if (isHeader) MaterialTheme.typography.labelMedium
    else MaterialTheme.typography.bodyMedium

    @Composable
    fun weight(isBest: Boolean) = if (isBest) FontWeight.Bold else FontWeight.Normal

    Row(Modifier.fillMaxWidth()) {
        Text(name, Modifier.weight(1.4f), style = style)
        Text(
            text = first,
            modifier = Modifier.weight(1f),
            style = style,
            fontWeight = weight(isFirstBest),
            textAlign = TextAlign.End
        )
        Text(
            text = second,
            modifier = Modifier.weight(1f),
            style = style,
            fontWeight = weight(isSecondBest),
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun SectionTitle(title: StringResource) {
    Text(
        text = stringResource(title),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp)
    )
}

/** Null until the saved value is read */
@Composable
private fun <T> SuspendedProperty<T>.collectValue(): State<T?> =
    produceState<T?>(initialValue = null, this) {
        value = get()
        onModified.collect { value = it }
    }

@Composable
private fun SwitchRow(
    property: SuspendedProperty<Boolean>,
    title: StringResource,
    description: StringResource
) {
    val scope = rememberCoroutineScope()
    val isEnabled by property.collectValue()
    SettingsSwitchRow(
        title = stringResource(title),
        message = stringResource(description),
        isEnabled = isEnabled == true,
        onToggled = { scope.launch { property.set(!property.get()) } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceRow(
    property: SuspendedProperty<T>,
    title: StringResource,
    description: StringResource,
    options: List<T>,
    name: (T) -> StringResource
) {
    val scope = rememberCoroutineScope()
    val selected by property.collectValue()
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = {
            Column {
                Text(stringResource(description))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { option ->
                        AppFilterChip(
                            selected = option == selected,
                            onClick = { scope.launch { property.set(option) } },
                            label = stringResource(name(option))
                        )
                    }
                }
            }
        }
    )
}

@Composable
private fun NumberRow(
    property: SuspendedProperty<Int>,
    title: StringResource,
    description: StringResource,
    range: IntRange
) {
    val scope = rememberCoroutineScope()
    val current by property.collectValue()
    var showDialog by remember { mutableStateOf(false) }

    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(description)) },
        trailingContent = {
            Text(
                text = current?.toString().orEmpty(),
                style = MaterialTheme.typography.titleMedium
            )
        },
        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable { showDialog = true }
    )

    if (!showDialog) return

    var text by remember { mutableStateOf(current?.toString().orEmpty()) }
    val parsed = text.toIntOrNull()?.takeIf { it in range }

    MultiplatformDialog(
        onDismissRequest = { showDialog = false },
        title = { Text(stringResource(title)) },
        content = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.filter { char -> char.isDigit() }.take(4) },
                singleLine = true,
                isError = parsed == null,
                supportingText = { Text("${range.first} – ${range.last}") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
        },
        buttons = {
            TextButton(onClick = { showDialog = false }) {
                Text(resolveString { settings.pickerDialogCancel })
            }
            TextButton(
                enabled = parsed != null,
                onClick = {
                    parsed?.let { scope.launch { property.set(it) } }
                    showDialog = false
                }
            ) {
                Text(resolveString { settings.pickerDialogApply })
            }
        }
    )
}

@Composable
private fun ConfirmationDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    MultiplatformDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        content = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(resolveString { settings.pickerDialogCancel })
            }
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(resolveString { settings.pickerDialogApply })
            }
        }
    )
}
