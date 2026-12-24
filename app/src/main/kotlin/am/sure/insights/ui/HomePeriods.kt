package am.sure.insights.ui

import java.time.LocalDate
import java.time.YearMonth

/** Home's summary stepper and the 12-month Spending picker have independent calendars. */
internal data class HomePeriods(
    val day: LocalDate,
    val summary: YearMonth = YearMonth.from(day).minusMonths(if (day.dayOfMonth <= 3) 1 else 0),
    val spending: YearMonth = YearMonth.from(day),
) {
    val current: YearMonth get() = YearMonth.from(day)

    fun select(target: YearMonth, comparison: Boolean): HomePeriods {
        if (target.year < 1 || target > current) return this
        if (!comparison) return copy(summary = target)
        if (target < current.minusMonths(11)) return this
        return copy(spending = target)
    }

    /** Keep the open reporting period. Spending follows a new month only from the latest one
     * or when a historical choice is no longer in the picker. */
    fun onDate(date: LocalDate): HomePeriods {
        if (date == day) return this
        val next = YearMonth.from(date)
        val selected = spending.takeIf { it != current && it in next.minusMonths(11)..next }
        return HomePeriods(date, minOf(summary, next), selected ?: next)
    }
}
