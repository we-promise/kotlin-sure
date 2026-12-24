package am.sure.insights.design

import am.sure.core.domain.Money
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import kotlin.math.abs

data class PlotPoint(val date: LocalDate, val value: Money)

/** Absolute series keep gaps between dates. Two cumulative months share day positions
 * including the folded final point of a longer comparison month. */
internal class TrendScale(points: List<PlotPoint>, baseline: List<PlotPoint>, days: Int) {
    private val amounts = (points + baseline).map { it.value.amount }
    private val comparison = baseline.isNotEmpty()
    private val first = amounts.min()
    private val last = amounts.max()
    val low: BigDecimal = if (comparison) minOf(BigDecimal.ZERO, first) else first
    val high: BigDecimal = if (comparison) maxOf(BigDecimal.ZERO, last) else last
    private val range = high - low
    val ticks = if (range.signum() == 0) listOf(low) else listOf(high, low + range.divide(2.toBigDecimal()), low)

    private val origin = points.first().date.toEpochDay()
    private val width = if (comparison) days - 1L else points.last().date.toEpochDay() - origin
    private val positions = FloatArray(maxOf(points.size, baseline.size)) { index ->
        val offset = if (comparison) index.toLong() else points[index].date.toEpochDay() - origin
        if (width == 0L) 0.5f else offset.toFloat() / width
    }
    val lastIndex get() = positions.lastIndex

    fun x(index: Int) = positions[index]
    fun y(amount: BigDecimal): Float = if (range.signum() == 0) 0.5f
        else (high - amount).divide(range, MathContext.DECIMAL64).toFloat().coerceIn(0f, 1f)

    fun nearest(position: Float) = positions.indices.minBy { abs(positions[it] - position) }
}
