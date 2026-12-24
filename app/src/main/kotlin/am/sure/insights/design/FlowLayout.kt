package am.sure.insights.design

import am.sure.core.domain.CashFlow
import java.math.BigDecimal
import java.math.MathContext

/** Views retain the original indices. Every displayed amount and percentage comes from the server. */
internal class FlowLayout(private val graph: CashFlow.Graph) {
    private val all = graph.nodes.indices.toList()
    private val children = mutableMapOf<Int, MutableSet<Int>>()
    private val center = graph.nodes.indexOfFirst { it.kind == "cash_flow" }
    private val direct = mutableSetOf<Int>()

    init {
        for (edge in graph.links) {
            val from = graph.nodes[edge.source].kind
            val to = graph.nodes[edge.target].kind
            if (edge.source == center || edge.target == center) {
                direct += edge.source
                direct += edge.target
            }
            if (from == to) when (from) {
                "expense" -> children.getOrPut(edge.source, ::mutableSetOf).add(edge.target)
                "income" -> children.getOrPut(edge.target, ::mutableSetOf).add(edge.source)
            }
        }
    }

    val whole = FlowPart(graph, all)
    val summary = if (direct.size in 2 until all.size) FlowPart(graph, all.filter { it in direct }) else whole
    fun opens(index: Int) = children[index]?.isNotEmpty() == true
    fun category(index: Int): FlowPart? {
        val family = children[index] ?: return null
        return FlowPart(graph, all.filter { it == index || it in family })
    }
}

internal data class FlowBar(
    val node: Int, val left: Float, val top: Float, val height: Float, val labelY: Float,
    val leading: Boolean,
)

internal data class Ribbon(val source: Int, val target: Int, val startY: Float, val endY: Float, val height: Float)
internal data class FlowFrames(val bars: Map<Int, FlowBar>, val ribbons: List<Ribbon>)

internal class FlowPart(private val graph: CashFlow.Graph, val indices: List<Int>) {
    private val nodes = graph.nodes
    private val included = indices.toSet()
    private val links = graph.links.filter { it.source in included && it.target in included }
    private val columns = rank()
    private val middleLabels = columns.size > 2 && columns.drop(1).dropLast(1).any { group ->
        group.any { nodes[it].kind != "cash_flow" }
    }
    val rows = columns.maxOfOrNull { it.size } ?: 0

    private fun rank(): List<List<Int>> {
        if (indices.isEmpty()) return emptyList()
        val ranks = IntArray(nodes.size)
        val pending = IntArray(nodes.size)
        val edges = links.groupBy { it.source }
        links.forEach { pending[it.target]++ }
        val sources = indices.filter { pending[it] == 0 }
        val ready = ArrayDeque(sources)
        while (ready.isNotEmpty()) {
            val i = ready.removeFirst()
            edges[i].orEmpty().forEach { edge ->
                ranks[edge.target] = maxOf(ranks[edge.target], ranks[i] + 1)
                if (--pending[edge.target] == 0) ready.add(edge.target)
            }
        }
        val last = indices.maxOf { ranks[it] }
        // Terminal amounts, including surplus and investments, share the rightmost column.
        indices.filterNot(edges::containsKey).forEach { ranks[it] = last }
        // Keep each branch's leaves together. A terminal amount can skip an entire column,
        // so the flat node order alone would place it across a sibling's children.
        val order = linkedSetOf<Int>()
        val stack = ArrayDeque(sources.asReversed())
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (!order.add(current)) continue
            edges[current].orEmpty().asReversed().forEach { stack.addLast(it.target) }
        }
        return order.groupBy { ranks[it] }.toSortedMap().values.toList()
    }

    fun minimumWidth(label: Float): Float = 2 * label + columns.size * BAR +
        (columns.size - 1).coerceAtLeast(0) * (if (middleLabels) label + 12f else 46f)

    fun highlighted(index: Int?): Set<Int> {
        if (index == null || index !in included) return included
        val result = mutableSetOf(index)
        for (link in links) {
            if (link.source == index) result += link.target
            if (link.target == index) result += link.source
        }
        return result
    }

    /** All coordinates are dp. Decimal ratios become floats only at the drawing boundary. */
    fun frames(width: Float, height: Float, label: Float, row: Float): FlowFrames {
        if (indices.isEmpty()) return FlowFrames(emptyMap(), emptyList())
        val gap = minOf(14f, height * .3f / (rows - 1).coerceAtLeast(1))
        val available = (height - 8f - gap * (rows - 1)).coerceAtLeast(1f)
        val largest = columns.maxOf { column -> column.sumOf { nodes[it].value.amount } }
        fun pixels(n: BigDecimal) = if (largest.signum() <= 0) 0f
            else n.divide(largest, MathContext.DECIMAL64).toFloat() * available
        val bars = mutableMapOf<Int, FlowBar>()
        val step = (width - 2 * label - BAR) / (columns.size - 1).coerceAtLeast(1)
        columns.forEachIndexed { rank, members ->
            val used = pixels(members.sumOf { nodes[it].value.amount }) + gap * (members.size - 1)
            var y = (height - used) / 2f
            var lastCenter = -row / 2f
            members.forEachIndexed { slot, i ->
                val size = pixels(nodes[i].value.amount)
                val bottom = height - row * (members.size - 1 - slot + .5f)
                val center = (y + size / 2f).coerceAtLeast(lastCenter + row).coerceAtMost(bottom)
                bars[i] = FlowBar(i, label + step * rank, y, size, center, rank == 0)
                lastCenter = center
                y += size + gap
            }
        }
        // A category with children follows its own band instead of floating halfway down
        // the canvas. Reserve space for neighbours before moving its bar and label together.
        val center = indices.firstOrNull { nodes[it].kind == "cash_flow" }
        if (center != null && middleLabels) {
            val anchor = bars.getValue(center)
            val starts = mutableMapOf<Int, Float>()
            var income = anchor.top
            var expense = anchor.top
            for (edge in links) {
                when (center) {
                    edge.source -> { starts[edge.target] = expense; expense += pixels(edge.value) }
                    edge.target -> { starts[edge.source] = income; income += pixels(edge.value) }
                }
            }
            columns.drop(1).dropLast(1).filterNot { center in it }.forEach { column ->
                var bottom = height
                var lastLabel = height + row / 2
                for (index in column.asReversed()) {
                    val old = bars.getValue(index)
                    val top = minOf(starts[index] ?: old.top, bottom - old.height)
                    bars[index] = old.copy(top = top)
                    bottom = top - gap
                }
                var top = 0f
                for (index in column) {
                    val old = bars.getValue(index)
                    val y = maxOf(top, old.top)
                    bars[index] = old.copy(top = y)
                    top = y + old.height + gap
                }
                for (slot in column.indices.reversed()) {
                    val index = column[slot]
                    val old = bars.getValue(index)
                    val labelY = (old.top + old.height / 2).coerceAtMost(lastLabel - row).coerceAtLeast(row * (slot + .5f))
                    bars[index] = old.copy(labelY = labelY)
                    lastLabel = labelY
                }
            }
        }
        val incoming = FloatArray(nodes.size)
        val outgoing = FloatArray(nodes.size)
        val ribbons = links.map { link ->
            val h = pixels(link.value)
            val start = bars.getValue(link.source).top + outgoing[link.source]
            val end = bars.getValue(link.target).top + incoming[link.target]
            outgoing[link.source] += h
            incoming[link.target] += h
            Ribbon(link.source, link.target, start, end, h)
        }
        return FlowFrames(bars, ribbons)
    }

    companion object { const val BAR = 8f }
}
