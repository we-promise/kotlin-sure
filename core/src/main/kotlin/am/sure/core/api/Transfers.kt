package am.sure.core.api

import am.sure.core.domain.Label
import am.sure.core.domain.Money
import kotlinx.serialization.Serializable
import java.time.LocalDate

data class Transfer(
    val id: String, val status: String, val date: LocalDate?, val amount: Money?, val kind: String?,
    val notes: String?, val inflow: TransferSide, val outflow: TransferSide,
)

data class TransferSide(val id: String, val account: Label, val date: LocalDate, val name: String, val money: Money)

suspend fun SureClient.transfers(rejected: Boolean = false): List<Transfer> {
    if (rejected) {
        return pages<Rejected>(id = { it.id }) {
            val page = decode<RejectedPage>(auth.request("rejected_transfers", query = pageQuery(it)))
            page.rejected_transfers to page.pagination
        }.map { Transfer(it.id.uuid(), "rejected", null, null, null, null,
            it.inflow_transaction.side(), it.outflow_transaction.side()) }
    }
    return pages<Matched>(id = { it.id }) {
        val page = decode<TransferPage>(auth.request("transfers", query = pageQuery(it)))
        page.transfers to page.pagination
    }.map {
        requireData(it.status in listOf("pending", "confirmed") && it.amount_cents >= 0)
        Transfer(it.id.uuid(), it.status, it.date.date(), Money.minor(it.amount_cents, it.currency),
            it.transfer_type.takeIf { name -> name == "liability_payment" || name == "loan_payment" },
            it.notes, it.inflow_transaction.side(), it.outflow_transaction.side())
    }
}

@Serializable private class TransferPage(val transfers: List<Matched>, val pagination: Page)
@Serializable private class RejectedPage(val rejected_transfers: List<Rejected>, val pagination: Page)
@Serializable private class Matched(
    val id: String, val status: String, val date: String, val currency: String, val amount_cents: Long,
    val transfer_type: String, val notes: String? = null, val inflow_transaction: Side, val outflow_transaction: Side,
)
@Serializable private class Rejected(val id: String, val inflow_transaction: Side, val outflow_transaction: Side)
@Serializable private class Side(
    val id: String, val entry_id: String, val account: LabelDTO, val date: String, val currency: String,
    val amount_cents: Long, val name: String, val kind: String,
) {
    fun side(): TransferSide {
        entry_id.uuid()
        return TransferSide(id.uuid(), account.record(), date.date(), name, Money.minor(amount_cents, currency))
    }
}
