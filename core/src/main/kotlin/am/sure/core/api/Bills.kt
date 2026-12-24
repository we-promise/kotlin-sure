package am.sure.core.api

import am.sure.core.domain.*
import am.sure.core.session.Authorized
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.LocalDate
import kotlin.math.abs

private const val route = "recurring_transactions"

class Bills internal constructor(private val auth: Authorized) {
    suspend fun list() = pages<BillDTO>(id = { it.id }) {
        val data = decode<BillsPage>(auth.request(route, query = pageQuery(it)))
        data.recurring_transactions to data.pagination
    }.map { it.record() }

    suspend fun create(name: String, account: Account, amount: Money, day: Int, autopay: Boolean, today: LocalDate): Bill {
        validInput(name.isNotBlank() && day in 1..31 && amount.amount.signum() > 0 && amount.currency == account.balance.currency)
        val (last, next) = BillSchedule.cycle(day, today)
        val fields = BillFields(account_id = account.id.uuid(), name = name.trim(), amount = JsonPrimitive(amount.amount),
            currency = amount.currency, expected_day_of_month = day, last_occurrence_date = last.toString(),
            next_expected_date = next.toString(), status = "active", manual = true, autopay = autopay)
        val response = auth.request(route, Method.POST, body = wire.encodeToString(BillBody(fields)), expected = setOf(201))
        return decode<BillDTO>(response).record()
    }

    suspend fun track(bill: Bill, active: Boolean) =
        patch(bill, BillFields(status = if (active) "active" else "inactive"))

    suspend fun edit(bill: Bill, day: Int, next: LocalDate, autopay: Boolean, link: String, notes: String): Bill {
        validInput(day in 1..31 && (link.isBlank() || safeLink(link) != null))
        val changes = BillFields(
            expected_day_of_month = day.takeIf { it != bill.day },
            next_expected_date = next.takeIf { it != bill.next }?.toString(),
            autopay = autopay.takeIf { it != bill.autopay },
            payment_url = link.trim().takeIf { it != bill.link.orEmpty() },
            notes = notes.trim().takeIf { it != bill.notes.orEmpty() }?.let { if (it.isEmpty()) JsonNull else JsonPrimitive(it) },
        )
        if (changes == BillFields()) return bill
        return patch(bill, changes)
    }

    private suspend fun patch(bill: Bill, fields: BillFields): Bill {
        val payload = wire.encodeToString(BillBody(fields))
        val saved = decode<BillDTO>(auth.request("$route/${bill.id.uuid()}", Method.PATCH, body = payload)).record()
        requireData(saved.id == bill.id)
        return saved
    }

    suspend fun delete(id: String) {
        auth.request("$route/${id.uuid()}", Method.DELETE)
    }
}

private fun safeLink(raw: String): String? {
    val value = raw.trim()
    if (value.isBlank() || value.any { it.isISOControl() || it.isWhitespace() || it == '\\' }) return null
    val address = if ("://" in value) value else "https://$value"
    return address.toHttpUrlOrNull()?.takeIf { it.username.isBlank() && it.password.isBlank() }?.toString()
}

@Serializable private class BillBody(val recurring_transaction: BillFields)
@Serializable private data class BillFields(
    val account_id: String? = null, val name: String? = null, val amount: JsonPrimitive? = null,
    val currency: String? = null, val expected_day_of_month: Int? = null, val last_occurrence_date: String? = null,
    val next_expected_date: String? = null, val status: String? = null, val manual: Boolean? = null,
    val autopay: Boolean? = null, val payment_url: String? = null, val notes: JsonElement? = null,
)
@Serializable private class BillsPage(val recurring_transactions: List<BillDTO>, val pagination: Page)
@Serializable private class Repeat(val frequency: String? = null, val interval: Int? = null)
@Serializable private class BillDTO(
    val id: String, val amount_cents: Long, val currency: String, val expected_day_of_month: Int,
    val next_expected_date: String, val status: String, val occurrence_count: Int, val name: String? = null,
    val payment_url: String? = null, val autopay: Boolean? = null, val notes: String? = null,
    val bill_type: String? = null, val recurrence_rules: List<Repeat>? = null, val expected_amount_min_cents: Long? = null,
    val expected_amount_max_cents: Long? = null, val account: LabelDTO? = null, val merchant: LabelDTO? = null,
) {
    fun record(): Bill {
        requireData(expected_day_of_month in 1..31 && occurrence_count >= 0)
        val state = Bill.Status.entries.singleOrNull { it.name.lowercase() == status } ?: throw Failure(Problem.Malformed)
        val usual = Money.minor(abs(amount_cents), currency)
        val amounts = listOf(usual.amount) + listOfNotNull(expected_amount_min_cents, expected_amount_max_cents)
            .map { Money.minor(abs(it), currency).amount }
        val rule = recurrence_rules?.singleOrNull()
        val monthly = recurrence_rules.isNullOrEmpty() || (rule?.frequency == "monthly" && (rule.interval ?: 1) == 1)
        return Bill(id.uuid(), name?.ifBlank { null } ?: merchant?.name.orEmpty(), usual, amounts.min(), amounts.max(),
            account?.record(), state, bill_type, bill_type == "income" || amount_cents < 0, monthly, expected_day_of_month,
            next_expected_date.date(), autopay ?: false, payment_url?.let(::safeLink), notes, occurrence_count)
    }
}
