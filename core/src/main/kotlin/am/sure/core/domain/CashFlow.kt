@file:kotlinx.serialization.UseSerializers(DateCodec::class, DecimalCodec::class)
package am.sure.core.domain

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.time.LocalDate

@Serializable
data class CashFlow(
    val month: LocalDate, val asOf: LocalDate, val income: Money, val spending: Money, val net: Money,
    val savingsRate: BigDecimal?, val current: List<Daily>, val previous: List<Daily>,
    val comparisonDay: Int, val graph: Graph?,
) {
    val currentTotal get() = current.last().amount
    val previousTotal get() = previous[comparisonDay - 1].amount
    val delta get() = currentTotal - previousTotal
    val previousPlot: List<Daily> get() = if (previous.size <= month.lengthOfMonth()) previous
        else previous.take(month.lengthOfMonth() - 1) + previous.last()

    @Serializable data class Daily(val date: LocalDate, val amount: Money)
    @Serializable data class Graph(val nodes: List<Node>, val links: List<Link>)
    @Serializable data class Node(
        val name: String, val kind: String, val value: Money, val color: String?,
        // Downloads made before the interactive chart lack the server percentage.
        val percentage: BigDecimal? = null,
    )
    @Serializable data class Link(val source: Int, val target: Int, val value: BigDecimal)
}
