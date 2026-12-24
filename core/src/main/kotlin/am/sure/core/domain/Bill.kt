package am.sure.core.domain

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

data class Bill(
    val id: String, val name: String, val amount: Money, val low: BigDecimal, val high: BigDecimal,
    val account: Label?, val status: Status, val kind: String?, val income: Boolean, val monthly: Boolean,
    val day: Int, val next: LocalDate, val autopay: Boolean, val link: String?, val notes: String?, val count: Int,
) {
    enum class Status { Active, Suggested, Paused, Inactive, Ended }
}

data class BillStatus(val bill: Bill, val due: LocalDate, val paidBy: Transaction?) {
    // Bill displays use magnitudes. The transaction keeps its original sign and classification.
    val amount get() = paidBy?.money?.let { it.copy(amount = it.amount.abs()) } ?: bill.amount
}

class MonthlyBills(val entries: List<BillStatus>) {
    val upcoming = entries.filter { !it.bill.income && it.paidBy == null }
    val paid = entries.filter { !it.bill.income && it.paidBy != null }
    val incoming = entries.filter { it.bill.income }
    val toPay = totals(upcoming)
    val paidSoFar = totals(paid)

    /** Keep currencies separate. Most frequent currency comes first, ties use the currency code. */
    private fun totals(rows: List<BillStatus>) = rows.groupBy { it.amount.currency }
        .entries.sortedWith(compareByDescending<Map.Entry<String, List<BillStatus>>> { it.value.size }.thenBy { it.key })
        .map { (currency, items) -> Money(items.sumOf { it.amount.amount }, currency) }
}

object BillSchedule {
    private fun YearMonth.due(day: Int): LocalDate = atDay(day.coerceIn(1, lengthOfMonth()))

    fun cycle(day: Int, today: LocalDate): Pair<LocalDate, LocalDate> {
        val month = YearMonth.from(today)
        val due = month.due(day)
        return if (due < today) due to month.plusMonths(1).due(day) else month.minusMonths(1).due(day) to due
    }

    fun statuses(bills: List<Bill>, transactions: List<Transaction>, today: LocalDate): List<BillStatus> {
        val used = mutableSetOf<String>()
        val month = YearMonth.from(today)
        val sorted = transactions.sortedBy { it.money.amount.abs() }
        return bills.filter { it.monthly && it.status == Bill.Status.Active }
            .sortedWith(compareBy(Bill::day, Bill::id)).map { bill ->
                val due = month.due(bill.day)
                val low = bill.low * "0.95".toBigDecimal()
                val high = bill.high * "1.05".toBigDecimal()
                var first = 0
                var end = sorted.size
                while (first < end) {
                    val mid = (first + end) ushr 1
                    if (sorted[mid].money.amount.abs() < low) first = mid + 1 else end = mid
                }
                fun distance(payment: Transaction) = ChronoUnit.DAYS.between(due, payment.date)
                val match = sorted.subList(first, sorted.size).asSequence()
                    .takeWhile { it.money.amount.abs() <= high }
                    .filter { payment ->
                        payment.id !in used && payment.date <= today &&
                            (bill.account == null || bill.account.id == payment.account.id) &&
                            (payment.nature == Nature.Income) == bill.income &&
                            payment.money.currency == bill.amount.currency && distance(payment) in -7L..10L
                    }.minWithOrNull(compareBy({ abs(distance(it)) }, Transaction::id))
                if (match != null) used.add(match.id)
                BillStatus(bill, due, match)
            }
    }

    fun suggestions(bills: List<Bill>): List<Bill> {
        fun key(bill: Bill) = Triple(bill.account?.id, bill.amount, bill.day)
        val existing = bills.filter { it.status == Bill.Status.Active }.mapTo(mutableSetOf(), ::key)
        return bills.filter { it.status == Bill.Status.Suggested }
            .sortedWith(compareBy(Bill::day, Bill::name, Bill::id)).filter { existing.add(key(it)) }
    }
}
