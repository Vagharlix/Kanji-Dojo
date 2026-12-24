package ua.syt0r.kanji.presentation.screen.main.screen.scheduler

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.srs.rwkv.RwkvEvaluation.CalibrationPoint
import ua.syt0r.kanji.core.srs.rwkv.RwkvEvaluation.Predictor
import ua.syt0r.kanji.scheduler_calibration_axes
import ua.syt0r.kanji.scheduler_calibration_hint
import ua.syt0r.kanji.scheduler_calibration_point
import kotlin.math.floor
import kotlin.math.roundToInt

/** Colors stay attached to a predictor, whichever ones are shown */
@Composable
internal fun Predictor.color(): Color {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return when (this) {
        Predictor.Fsrs7 -> if (isDark) Color(0xFF338CED) else Color(0xFF257DE0)
        Predictor.RwkvInstant -> if (isDark) Color(0xFFE76624) else Color(0xFFF47230)
        Predictor.RwkvCurve -> if (isDark) Color(0xFF00A888) else Color(0xFF00B894)
    }
}

internal val Predictor.title: String
    get() = when (this) {
        Predictor.RwkvInstant -> "RWKV-Instant"
        Predictor.RwkvCurve -> "RWKV-Curve"
        Predictor.Fsrs7 -> "FSRS-7"
    }

/** Predicted recall against the share of reviews really recalled: the diagonal is perfect. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CalibrationChart(
    series: Map<Predictor, List<CalibrationPoint>>,
    modifier: Modifier = Modifier
) {

    val points = series.values.flatten()
    if (points.isEmpty()) return

    // Both axes share the same range, otherwise the diagonal would mean nothing
    val start = points.minOf { minOf(it.predicted, it.actual) }
        .let { floor(it * 10) / 10 }
        .coerceIn(0.0, 0.9)
    val ticks = (0..2).map { start + (1 - start) * it / 2 }

    var selected by remember(series) {
        mutableStateOf<Pair<Predictor, CalibrationPoint>?>(null)
    }

    val colors = series.keys.associateWith { it.color() }
    val surface = MaterialTheme.colorScheme.surface
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val diagonalColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = MaterialTheme.typography.labelSmall
        .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val textMeasurer = rememberTextMeasurer()

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {

        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            series.keys.forEach { predictor ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(Modifier.size(10.dp).background(colors.getValue(predictor), CircleShape))
                    Text(predictor.title, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        Canvas(
            modifier = Modifier.fillMaxWidth().aspectRatio(1.3f)
                .pointerInput(series, start) {
                    detectTapGestures { tap ->
                        val area = plotArea(Size(size.width.toFloat(), size.height.toFloat()))
                        selected = series
                            .flatMap { (predictor, list) -> list.map { predictor to it } }
                            .minByOrNull { (_, point) ->
                                (area.position(point.predicted, point.actual, start) - tap)
                                    .getDistance()
                            }
                    }
                }
        ) {
            val area = plotArea(size)

            ticks.forEach { tick ->
                val label = textMeasurer.measure("${(tick * 100).roundToInt()}%", labelStyle)
                val horizontal = area.position(start, tick, start)
                drawLine(
                    color = gridColor,
                    start = horizontal,
                    end = area.position(1.0, tick, start),
                    strokeWidth = 1.dp.toPx()
                )
                drawText(
                    textLayoutResult = label,
                    topLeft = Offset(
                        x = area.left - label.size.width - 6.dp.toPx(),
                        y = (horizontal.y - label.size.height / 2f).coerceAtLeast(0f)
                    )
                )
                val vertical = area.position(tick, start, start)
                drawText(
                    textLayoutResult = label,
                    topLeft = Offset(
                        x = (vertical.x - label.size.width / 2f)
                            .coerceAtMost(size.width - label.size.width),
                        y = area.bottom + 6.dp.toPx()
                    )
                )
            }

            drawLine(
                color = diagonalColor,
                start = area.position(start, start, start),
                end = area.position(1.0, 1.0, start),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            )

            series.forEach { (predictor, list) ->
                val color = colors.getValue(predictor)
                val positions = list.map { area.position(it.predicted, it.actual, start) }
                val path = Path().apply {
                    positions.forEachIndexed { index, position ->
                        if (index == 0) moveTo(position.x, position.y)
                        else lineTo(position.x, position.y)
                    }
                }
                drawPath(
                    path = path,
                    color = color,
                    style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                positions.forEachIndexed { index, position ->
                    val isSelected = selected == predictor to list[index]
                    val radius = if (isSelected) 6.dp.toPx() else 4.dp.toPx()
                    drawCircle(surface, radius + 2.dp.toPx(), position)
                    drawCircle(color, radius, position)
                }
            }
        }

        Text(
            text = stringResource(Res.string.scheduler_calibration_axes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text(
            text = selected?.let { (predictor, point) ->
                stringResource(
                    Res.string.scheduler_calibration_point,
                    predictor.title,
                    (point.predicted * 100).roundToInt(),
                    (point.actual * 100).roundToInt(),
                    point.reviews
                )
            } ?: stringResource(Res.string.scheduler_calibration_hint),
            style = MaterialTheme.typography.bodySmall
        )

    }

}

private class PlotArea(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun position(x: Double, y: Double, start: Double): Offset {
        val range = 1 - start
        return Offset(
            x = left + ((x - start) / range).toFloat() * (right - left),
            y = bottom - ((y - start) / range).toFloat() * (bottom - top)
        )
    }
}

private fun androidx.compose.ui.unit.Density.plotArea(size: Size) = PlotArea(
    left = 40.dp.toPx(),
    top = 8.dp.toPx(),
    right = size.width - 12.dp.toPx(),
    bottom = size.height - 24.dp.toPx()
)
