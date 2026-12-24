package am.sure.core.api

import am.sure.core.domain.*
import am.sure.core.domain.CashFlow.*
import am.sure.core.session.Read
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

suspend fun SureClient.cashFlow(month: YearMonth): Read<CashFlow> = auth.downloads.read("month/$month") {
    val query = listOf("month" to month.atDay(1).toString(), "include" to "sankey")
    val data = decode<FlowDTO>(auth.request("cash_flow", query = query))
    decoded { data.record(month) }
}

@Serializable
private class FlowDTO(
    val month: String, val as_of: String, val time_zone: String, val currency: String,
    val period: Period, val income: String, val spending: String, val net_savings: String,
    val savings_rate: String? = null, val spending_comparison: Comparison, val sankey: JsonElement? = null,
) {
    fun record(requested: YearMonth): CashFlow {
        val start = month.date()
        val asOf = as_of.date()
        ZoneId.of(time_zone)
        requireData(start == requested.atDay(1) && start <= asOf)
        val last = minOf(asOf, requested.atEndOfMonth())
        fun money(value: String) = Money(exactDecimal(value), currency)
        fun series(raw: List<Point>, from: LocalDate, to: LocalDate, dates: Period): List<Daily> {
            requireData(dates.start_date.date() == from && dates.end_date.date() == to && raw.size == to.dayOfMonth)
            var prior = BigDecimal.ZERO
            return raw.mapIndexed { index, point ->
                val amount = money(point.amount)
                requireData(point.date.date() == from.plusDays(index.toLong()) && amount.amount >= prior)
                prior = amount.amount
                Daily(point.date.date(), amount)
            }
        }
        val c = spending_comparison
        val current = series(c.current, start, last, period)
        val prior = series(c.previous, start.minusMonths(1), start.minusDays(1), c.previous_period)
        val day = if (YearMonth.from(asOf) == requested) minOf(current.size, prior.size) else prior.size
        val baseline = prior[day - 1]
        val total = current.last().amount.amount
        requireData(c.comparison_end_date.date() == baseline.date &&
            total.compareTo(exactDecimal(c.current_total)) == 0 &&
            baseline.amount.amount.compareTo(exactDecimal(c.comparison_total)) == 0 &&
            (total - baseline.amount.amount).compareTo(exactDecimal(c.delta)) == 0)
        val net = money(net_savings)
        // The optional graph is independently validated. Gross figures remain useful if it is missing or invalid.
        val graph = try {
            sankey?.let { decoded { wire.decodeFromJsonElement(GraphDTO.serializer(), it).record(net) } }
        } catch (_: Failure) { null }
        return CashFlow(start, asOf, money(income), money(spending), net, savings_rate?.let(::exactDecimal),
            current, prior, day, graph)
    }
}

@Serializable private class Period(val start_date: String, val end_date: String)
@Serializable private class Point(val date: String, val amount: String)
@Serializable private class Comparison(
    val previous_period: Period, val current_total: String, val comparison_total: String,
    val comparison_end_date: String, val delta: String, val current: List<Point>, val previous: List<Point>,
)

@Serializable internal class NodeDTO(
    val id: String, val name: String, val kind: String, val value: String, val percentage: String, val color: String? = null,
)
@Serializable internal class LinkDTO(val source: Int, val target: Int, val value: String, val percentage: String)
@Serializable
internal class GraphDTO(
    val basis: String, val income: String, val spending: String, val net_savings: String,
    val invested: String? = null, private val nodes: List<NodeDTO>, private val links: List<LinkDTO>,
) {
    fun record(net: Money): Graph {
        val inflow = exactDecimal(income)
        val outflow = exactDecimal(spending)
        val investments = invested?.let(::exactDecimal) ?: BigDecimal.ZERO
        val zero = BigDecimal.ZERO
        requireData(basis == "net_by_category" && listOf(inflow, outflow, investments).all { it >= zero } &&
            exactDecimal(net_savings).compareTo(net.amount) == 0 && (inflow - outflow).compareTo(net.amount) == 0 &&
            nodes.distinctBy { it.id }.size == nodes.size)
        val kinds = setOf("income", "expense", "cash_flow", "surplus", "deficit", "invested")
        fun value(raw: String, percent: String): BigDecimal {
            val n = exactDecimal(raw)
            requireData(n > zero && exactDecimal(percent) in zero..100.toBigDecimal())
            return n
        }
        val entries = nodes.map {
            requireData(it.kind in kinds && it.id.isNotEmpty() && it.name.isNotEmpty())
            Node(it.name, it.kind, Money(value(it.value, it.percentage), net.currency), it.color, exactDecimal(it.percentage))
        }
        val incoming = Array(nodes.size) { zero }
        val outgoing = Array(nodes.size) { zero }
        val edges = Array(nodes.size) { mutableListOf<Int>() }
        val adjacent = Array(nodes.size) { mutableListOf<Int>() }
        val degree = IntArray(nodes.size)
        val flows = links.map {
            val from = it.source
            val to = it.target
            requireData(from != to && from in nodes.indices && to in nodes.indices)
            val n = value(it.value, it.percentage)
            incoming[to] += n
            outgoing[from] += n
            edges[from].add(to)
            adjacent[from].add(to)
            adjacent[to].add(from)
            degree[to]++
            Link(from, to, n)
        }
        val queue = nodes.indices.filter { degree[it] == 0 }.toMutableList()
        var cursor = 0
        while (cursor < queue.size) {
            for (to in edges[queue[cursor++]]) if (--degree[to] == 0) queue.add(to)
        }
        requireData(queue.size == nodes.size && nodes.indices.all {
            maxOf(incoming[it], outgoing[it]).compareTo(entries[it].value.amount) == 0
        })
        if (nodes.isEmpty()) {
            requireData(maxOf(inflow, outflow + investments).signum() == 0)
        } else {
            val center = nodes.indices.singleOrNull { nodes[it].kind == "cash_flow" } ?: throw Failure(Problem.Malformed)
            requireData(incoming[center].compareTo(outgoing[center]) == 0 &&
                incoming[center].compareTo(maxOf(inflow, outflow + investments)) == 0)
            val seen = mutableSetOf(center)
            val pending = ArrayDeque(listOf(center))
            while (pending.isNotEmpty()) {
                for (next in adjacent[pending.removeFirst()]) if (seen.add(next)) pending.add(next)
            }
            fun total(kind: String) = flows.filter {
                if (kind == "income") it.target == center && nodes[it.source].kind == kind
                else it.source == center && nodes[it.target].kind == kind
            }.sumOf { it.value }
            requireData(seen.size == nodes.size && total("income").compareTo(inflow) == 0 &&
                total("expense").compareTo(outflow) == 0 && total("invested").compareTo(investments) == 0)
        }
        return Graph(entries, flows)
    }
}
