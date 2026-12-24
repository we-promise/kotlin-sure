package am.sure.insights.ui

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.*

class HomePeriodsTest {
    @Test fun firstThreeDaysAffectOnlyTheIncomeSummary() {
        val january = YearMonth.of(2027, 1)
        for (day in 1..4) {
            val periods = HomePeriods(january.atDay(day))
            assertEquals(january, periods.spending)
            assertEquals(if (day <= 3) january.minusMonths(1) else january, periods.summary)
        }
    }

    @Test fun summaryGoesFurtherBackWhileSpendingStaysWithinTwelveMonths() {
        val now = YearMonth.of(2026, 12)
        val periods = HomePeriods(now.atDay(5))
        val history = periods.select(now.minusMonths(17), false)
        assertEquals(now.minusMonths(17), history.summary)
        assertEquals(history, history.select(now.minusMonths(12), true))
        assertEquals(now.minusMonths(11), history.select(now.minusMonths(11), true).spending)
        assertEquals(history, history.select(now.plusMonths(1), false))
        assertEquals(history, history.select(now.plusMonths(1), true))
    }

    @Test fun leapDayRolloverPreservesSelectedHistoryAndAdvancesCurrentSpending() {
        val feb = YearMonth.of(2024, 2)
        val march = LocalDate.of(2024, 3, 1)
        val original = HomePeriods(feb.atEndOfMonth())
        val changed = original.onDate(march)
        assertEquals(feb, changed.summary)
        assertEquals(feb.plusMonths(1), changed.spending)
        assertEquals(feb.minusMonths(1), original.select(feb.minusMonths(1), true).onDate(march).spending)
        assertEquals(changed.spending, original.select(feb.minusMonths(11), true).onDate(march).spending)
        assertEquals(feb, changed.onDate(feb.atEndOfMonth()).spending)
    }
}
