package am.sure.insights.design

import am.sure.core.domain.CashFlow
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
private fun CashFlow.Node.tint() = when (kind) {
    "cash_flow" -> Ink.muted
    "income" -> categoryColor(color, Color(0xff10a861))
    "surplus" -> Ink.positive
    "deficit" -> Ink.negative
    "invested" -> Color(0xff9878ed)
    else -> categoryColor(color, Color(0xff7991cc))
}

@Composable
fun ColumnScope.FlowDiagram(graph: CashFlow.Graph, expanded: Boolean = false) {
    if (graph.nodes.isEmpty()) { Caption("No cash flow in this period."); return }
    val layout = remember(graph) { FlowLayout(graph) }
    val colors = graph.nodes.map { it.tint() }
    var opened by remember(graph) { mutableStateOf<Int?>(null) }
    var picked by remember(graph) { mutableStateOf<Int?>(null) }
    var zoom by remember(graph) { mutableFloatStateOf(1f) }
    var pan by remember(graph) { mutableStateOf(Offset.Zero) }
    fun scale(factor: Float) {
        val next = (zoom * factor).coerceIn(1f, 4f)
        pan *= next / zoom
        zoom = next
    }
    fun pick(index: Int) {
        if (opened != index && layout.opens(index)) {
            opened = index
            picked = index
            pan = Offset.Zero
        } else picked = index.takeUnless { it == picked }
    }
    if (expanded) {
        TitledActions(title = {
            TextButton(onClick = { zoom = 1f; pan = Offset.Zero }, enabled = zoom > 1f || pan != Offset.Zero) {
                Text("Fit to screen")
            }
        }) {
            IconButton({ scale(1f / 1.5f) }, enabled = zoom > 1f) {
                Text("−", Modifier.semantics { contentDescription = "Zoom out" }, style = MaterialTheme.typography.titleLarge)
            }
            Caption("${(zoom * 100).roundToInt()}%")
            IconButton({ scale(1.5f) }, enabled = zoom < 4f) {
                Text("+", Modifier.semantics { contentDescription = "Zoom in" }, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
    if (opened != null) {
        TextButton({ opened = null; picked = null; pan = Offset.Zero }) { Text("All of the month") }
    }
    val focused = remember(layout, opened) { opened?.let(layout::category) }
    val density = LocalDensity.current
    val scale = density.fontScale.coerceAtLeast(1f)
    val minLabel = 85f * scale
    val row = 48f * scale
    val shell = if (expanded) Modifier.weight(1f) else Modifier
    BoxWithConstraints(shell.fillMaxWidth().clipToBounds()) {
        val visible = maxWidth.value
        val space = visible * zoom
        val part = focused ?: if (layout.whole.minimumWidth(minLabel) <= space) layout.whole else layout.summary
        val width = maxOf(space, part.minimumWidth(minLabel))
        val minimumHeight = maxOf(196f, part.rows * row + 14f)
        val height = if (expanded) maxOf(minimumHeight, maxHeight.value) * zoom else minimumHeight
        val labelWidth = minLabel + minOf((width - part.minimumWidth(minLabel)) / 5f, minLabel * 1.35f)
        val frames = remember(part, width, height, labelWidth, row) { part.frames(width, height, labelWidth, row) }
        val lit = remember(part, picked) { part.highlighted(picked) }
        if (expanded) {
            val dx = ((width - visible) / 2).coerceAtLeast(0f)
            val dy = ((height - maxHeight.value) / 2).coerceAtLeast(0f)
            fun clamp(delta: Offset) = Offset(delta.x.coerceIn(-dx, dx), delta.y.coerceIn(-dy, dy))
            val transform = rememberTransformableState { factor, shift, _ ->
                scale(factor)
                pan = clamp(pan + shift / density.density)
            }
            val shift = clamp(pan) - Offset(dx, dy)
            FlowCanvas(graph, frames, colors, lit, picked, shift, labelWidth, row,
                Modifier.fillMaxSize().transformable(transform, canPan = { dx > 0 || dy > 0 }), ::pick)
        } else {
            Box(Modifier.horizontalScroll(rememberScrollState())) {
                FlowCanvas(graph, frames, colors, lit, picked, Offset.Zero, labelWidth, row,
                    Modifier.width(width.dp).height(height.dp), ::pick)
            }
        }
    }
    picked?.let { index ->
        val node = graph.nodes[index]
        val percent = node.percentage?.stripTrailingZeros()?.toPlainString()?.let { " · $it%" }.orEmpty()
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ink.raised)
            .clickable(onClickLabel = "Clear selection") { picked = null }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Dot(colors[index])
            Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(node.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(node.value.show() + percent, Modifier.amountPrivacy(), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun FlowCanvas(
    graph: CashFlow.Graph, frames: FlowFrames, colors: List<Color>, lit: Set<Int>, picked: Int?,
    shift: Offset, label: Float, row: Float, modifier: Modifier, pick: (Int) -> Unit,
) {
    val bar = FlowPart.BAR
    val currentPick by rememberUpdatedState(pick)
    Box(modifier) {
        Canvas(Modifier.matchParentSize().pointerInput(frames, shift) {
            detectTapGestures { tap ->
                val point = tap / density - shift
                frames.bars.values.firstOrNull {
                    point.x in it.left - 9f..it.left + bar + 9f && point.y in it.top..it.top + it.height
                }?.let { currentPick(it.node) }
            }
        }) {
            fun x(n: Float) = (n + shift.x).dp.toPx()
            fun y(n: Float) = (n + shift.y).dp.toPx()
            for (ribbon in frames.ribbons) {
                val from = frames.bars.getValue(ribbon.source)
                val to = frames.bars.getValue(ribbon.target)
                val left = x(from.left + bar)
                val right = x(to.left)
                val y0 = y(ribbon.startY)
                val y1 = y(ribbon.endY)
                val h = ribbon.height.dp.toPx().coerceAtLeast(.6f)
                val mid = (left + right) / 2
                val path = Path().apply {
                    moveTo(left, y0)
                    cubicTo(mid, y0, mid, y1, right, y1)
                    lineTo(right, y1 + h)
                    cubicTo(mid, y1 + h, mid, y0 + h, left, y0 + h)
                    close()
                }
                val alpha = when {
                    picked !in frames.bars -> .28f
                    ribbon.source == picked || ribbon.target == picked -> .55f
                    else -> .075f
                }
                drawPath(path, Brush.horizontalGradient(listOf(colors[from.node].copy(alpha),
                    colors[to.node].copy(alpha)), left, right))
            }
            for ((i, frame) in frames.bars) {
                drawRoundRect(colors[i].copy(if (i in lit) 1f else .3f), Offset(x(frame.left), y(frame.top)),
                    Size(bar.dp.toPx(), frame.height.dp.toPx().coerceAtLeast(1f)), CornerRadius(2.dp.toPx()))
            }
        }
        for ((i, frame) in frames.bars) {
            val node = graph.nodes[i]
            val center = node.kind == "cash_flow"
            val amount = node.value.show()
            val description = node.name + ", " + node.kind.prose() + ", " + amount
            val left = frame.left - when {
                center -> (48f - bar) / 2f
                frame.leading -> label
                else -> 0f
            }
            val top = frame.labelY - row / 2
            Box(Modifier.absoluteOffset((left + shift.x).dp, (top + shift.y).dp)
                .requiredSize((if (center) 48f else label + bar).dp, row.dp)
                .alpha(if (i in lit) 1f else .52f)
                .semantics(mergeDescendants = true) { contentDescription = description; selected = i == picked }
                .clickable(role = Role.Button) { pick(i) }, contentAlignment = Alignment.Center) {
                if (!center) {
                    val inset = (bar + 6f).dp
                    val space = if (frame.leading) Modifier.padding(end = inset) else Modifier.padding(start = inset)
                    Column(space.fillMaxWidth().clearAndSetSemantics {},
                        horizontalAlignment = if (frame.leading) Alignment.End else Alignment.Start) {
                        Text(node.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                        Text(amount, Modifier.amountPrivacy(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                    }
                }
            }
        }
    }
}
