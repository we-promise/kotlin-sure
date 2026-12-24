package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import java.time.LocalDate

class BillScheduleTest {
    private val date = LocalDate.parse("2024-02-29")
    private val account = Label(id(101), "Main")
    private val due = Bill(id(1), "Rent", Money.minor(10_000, "USD"), 100.toBigDecimal(), 100.toBigDecimal(),
        account, Bill.Status.Active, "bill", false, true, 12, date, false, null, null, 1)

    private fun payment(n: Int, day: Int, units: Long = 10_000, owner: Label = account,
                        code: String = "USD", type: Nature = Nature.Expense) =
        Transaction(id(n), "Rent", date.withDayOfMonth(day), Money.minor(-units, code), type, owner, null, null,
            emptyList(), null, null, null, null, today.instant(), today.instant())

    @Test fun cycleClampsEndOfMonthAndPreservesDayAcrossYear() {
        assertEquals(LocalDate.parse("2024-01-31") to date, BillSchedule.cycle(31, date))
        assertEquals(LocalDate.parse("2023-02-28") to LocalDate.parse("2023-03-31"),
            BillSchedule.cycle(31, LocalDate.parse("2023-03-01")))
        assertEquals(LocalDate.parse("2024-12-03") to LocalDate.parse("2025-01-03"),
            BillSchedule.cycle(3, LocalDate.parse("2024-12-31")))
        assertEquals(date, BillSchedule.statuses(listOf(due.copy(day = 31)), emptyList(), date).single().due)
    }

    @Test fun matchesOnlyEligibleValuesAndDatesIncludingBothEdges() {
        fun matched(entry: Transaction) = BillSchedule.statuses(listOf(due), listOf(entry), date).single().paidBy != null
        assertTrue(matched(payment(3, 5, 9500)))
        assertTrue(matched(payment(4, 22, 10500)))
        assertFalse(matched(payment(5, 4)))
        assertFalse(matched(payment(6, 23)))
        assertFalse(matched(payment(7, 12, 9499)))
        assertFalse(matched(payment(8, 12, 10501)))
        assertFalse(matched(payment(9, 12, code = "GBP")))
        assertFalse(matched(payment(10, 12, owner = account.copy(id = id(102)))))
        assertFalse(matched(payment(11, 12, type = Nature.Income)))
    }

    @Test fun closestWinsTiesByStableIdAndOnePaymentCannotPayTwoBills() {
        val options = listOf(payment(5, 12), payment(4, 12), payment(3, 10))
        val results = BillSchedule.statuses((1..4).map { due.copy(id = id(it)) }.reversed(), options, date)
        assertEquals(listOf(id(4), id(5), id(3), null), results.map { it.paidBy?.id })
        assertEquals(results, BillSchedule.statuses(results.map { it.bill }, options.reversed(), date))
    }

    @Test fun monthlyTotalsIncludeActualPaymentAndNeverCombineCurrenciesOrIncome() {
        val paid = BillStatus(due, date, payment(302, 12, 9864))
        val waiting = BillStatus(due.copy(id = id(2)), date, null)
        val paycheck = BillStatus(due.copy(id = id(3), income = true), date, payment(303, 12, type = Nature.Income))
        fun other(number: Int, code: String) = BillStatus(
            due.copy(id = id(number), amount = Money.minor(1_234, code)), date, null)
        val summary = MonthlyBills(listOf(waiting, paid, paycheck, other(4, "EUR"), other(5, "JPY"), other(6, "JPY")))
        assertEquals(listOf(Money.minor(9864, "USD")), summary.paidSoFar)
        assertEquals(listOf(Money.minor(2468, "JPY"), Money.minor(1234, "EUR"), Money.minor(10000, "USD")), summary.toPay)
        assertEquals(listOf(paycheck), summary.incoming)
        assertEquals(Money.minor(-9864, "USD"), paid.paidBy!!.money)
    }

    @Test fun suggestionsAreDeduplicatedByAccountAmountCurrencyAndDay() {
        val suggestion = due.copy(id = id(2), status = Bill.Status.Suggested)
        val other = suggestion.copy(id = id(3), day = 1)
        assertEquals(listOf(other), BillSchedule.suggestions(listOf(suggestion, due, other.copy(id = id(4)), other)))
    }

    @Test fun serverEditsOmitImmutableBillFieldsAndPublishOnlyAfterSuccess() = runTest {
        val fake = Fake()
        val bills = fake.signedIn().bills
        val draft = Account(account.id, account.name, null, null, due.amount, false, "active")
        val body = """{"id":"${due.id}","name":"Rent","currency":"USD","amount_cents":10000,"expected_day_of_month":12,
            "next_expected_date":"2024-03-12","status":"active","occurrence_count":1}"""
        fake.reply(response(body, 201))
        val created = bills.create("Rent", draft, due.amount, 12, false, date)
        fun sent() = Json.parseToJsonElement(fake.calls.last().body!!).jsonObject.getValue("recurring_transaction").jsonObject
        assertEquals("2024-02-12", sent().getValue("last_occurrence_date").jsonPrimitive.content)
        assertEquals("2024-03-12", sent().getValue("next_expected_date").jsonPrimitive.content)
        fake.reply(response(body.replace("month\":12", "month\":13")))
        val update = bills.edit(created, 13, created.next, false, "", "")
        assertEquals(13, update.day)
        assertEquals(setOf("expected_day_of_month"), sent().keys)
        fails(Problem.InvalidInput) { bills.edit(update, 12, created.next, false, "file:///private", "") }
        val prior = fake.calls.size
        assertEquals(update, bills.edit(update, update.day, update.next, update.autopay, "  ", "  "))
        assertEquals(prior, fake.calls.size)
        fake.reply(response(body.replace("active", "inactive")))
        assertEquals(Bill.Status.Inactive, bills.track(update, false).status)
        assertEquals(setOf("status"), sent().keys)
        fake.reply(response("{}", 422))
        fails(Problem.InvalidInput) { bills.delete(due.id) }
    }
}
