package am.sure.core.api

import am.sure.core.domain.Account
import am.sure.core.domain.Money
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.time.LocalDate

data class BalancePoint(val date: LocalDate, val amount: Money)
data class Valuation(
    val id: String, val date: LocalDate, val display: String, val value: BigDecimal?,
    val currency: String, val kind: String, val notes: String?,
)

suspend fun SureClient.balances(account: Account, start: LocalDate, end: LocalDate): List<BalancePoint> {
    validInput(start <= end)
    val query = listOf("account_id" to account.id.uuid(), "currency" to account.balance.currency,
        "start_date" to start.toString(), "end_date" to end.toString())
    return pages<BalanceDTO>(id = { it.id }) {
        val result = decode<BalanceList>(auth.request("balances", query = query + pageQuery(it)))
        result.balances to result.pagination
    }.map {
        val date = it.date.date()
        requireData(it.account.id.uuid() == account.id && it.currency == account.balance.currency && date in start..end)
        BalancePoint(date, Money.minor(it.balance_cents, it.currency))
    }.sortedBy { it.date }
}

suspend fun SureClient.valuations(accountId: String): List<Valuation> =
    pages<ValueDTO>(id = { it.id }) {
        val query = pageQuery(it) + ("account_id" to accountId.uuid())
        val result = decode<ValueList>(auth.request("valuations", query = query))
        result.valuations to result.pagination
    }.map { it.record(accountId) }.sortedByDescending { it.date }

suspend fun SureClient.saveValue(
    account: Account, date: LocalDate, value: BigDecimal, notes: String, id: String? = null,
): Valuation {
    val accountId = account.id
    Money.recorded(value, account.balance.currency)
    val fields = ValueFields(if (id == null) accountId.uuid() else null, date.toString(), JsonPrimitive(value),
        notes.trim().takeIf { it.isNotEmpty() || id != null })
    val payload = wire.encodeToString(ValueBody(fields))
    val response = if (id == null) auth.request("valuations", Method.POST, body = payload, expected = setOf(200, 201))
        else auth.request("valuations/${id.uuid()}", Method.PATCH, body = payload)
    val result = decode<ValueDTO>(response).record(accountId)
    requireData((id == null || result.id == id) && result.currency == account.balance.currency)
    auth.downloads.invalidate("accounts", "balance_sheet")
    return result
}

@Serializable internal class Reference(val id: String)
@Serializable private class BalanceList(val balances: List<BalanceDTO>, val pagination: Page)
@Serializable private class BalanceDTO(
    val id: String, val date: String, val currency: String, val balance_cents: Long, val account: Reference,
)
@Serializable private class ValueList(val valuations: List<ValueDTO>, val pagination: Page)
@Serializable private class ValueDTO(
    val id: String, val date: String, val currency: String, val amount: String, val account: Reference,
    val kind: String, val notes: String? = null,
) {
    fun record(accountId: String): Valuation {
        requireData(account.id.uuid() == accountId && amount.isNotBlank())
        Money.minor(0, currency)
        val value = amount.toBigDecimalOrNull()?.takeIf { it.scale() in -64..64 && it.precision() <= 64 }
        return Valuation(id.uuid(), date.date(), amount, value, currency, kind, notes)
    }
}
@Serializable private class ValueBody(val valuation: ValueFields)
@Serializable private class ValueFields(val account_id: String? = null, val date: String, val amount: JsonPrimitive, val notes: String? = null)
