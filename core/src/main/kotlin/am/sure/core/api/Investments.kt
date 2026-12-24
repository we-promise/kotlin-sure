package am.sure.core.api

import am.sure.core.domain.*
import am.sure.core.session.Authorized
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate

class Investments internal constructor(private val auth: Authorized) {
    private fun scope(account: String?, start: LocalDate) = listOfNotNull(
        "start_date" to start.toString(), account?.let { "account_id" to it.uuid() }
    )

    suspend fun holdings(today: LocalDate, account: String? = null): List<Holding> {
        val filter = scope(account, today.minusDays(31))
        val rows = pages<HoldingDTO>(id = { it.id }) {
            val data = decode<HoldingPage>(auth.request("holdings", query = filter + pageQuery(it)))
            data.holdings to data.pagination
        }.map {
            requireData(account == null || it.account.id.uuid() == account)
            Money.minor(0, it.currency)
            Holding(it.id.uuid(), it.account.record(), it.security.record(), it.date.date(), exactDecimal(it.qty),
                it.price, it.amount, it.currency, it.avg_cost)
        }
        val latest = rows.groupBy { it.account.id }.mapValues { (_, records) -> records.maxOf { it.date } }
        return rows.filter { latest[it.account.id] == it.date }.sortedBy { it.security.ticker }
    }

    suspend fun trades(today: LocalDate, account: String? = null): List<Trade> {
        val filter = scope(account, today.minusDays(365))
        return pages<TradeDTO>(id = { it.id }) {
            val data = decode<TradePage>(auth.request("trades", query = filter + pageQuery(it)))
            data.trades to data.pagination
        }.map {
            requireData(account == null || it.account.id.uuid() == account)
            it.record()
        }.sortedWith(compareByDescending<Trade> { it.date }.thenByDescending { it.id })
    }

    suspend fun securities(): List<Security> = pages<SecurityDTO>(id = { it.id }) {
        val data = decode<SecurityPage>(auth.request("securities", query = pageQuery(it)))
        data.securities to data.pagination
    }.map { it.record() }.sortedBy { it.ticker }

    suspend fun security(id: String): Security {
        val data = decode<SecurityDTO>(auth.request("securities/${id.uuid()}")).record()
        requireData(data.id == id)
        return data
    }

    suspend fun prices(id: String, today: LocalDate): List<Price> {
        val scope = listOf("security_id" to id.uuid(), "start_date" to today.minusDays(90).toString())
        val rows = pages<PriceDTO>(id = { it.id }) {
            val data = decode<PricePage>(auth.request("security_prices", query = scope + pageQuery(it)))
            data.security_prices to data.pagination
        }.map {
            requireData(it.security.id.uuid() == id)
            Price(it.date.date(), Money(exactDecimal(it.price_amount), it.currency), it.provisional)
        }.sortedBy { it.date }
        val currency = rows.lastOrNull()?.value?.currency
        return rows.filter { it.value.currency == currency }
    }

    suspend fun create(accountId: String, date: LocalDate, terms: Terms, ticker: String? = null, securityId: String? = null): String {
        validInput(ticker.isNullOrBlank() != (securityId == null))
        val fields = fields(date, terms, account = accountId.uuid(), ticker = ticker?.trim()?.ifBlank { null },
            security = securityId?.uuid())
        val result = auth.request("trades", Method.POST, body = wire.encodeToString(TradeBody(fields)), expected = setOf(201))
        val id = decode<Reference>(result).id.uuid()
        invalidate()
        return id
    }

    suspend fun edit(id: String, date: LocalDate, notes: String, terms: Terms?): Trade {
        val payload = wire.encodeToString(TradeBody(fields(date, terms, notes = notes.trim())))
        val data = decode<TradeDTO>(auth.request("trades/${id.uuid()}", Method.PATCH, body = payload)).record()
        requireData(data.id == id)
        invalidate()
        return data
    }

    suspend fun delete(id: String) {
        auth.request("trades/${id.uuid()}", Method.DELETE)
        invalidate()
    }

    private suspend fun invalidate() = auth.downloads.invalidate("transactions", "accounts", "balance_sheet", "month")

    private fun fields(
        date: LocalDate, terms: Terms?, notes: String? = null, account: String? = null,
        ticker: String? = null, security: String? = null,
    ): TradeFields {
        if (terms != null) validInput(terms.quantity.signum() > 0 && terms.price.signum() > 0)
        return TradeFields(date.toString(), terms?.side?.name?.lowercase(), terms?.quantity?.let(::JsonPrimitive),
            terms?.price?.let(::JsonPrimitive), notes, account, security, ticker)
    }
}

@Serializable private class TradeBody(val trade: TradeFields)
@Serializable private class TradeFields(
    val date: String, val type: String? = null, val qty: JsonPrimitive? = null, val price: JsonPrimitive? = null,
    val notes: String? = null, val account_id: String? = null, val security_id: String? = null, val ticker: String? = null,
)
@Serializable private class HoldingPage(val holdings: List<HoldingDTO>, val pagination: Page)
@Serializable private class TradePage(val trades: List<TradeDTO>, val pagination: Page)
@Serializable private class PricePage(val security_prices: List<PriceDTO>, val pagination: Page)
@Serializable private class SecurityPage(val securities: List<SecurityDTO>, val pagination: Page)
@Serializable private class HoldingDTO(
    val id: String, val account: LabelDTO, val security: SecurityRef, val date: String, val qty: String,
    val price: String, val amount: String, val currency: String, val avg_cost: String? = null,
)
@Serializable private class SecurityRef(val id: String? = null, val ticker: String? = null, val name: String? = null) {
    fun record() = Security(id?.uuid() ?: throw Failure(Problem.Malformed), ticker ?: throw Failure(Problem.Malformed), name)
}
@Serializable private class TradeDTO(
    val id: String, val account: LabelDTO, val security: SecurityRef? = null, val date: String, val name: String,
    val qty: String, val price: String, val amount: String, val currency: String, val category: Category? = null,
    val investment_activity_label: String? = null, val notes: String? = null,
) {
    @Serializable class Category(val name: String? = null)
    fun record(): Trade {
        Money.minor(0, currency)
        val stock = security?.takeIf { it.id != null && it.ticker != null }?.record()
        return Trade(id.uuid(), account.record(), stock, date.date(), name, exactDecimal(qty), price, amount,
            currency, category?.name, investment_activity_label, notes)
    }
}
@Serializable private class PriceDTO(
    val id: String, val security: Reference, val date: String, val price_amount: String, val currency: String,
    val provisional: Boolean,
)
@Serializable private class SecurityDTO(
    val id: String, val ticker: String, val name: String? = null, val kind: String, val offline: Boolean,
    val country_code: String? = null, val exchange_name: String? = null, val exchange_acronym: String? = null,
    val website_url: String? = null, val first_provider_price_on: String? = null,
) {
    fun record(): Security {
        requireData(kind in listOf("cash", "standard"))
        return Security(id.uuid(), ticker, name, kind, exchange_name ?: exchange_acronym, country_code, offline,
            website_url, first_provider_price_on?.date())
    }
}
