package ua.syt0r.kanji.presentation.screen.main.screen.scheduler

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.srs.rwkv.RwkvEvaluation
import ua.syt0r.kanji.core.srs.rwkv.RwkvEvaluation.Predictor
import ua.syt0r.kanji.presentation.common.AppOutlinedButton
import ua.syt0r.kanji.presentation.common.resources.string.formatDecimal
import ua.syt0r.kanji.presentation.common.resources.string.resolveString
import ua.syt0r.kanji.*
import kotlin.time.DurationUnit

@Composable
internal fun EvaluationSection(viewModel: SchedulerScreenViewModel) {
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
