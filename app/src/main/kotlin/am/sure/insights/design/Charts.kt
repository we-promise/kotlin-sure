package am.sure.insights.design

import am.sure.core.domain.CashFlow
import am.sure.core.domain.Money
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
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

private data class Band(val column: Int, val top: Float, val height: Float)

private fun layout(graph: CashFlow.Graph): List<Band> {
    val nodes = graph.nodes
    val levels = IntArray(nodes.size)
    val edges = graph.links.groupBy { it.source }
    val pending = IntArray(nodes.size)
    graph.links.forEach { pending[it.target]++ }
    val ready = ArrayDeque(nodes.indices.filter { pending[it] == 0 })
    while (ready.isNotEmpty()) {
        val i = ready.removeFirst()
        edges[i].orEmpty().forEach {
            levels[it.target] = maxOf(levels[it.target], levels[i] + 1)
            if (--pending[it.target] == 0) ready.add(it.target)
        }
    }
    val columns = nodes.indices.groupBy { levels[it] }
    val max = columns.values.maxOf { group -> group.sumOf { nodes[it].value.amount } }
    val output = MutableList(nodes.size) { Band(0, 0f, 0f) }
    val count = columns.values.maxOf { it.size }
    val margin = minOf(.045f, .35f / count)
    val scale = 1 - margin * (count - 1)
    columns.forEach { (level, members) ->
        val total = members.sumOf { nodes[it].value.amount }
        var top = (1 - share(total, max) * scale - margin * (members.size - 1)) * .5f
        members.forEach {
            val height = share(nodes[it].value.amount, max) * scale
            output[it] = Band(level, top, height)
            top += margin + height
        }
    }
    return output
}

@Composable
fun FlowDiagram(graph: CashFlow.Graph, expanded: Boolean = false) {
    if (graph.nodes.isEmpty()) { Caption("No cash flow in this period."); return }
    val bands = remember(graph) { layout(graph) }
    val end = bands.maxOf { it.column }.coerceAtLeast(1)
    val nodes = graph.nodes
    val colors = nodes.map {
        when (it.kind) {
            "cash_flow" -> Ink.muted
            "income" -> Color(0xff10a861)
            "surplus" -> Ink.positive
            "deficit" -> Ink.negative
            "invested" -> Color(0xff9878ed)
            else -> categoryColor(it.color, Color(0xff7991cc))
        }
    }
    val names = nodes.map { it.name + " " + it.value.show() }
    val space = if (expanded) 330.dp else 160.dp
    var zoom by remember(graph) { mutableFloatStateOf(1f) }
    var offset by remember(graph) { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    fun move(factor: Float, pan: Offset) {
        val scale = (zoom * factor).coerceIn(1f, 5f)
        val bounds = Offset(area.width * (scale - 1) / 2, area.height * (scale - 1) / 2)
        val proposed = offset * (scale / zoom) + pan
        offset = Offset(proposed.x.coerceIn(-bounds.x, bounds.x), proposed.y.coerceIn(-bounds.y, bounds.y))
        zoom = scale
    }
    val gestures = rememberTransformableState { factor, pan, _ -> move(factor, pan) }
    if (expanded) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton({ zoom = 1f; offset = Offset.Zero }, enabled = zoom > 1f) { Text("Fit to screen") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ move(.75f, Offset.Zero) }, enabled = zoom > 1f) {
                    Text("−", Modifier.semantics { contentDescription = "Zoom out" }, style = MaterialTheme.typography.titleLarge)
                }
                Caption("${(zoom * 100).roundToInt()}%")
                IconButton({ move(1.5f, Offset.Zero) }, enabled = zoom < 5f) {
                    Text("+", Modifier.semantics { contentDescription = "Zoom in" }, style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
    val frame = if (expanded) Modifier.clipToBounds().onSizeChanged { area = it; move(1f, Offset.Zero) }
        .transformable(gestures, canPan = { zoom > 1f }) else Modifier
    Canvas(Modifier.fillMaxWidth().height(space).then(frame).graphicsLayer {
        scaleX = zoom
        scaleY = zoom
        translationX = offset.x
        translationY = offset.y
    }.semantics { contentDescription = names.joinToString(". ") }) {
        val thickness = 9.dp.toPx()
        fun x(i: Int) = (size.width - thickness) * bands[i].column / end
        val incoming = FloatArray(nodes.size)
        val outgoing = FloatArray(nodes.size)
        graph.links.forEach { link ->
            val from = link.source
            val to = link.target
            val left = x(from) + thickness
            val right = x(to)
            val y0 = size.height * bands[from].top + outgoing[from]
            val y1 = size.height * bands[to].top + incoming[to]
            val h = size.height * bands[from].height * share(link.value, nodes[from].value.amount)
            incoming[to] += h
            outgoing[from] += h
            val mid = (left + right) / 2
            val path = Path().apply {
                moveTo(left, y0)
                cubicTo(mid, y0, mid, y1, right, y1)
                lineTo(right, y1 + h)
                cubicTo(mid, y1 + h, mid, y0 + h, left, y0 + h)
                close()
            }
            drawPath(path, Brush.horizontalGradient(listOf(colors[from].copy(.24f), colors[to].copy(.33f)), left, right))
        }
        bands.forEachIndexed { i, b ->
            drawRect(colors[i], Offset(x(i), b.top * size.height), androidx.compose.ui.geometry.Size(thickness,
                (size.height * b.height).coerceAtLeast(1f)))
        }
    }
    val rows = nodes.indices.filter { nodes[it].kind != "cash_flow" }
    val shown = if (expanded) rows else rows.sortedByDescending { nodes[it].value.amount }.take(4)
    shown.forEach { i ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Dot(colors[i])
            Fact(nodes[i].name, nodes[i].value.show(), amount = true)
        }
    }
}
