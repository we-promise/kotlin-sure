package am.sure.insights.design

import am.sure.core.domain.CashFlow
import am.sure.core.domain.Money
import kotlin.test.*

class FlowLayoutTest {
    private fun node(kind: String, value: Int) = CashFlow.Node("Same name", kind, Money.minor(value.toLong(), "USD"), null)
    private fun link(from: Int, to: Int, value: String) = CashFlow.Link(from, to, value.toBigDecimal())
    private val graph = CashFlow.Graph(
        listOf(node("income", 200), node("income", 300), node("income", 500), node("cash_flow", 500),
            node("expense", 425), node("surplus", 75), node("expense", 424), node("expense", 1)),
        listOf(link(0, 2, "2"), link(1, 2, "3"), link(2, 3, "5"), link(3, 4, "4.25"),
            link(3, 5, ".75"), link(4, 6, "4.24"), link(4, 7, ".01")),
    )
    private val layout = FlowLayout(graph)

    @Test fun firstLevelAndBreakdownsUseOriginalIdentityAndDirection() {
        assertEquals(listOf(2, 3, 4, 5), layout.summary.indices)
        assertTrue(layout.summary.minimumWidth(90f) < layout.whole.minimumWidth(90f))
        assertEquals(listOf(0, 1, 2), layout.category(2)?.indices)
        assertEquals(listOf(4, 6, 7), layout.category(4)?.indices)
        assertNull(layout.category(3))
        assertNull(layout.category(6))
        assertEquals(setOf(4, 3, 6, 7), layout.whole.highlighted(4))
        assertEquals(setOf(3, 4), layout.summary.highlighted(4))
        assertEquals(setOf(2, 3, 4, 5), layout.summary.highlighted(0))
    }

    @Test fun expenseChildrenDoNotCrossTheBandToSurplus() {
        val layout = layout.whole.frames(800f, 440f, 85f, 48f)
        val parent = layout.bars.getValue(4)
        val surplus = layout.bars.getValue(5)
        assertTrue(layout.bars.getValue(7).top < surplus.top)
        assertTrue(parent.top + parent.height <= surplus.top + 1f)
        assertTrue(layout.ribbons.first { it.target == 4 }.startY < layout.ribbons.first { it.target == 5 }.startY)
    }

    @Test fun differentScalesReflowBarsAndKeepTinyCategoriesSelectable() {
        for (part in listOf(layout.whole, layout.summary, layout.category(4)!!)) {
            for (text in listOf(1f, 1.5f, 2f)) {
                val label = 85f * text
                val row = 48f * text
                val height = 20f + row * part.rows
                val width = part.minimumWidth(label)
                val frame = part.frames(width, height, label, row)
                assertEquals(part.indices.toSet(), frame.bars.keys)
                for (column in frame.bars.values.groupBy { it.left }.values) {
                    val ordered = column.sortedBy { it.top }
                    for (entry in ordered) {
                        assertTrue(entry.top >= 0f && entry.top + entry.height <= height + .01f)
                        assertTrue(entry.left >= label && entry.left + FlowPart.BAR + label <= width + .01f)
                        assertTrue(entry.labelY in row / 2..height - row / 2)
                    }
                    assertTrue(ordered.zipWithNext().all { (a, b) ->
                        b.labelY - a.labelY >= row - .01f && a.top + a.height <= b.top
                    })
                }
                for (ribbon in frame.ribbons) {
                    val source = frame.bars.getValue(ribbon.source)
                    val target = frame.bars.getValue(ribbon.target)
                    assertTrue(source.left < target.left)
                    assertTrue(ribbon.startY + ribbon.height <= source.top + source.height + .01f)
                    assertTrue(ribbon.endY + ribbon.height <= target.top + target.height + .01f)
                }
            }
        }
    }
}
