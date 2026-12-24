package am.sure.insights.design

import am.sure.core.domain.Money
import java.time.LocalDate
import kotlin.test.*

class TrendScaleTest {
    private fun point(day: Int, raw: String, month: Int = 3) =
        PlotPoint(LocalDate.of(2024, month, day), Money(raw.toBigDecimal(), "USD"))

    @Test fun sparseDatesKeepTheirPositionAndSmallChangesStayDistinct() {
        val points = listOf(point(1, "100000000000.05"), point(2, "100000000000.04"), point(11, "100000000000.06"))
        val scale = TrendScale(points, emptyList(), points.size)
        assertEquals(.1f, scale.x(1))
        assertEquals(.5f, scale.y(points.first().value.amount))
        assertEquals(1f, scale.y(points[1].value.amount))
        assertEquals(0f, scale.y(points.last().value.amount))
        assertEquals(1, scale.nearest(.3f))
        assertEquals(2, scale.nearest(.72f))
    }

    @Test fun onePointHasOneLabelAndNoImaginarySecondDay() {
        val point = point(7, "-24.50")
        val scale = TrendScale(listOf(point), emptyList(), 1)
        assertEquals(0, scale.lastIndex)
        assertEquals(0, scale.nearest(1f))
        assertEquals(.5f, scale.x(0))
        assertEquals(.5f, scale.y(point.value.amount))
        assertEquals(listOf(point.value.amount), scale.ticks)
    }

    @Test fun spendingHasZeroBaselineAndOnlyRealDaysCanBeSelected() {
        val firstWeek = (1..7).map { point(it, it.toString()) }
        val previous = (1..29).map { point(it, it.toString(), 2) }
        val scale = TrendScale(firstWeek, previous, 31)
        assertEquals(28, scale.lastIndex)
        assertEquals(28, scale.nearest(1f))
        assertEquals(28f / 30, scale.x(28))
        assertEquals(0, scale.low.signum())
    }
}
