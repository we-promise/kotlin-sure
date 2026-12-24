package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.test.*

class FinanceTest {
    @Test fun minorUnitsAreExact() {
        assertEquals("123", Money.minor(123, "JPY").amount.toPlainString())
        assertEquals("-0.123", Money.minor(-123, "KWD").amount.toPlainString())
        assertEquals("0.2", Money.minor(1, "MGA").amount.toPlainString())
        assertEquals("0.00000001", Money.minor(1, "BTC").amount.toPlainString())
        assertEquals("92233720368547758.07", Money.minor(Long.MAX_VALUE, "USD").amount.toPlainString())
        assertEquals("$0.00", Money.minor(0, "USD").formatted(Locale.US))
        fails(Problem.Malformed) { Money.minor(1, "ZZZ") }
        fails(Problem.InvalidInput) { Money.entered("5.1", "JPY") }
        fails(Problem.InvalidInput) { Money.entered("1.9", "MRU") }
        assertEquals("1.8", Money.entered("1,8", "MRU").amount.toPlainString())
    }

    @Test fun accountsAndBankMembershipByIdOnly() = runTest {
        val fake = Fake()
        fake.give("accounts-page-1", "accounts-page-2")
        val client = fake.connection.apiKey(server, "test-only")
        val list = client.accounts().value
        assertEquals(3, list.size)
        assertEquals("420.15", list[1].shownBalance.amount.toPlainString())
        assertEquals("2", fake.calls.last().url.queryParameter("page"))
        fake.give("provider-connections-success", "provider-connections-without-account-ids",
            "provider-connections-malformed-account-ids", "provider-connections-malformed")
        val banks = client.banks()
        assertNotNull(Bank.lastSync("00000000-0000-4000-8000-00000000a001", banks))
        assertNull(Bank.lastSync(list.first().id, banks))
        assertTrue(client.banks().all { it.accountIds.isEmpty() })
        repeat(2) { fails(Problem.Malformed) { client.banks() } }
    }

    @Test fun preciseServerTotalsAndInvalidCurrency() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fake.give("balance-sheet-success", "balance-sheet-fx-precision", "balance-sheet-mismatched-currency")
        assertEquals("987654321.09", client.balanceSheet().value.netWorth.amount.toPlainString())
        assertEquals("12.345", client.balanceSheet().value.netWorth.amount.toPlainString())
        fails(Problem.Malformed) { client.balanceSheet() }
    }

    @Test fun recentHistoryHasExactInclusiveDatesAndSignedValues() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fake.give("transactions-page-1", "transactions-page-2")
        val recent = client.transactions.history(History.recent(today)).value
        assertEquals(listOf("-52.4", "2500", "-850"), recent.map { it.money.amount.toPlainString() })
        assertEquals("2026-08-21", fake.calls.last().url.queryParameter("start_date"))
        assertEquals("2026-08-27", fake.calls.last().url.queryParameter("end_date"))
        assertEquals(LocalDate.parse("2026-07-28"), History.account(id(101), today).start)
        fake.give("transactions-amount-cents-only", "transactions-missing-cents",
            "transactions-inconsistent-sign", "transactions-malformed-date")
        assertEquals(setOf("-12.34", "56.78"), client.transactions.history().value.map { it.money.amount.toPlainString() }.toSet())
        repeat(3) { fails(Problem.Malformed) { client.transactions.history() } }
    }

    @Test fun transactionChangesPreserveUntouchedFields() = runTest {
        val fake = Fake()
        val api = fake.signedIn().transactions
        val obj = Json.parseToJsonElement(fixture("transactions-page-1")).jsonObject["transactions"]!!.jsonArray.first()
        val draft = TransactionEdit("A", LocalDate.now(today), Money.entered("1.26", "USD"), Nature.Expense, "", null)
        fun payload() = Json.parseToJsonElement(fake.calls.last().body!!).jsonObject["transaction"]!!.jsonObject
        fake.reply(response(obj.toString(), 201))
        api.create(id(101), draft)
        assertFalse("category_id" in payload())
        assertEquals(JsonPrimitive("expense"), payload()["nature"])
        assertFalse(payload()["amount"]!!.jsonPrimitive.isString)
        fake.reply(response(obj.toString()))
        api.edit(id(201), draft)
        assertEquals(JsonNull, payload()["category_id"])
        assertEquals(JsonPrimitive(""), payload()["notes"])
        assertFalse("merchant_id" in payload() || "tag_ids" in payload() || "account_id" in payload())
        fake.reply(response(obj.toString()))
        api.edit(id(201), draft.copy(tagIds = emptySet()))
        assertEquals(JsonArray(emptyList()), payload()["tag_ids"])
        fake.reply(response(obj.toString()))
        api.move(id(201), id(301))
        assertEquals(setOf("category_id"), payload().keys)
    }

    @Test fun completeBudgetHydrationAndAbsentBudget() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fun summaries() {
            fake.give("budgets-page-1", "budgets-page-2")
            fake.give("budget-categories-page-1", "budget-categories-page-2")
        }
        summaries()
        fake.give("budget-category-groceries-detail", "budget-category-housing-detail")
        val budget = assertNotNull(client.budget().value)
        fake.reply(response("""{"id":"${id(602)}","currency":"USD","available_to_allocate_cents":-100}"""))
        assertEquals(Money.minor(-100, "USD"), client.budgetOverview(budget).available)
        fake.reply(response("""{"id":"${id(602)}","currency":"JPY"}"""))
        fails(Problem.Malformed) { client.budgetOverview(budget) }
        fake.reply(response("{}", 503))
        fails(Problem.Server) { client.budgetOverview(budget) }
        fake.offline()
        assertEquals(budget, client.budget().value)
        assertEquals(listOf("123.45", "699.99"), budget.categories.map { it.spent.amount.toPlainString() })
        summaries()
        fake.give("budget-category-malformed-detail", "budgets-multiple-current", "budgets-malformed", "budgets-no-current")
        repeat(3) { fails(Problem.Malformed) { client.budget() } }
        assertNull(client.budget().value)
    }

    @Test fun noBudgetAndABudgetWithoutCategoriesRemainDistinctOffline() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fake.give("budgets-empty")
        assertNull(client.budget().value)
        fake.offline()
        assertNull(client.budget().value)

        fake.give("budgets-page-1", "budgets-page-2", "budget-categories-empty")
        val empty = assertNotNull(client.budget().value)
        assertTrue(empty.categories.isEmpty())
        fake.give("budgets-page-1", "budgets-page-2", "budget-categories-malformed")
        fails(Problem.Malformed) { client.budget() }
        fake.offline()
        assertEquals(empty, client.budget().value)
    }

    @Test fun failedInsightReadsCannotHideAnAuthenticationFailureOrReplaceAnEmptyFeed() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fake.give("insights-success", "insights-empty")
        assertEquals(2, client.insights().value.size)
        assertTrue(client.insights().value.isEmpty())
        fake.reply(sample("error-unauthorized", 401))
        fails(Problem.SignIn) { client.insights() }
        fake.reply(sample("error-malformed", 503))
        fails(Problem.Server) { client.insights() }
        fake.offline()
        val saved = client.insights()
        assertEquals(Problem.Offline, saved.fallback)
        assertTrue(saved.value.isEmpty())
    }

    @Test fun cashFlowValidatesUnfoldedDaysAndIgnoresOnlyBrokenGraph() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        val month = YearMonth.of(2024, 2)
        fake.give("cash-flow-success", "cash-flow-empty", "cash-flow-malformed")
        val flow = client.cashFlow(month).value
        assertEquals("22.345", flow.delta.amount.toPlainString())
        assertEquals(15, flow.comparisonDay)
        assertEquals("96.8", flow.graph?.nodes?.last()?.percentage?.toPlainString())
        assertEquals(29, flow.previousPlot.size)
        assertEquals(31, flow.previousPlot.last().date.dayOfMonth)
        assertEquals("sankey", fake.calls.last().url.queryParameter("include"))
        assertEquals(0, client.cashFlow(month).value.currentTotal.amount.signum())
        fails(Problem.Malformed) { client.cashFlow(month) }
        val json = fixture("cash-flow-success").trim().dropLast(1) + ""","sankey":{"basis":"other"}}"""
        fake.reply(response(json))
        assertNull(client.cashFlow(month).value.graph)
        for (suffix in listOf("invested", "deficit")) {
            val graph = decode<GraphDTO>(fixture("cash-flow-sankey-$suffix"))
            assertTrue(graph.record(Money(graph.net_savings.toBigDecimal(), "USD")).links.isNotEmpty())
            fails(Problem.Malformed) { graph.record(Money.minor(1, "USD")) }
        }
    }

    @Test fun insightPreviewAndAcknowledgmentRequireDistinctResponses() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fake.give("insights-success", "insights-malformed")
        val items = client.insights().value
        assertEquals(2, items.size)
        fails(Problem.Malformed) { client.insights() }
        fake.reply(sample("error-preview-disabled", 403))
        fails(Problem.Preview) { client.insights() }
        fake.reply(sample("error-insufficient-scope", 403))
        fails(Problem.Scope) { client.acknowledge(items.first().id) }
        fake.offline()
        assertEquals(items, client.insights().value)
        fake.reply(response(status = 204))
        client.acknowledge(items.first().id)
        assertEquals(Method.PATCH, fake.calls.last().method)
        fake.offline()
        assertEquals(items.drop(1), client.insights().value)
    }
}
