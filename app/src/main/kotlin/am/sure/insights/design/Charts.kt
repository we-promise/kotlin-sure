package am.sure.insights.design

import am.sure.core.domain.Money
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private fun share(value: BigDecimal, total: BigDecimal): Float =
    if (total.signum() == 0) 0f else value.divide(total, MathContext.DECIMAL32).toFloat().coerceIn(0f, 1f)

data class PlotPoint(val date: LocalDate, val value: Money)

@Composable
fun TrendPlot(points: List<PlotPoint>, baseline: List<PlotPoint> = emptyList(), days: Int = points.size) {
    if (points.isEmpty()) return
    val all = points + baseline
    val low = minOf(BigDecimal.ZERO, all.minOf { it.value.amount })
    val high = maxOf(BigDecimal.ZERO, all.maxOf { it.value.amount })
    val range = high - low
    val last = (days - 1).coerceAtLeast(1)
    val date = DateTimeFormatter.ofPattern("MMM d", locale())
    val currency = points.first().value.currency
    var inspected by remember(points, baseline) { mutableStateOf<Int?>(null) }
    val index = inspected ?: points.lastIndex
    val visible = listOfNotNull(points.getOrNull(index), baseline.getOrNull(index))
    val label = visible.joinToString(". ") { date.format(it.date) + " " + it.value.formatted(java.util.Locale.getDefault()) }
    val line = Ink.line
    val track = Ink.comparison
    val positive = if (LocalDark.current) Ink.accent else Ink.positive
    Row(Modifier.fillMaxWidth().height(160.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Column(Modifier.fillMaxHeight().widthIn(max = 106.dp).amountPrivacy(), verticalArrangement = Arrangement.SpaceBetween) {
            listOf(high, low + range.divide(2.toBigDecimal()), low).forEach {
                Text(Money(it, currency).show(), style = MaterialTheme.typography.bodySmall, color = Ink.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Canvas(Modifier.weight(1f).fillMaxHeight().padding(vertical = 8.dp, horizontal = 4.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(index.toFloat(), 0f..last.toFloat(), last - 1)
                setProgress { inspected = it.roundToInt().coerceIn(0, last); true }
            }
            .pointerInput(last) {
                detectTapGestures { offset ->
                    val i = (offset.x / size.width * last).roundToInt().coerceIn(0, last)
                    inspected = if (inspected == i) null else i
                }
            }) {
            fun x(i: Int) = size.width * i / last
            fun p(i: Int, n: Money) = Offset(x(i), size.height * (1 - share(n.amount - low, range)))
            repeat(5) {
                val y = size.height * it / 4
                drawLine(line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
            if (inspected != null) drawLine(track, Offset(x(index), 0f), Offset(x(index), size.height), 1.dp.toPx())
            listOf(baseline to track, points to positive).forEach { (series, color) ->
                if (series.isNotEmpty()) {
                    val path = Path()
                    series.forEachIndexed { i, point ->
                        val current = p(i, point.value)
                        if (i == 0) path.moveTo(current.x, current.y)
                        else path.lineTo(current.x, current.y)
                    }
                    drawPath(path, color, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    val marker = if (inspected != null) index else series.lastIndex
                    series.getOrNull(marker)?.let { drawCircle(color, 3.5.dp.toPx(), p(marker, it.value)) }
                }
            }
        }
    }
    if (inspected != null) visible.forEach { Fact(date.format(it.date), it.value.show(), amount = true) }
    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Caption(date.format(points.first().date))
        Caption(date.format(if (baseline.isEmpty()) points.last().date else points.first().date.withDayOfMonth(days)))
    }
}

fun categoryColor(text: String?, default: Color): Color {
    if (text == null || !text.matches(Regex("#[0-9a-fA-F]{6}"))) return default
    return Color(0xff000000 or text.drop(1).toLong(16))
}

@Composable
fun Dot(color: Color) {
    Spacer(Modifier.size(8.dp).background(color, CircleShape))
}
