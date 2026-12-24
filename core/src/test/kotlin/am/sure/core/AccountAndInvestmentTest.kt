package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import java.time.LocalDate

internal fun collection(key: String, vararg rows: String, meta: String = "pagination", page: String = "page"): String =
    """{"$key":[${rows.joinToString(",")}],"$meta":{"$page":1,"per_page":100,"total_count":${rows.size},"total_pages":1}}"""

class AccountAndInvestmentTest {
    private val account = Account(id(11), "Main", "depository", null, Money.minor(125, "USD"), false, "active")
    private val date = LocalDate.now(today)
    private val reference = """{"id":"${account.id}","name":"Main","account_type":"investment"}"""
    private val security = """{"id":"${id(40)}","ticker":"ABC","name":"Sample Fund"}"""

    @Test fun groupsDoNotMixCurrenciesOrInvertAnAmountTwice() {
        val debt = account.copy(kind = "credit_card", liability = true)
        assertEquals(AccountGroup.Credit, AccountGroup.of(debt))
        assertEquals(AccountGroup.Property, AccountGroup.of(account.copy(kind = "real_estate")))
        assertEquals(AccountGroup.Investments, AccountGroup.of(account.copy(kind = "investment")))
        assertEquals(Money.minor(-125, "USD"), debt.shownBalance)
        assertEquals(1, setOf(Money("2.50".toBigDecimal(), "USD"), Money.minor(250, "USD")).size)
        assertNotEquals(Money.minor(250, "USD"), Money.minor(250, "EUR"))
        assertEquals(Money.minor(-250, "USD"), AccountGroup.subtotal(listOf(debt, debt.copy(id = id(12)))))
        assertNull(AccountGroup.subtotal(listOf(debt)))
        assertNull(AccountGroup.subtotal(listOf(account, debt)))
        assertNull(AccountGroup.subtotal(listOf(account, account.copy(balance = Money.minor(40, "JPY")))))
    }

    @Test fun recordedAmountsAllowNegativeAndZeroButRespectCurrencyPrecision() {
        assertEquals("-1.25", Money.recorded("-1.25".toBigDecimal(), "USD").amount.toPlainString())
        assertEquals(0, Money.recorded(0.toBigDecimal(), "JPY").amount.signum())
        assertEquals("0.001", Money.recorded("0.001".toBigDecimal(), "KWD").amount.toPlainString())
        assertEquals("0.2", Money.recorded("0.2".toBigDecimal(), "MRU").amount.toPlainString())
        fails(Problem.InvalidInput) { Money.recorded("0.1".toBigDecimal(), "MRU") }
        fails(Problem.InvalidInput) { Money.recorded("1.1".toBigDecimal(), "JPY") }
        fails(Problem.InvalidInput) { Money.recorded(Long.MAX_VALUE.toBigDecimal(), "USD") }
        fails(Problem.InvalidInput) { Money.entered("0", "USD") }
    }

    @Test fun balanceReadsAreScopedAndReturnedInChronologicalOrder() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fun row(n: Int, days: Long) = """{"id":"${id(n)}","date":"${date.minusDays(days)}","currency":"USD",
            "balance_cents":$n,"account":$reference}"""
        fake.reply(response(collection("balances", row(2, 0), row(1, 1))))
        val series = client.balances(account, date.minusDays(1), date)
        assertEquals(listOf(date.minusDays(1), date), series.map { it.date })
        assertEquals(account.id, fake.calls.last().url.queryParameter("account_id"))
        fake.reply(response(collection("balances", row(2, 5))))
        fails(Problem.Malformed) { client.balances(account, date.minusDays(1), date) }
        fake.reply(response(collection("balances", row(2, 0))))
        fails(Problem.Malformed) { client.balances(account.copy(id = id(80)), date.minusDays(1), date) }
    }

    @Test fun valuationEditsKeepAccountFixedAndAreExact() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        val body = """{"id":"${id(9)}","date":"$date","currency":"USD","amount":"-1.50","kind":"reconciliation","account":$reference}"""
        fake.reply(response(body, 201))
        val result = client.saveValue(account, date, "-1.50".toBigDecimal(), "Example")
        assertEquals("-1.50", result.value?.toPlainString())
        fun fields() = Json.parseToJsonElement(fake.calls.last().body!!).jsonObject.getValue("valuation").jsonObject
        assertFalse(fields().getValue("amount").jsonPrimitive.isString)
        fake.reply(response(body))
        client.saveValue(account, date, "-1.50".toBigDecimal(), "", id(9))
        assertFalse("account_id" in fields())
        assertEquals("", fields().getValue("notes").jsonPrimitive.content)
        fails(Problem.InvalidInput) { client.saveValue(account, date, "0.001".toBigDecimal(), "") }
        fake.reply(response(collection("valuations", body.replace("-1.50", "USD (1.50)"))))
        val formatted = client.valuations(account.id).single()
        assertNull(formatted.value)
        assertEquals("USD (1.50)", formatted.display)
    }

    private fun holding(number: Int, days: Long, ref: String = reference): String =
        """{"id":"${id(number)}","date":"${date.minusDays(days)}","price":"USD 1,200.00","amount":"USD 9,000.00",
        "currency":"USD","account":$ref,"security":$security,"qty":"7.5000001"}"""

    @Test fun holdingsKeepLatestDayPerAccountAndNeverParseFormattedPrices() = runTest {
        val fake = Fake()
        val api = fake.signedIn().investments
        val other = reference.replace(id(11), id(12))
        fake.reply(response(collection("holdings", holding(20, 4), holding(21, 1), holding(22, 1), holding(23, 7, other))))
        val result = api.holdings(date)
        assertEquals(setOf(id(21), id(22), id(23)), result.map { it.id }.toSet())
        assertEquals("USD 1,200.00", result.first().price)
        assertEquals("7.5000001", result.first().quantity.toPlainString())
        fake.reply(response(collection("holdings", holding(23, 7, other))))
        fails(Problem.Malformed) { api.holdings(date, account.id) }
    }

    @Test fun onlyUseLatestSecurityCurrencyAndValidateSecurityIdentity() = runTest {
        val fake = Fake()
        val api = fake.signedIn().investments
        fun quote(n: Int, days: Long, currency: String) = """{"id":"${id(n)}","date":"${date.minusDays(days)}",
            "currency":"$currency","security":$security,"provisional":false,"price_amount":"127.8345"}"""
        fake.reply(response(collection("security_prices", quote(1, 3, "USD"), quote(2, 0, "CAD"), quote(3, 1, "CAD"))))
        val prices = api.prices(id(40), date)
        assertEquals(listOf("CAD", "CAD"), prices.map { it.value.currency })
        assertEquals("127.8345", prices.last().value.amount.toPlainString())
        assertEquals(date.minusDays(90).toString(), fake.calls.last().url.queryParameter("start_date"))
        fake.reply(response(collection("security_prices", quote(4, 1, "USD"))))
        fails(Problem.Malformed) { api.prices(id(99), date) }
    }

    @Test fun buyAndSellAreTheOnlyTradeSidesAndNotesDoNotRecomputePrices() = runTest {
        val fake = Fake()
        val api = fake.signedIn().investments
        val terms = Terms(Side.Sell, "1.234".toBigDecimal(), "10.15".toBigDecimal())
        val row = """{"id":"${id(57)}","date":"$date","name":"Sale","currency":"USD","qty":"-1.234",
            "price":"10.15 USD","amount":"USD 12.53","security":$security,"account":$reference}"""
        fails(Problem.InvalidInput) { api.create(account.id, date, terms, "ABC", id(40)) }
        fails(Problem.InvalidInput) { api.create(account.id, date, terms.copy(price = 0.toBigDecimal()), "ABC") }
        fake.reply(response(row, 201))
        assertEquals(id(57), api.create(account.id, date, terms, "ABC"))
        fun fields() = Json.parseToJsonElement(fake.calls.last().body!!).jsonObject.getValue("trade").jsonObject
        assertEquals("sell", fields().getValue("type").jsonPrimitive.content)
        assertEquals(JsonPrimitive(terms.quantity), fields().getValue("qty"))
        fake.reply(response(row))
        val trade = api.edit(id(57), date, "Reviewed", null)
        assertEquals(Side.Sell, trade.side)
        assertEquals(setOf("date", "notes"), fields().keys)
        fake.reply(response("{}"))
        api.delete(id(57))
        assertEquals(Method.DELETE, fake.calls.last().method)
    }
}
