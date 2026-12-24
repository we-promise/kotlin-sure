@file:kotlinx.serialization.UseSerializers(DateCodec::class, TimeCodec::class)
package am.sure.core.domain

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

object DateCodec : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
}

object TimeCodec : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): Instant = Instant.parse(decoder.decodeString())
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
}

@Serializable
data class Account(
    val id: String, val name: String, val kind: String?, val institution: String?,
    val balance: Money, val liability: Boolean, val status: String,
) {
    val shownBalance get() = if (liability) balance.copy(amount = balance.amount.negate()) else balance
}

@Serializable
data class BalanceSheet(val netWorth: Money, val assets: Money, val liabilities: Money)

@Serializable
data class Label(val id: String, val name: String, val color: String? = null, val icon: String? = null, val logo: String? = null)

@Serializable
enum class Nature { Income, Expense }

@Serializable
data class Transaction(
    val id: String, val name: String, val date: LocalDate, val money: Money, val nature: Nature,
    val account: Label, val category: Label?, val merchant: Label?, val tags: List<Label>,
    val notes: String?, val source: String?, val externalId: String?, val userModified: Boolean?,
    val created: Instant, val updated: Instant,
)

data class History(
    val start: LocalDate? = null, val end: LocalDate? = null, val accounts: Set<String> = emptySet(),
    val categories: Set<String> = emptySet(), val tags: Set<String> = emptySet(),
    val merchants: Set<String> = emptySet(), val search: String = "", val nature: Nature? = null,
) {
    companion object {
        fun recent(clock: Clock): History = LocalDate.now(clock).let { History(it.minusDays(6), it) }
        fun account(id: String, clock: Clock): History = LocalDate.now(clock).let { History(it.minusDays(30), it, setOf(id)) }
    }
}

@Serializable
data class Budget(
    val id: String, val name: String, val from: LocalDate, val to: LocalDate,
    val currency: String, val categories: List<BudgetLine>,
)

/** Supplemental, live figures. A category budget remains complete without this separate response. */
data class BudgetOverview(
    val budgetId: String, val expected: Money?, val income: Money?, val limit: Money?,
    val spent: Money?, val available: Money?,
)

@Serializable
data class BudgetLine(val category: Label, val spent: Money, val limit: Money)

@Serializable
data class Insight(
    val id: String, val title: String, val body: String, val priority: String, val status: String,
    val date: Instant?, val type: String = "insight",
)

data class Bank(
    val id: String, val name: String, val linked: Int, val accountIds: Set<String>,
    val synced: Instant?, val status: Health,
) {
    enum class Health { Healthy, Reconnect, Syncing, Failed }
    companion object {
        fun lastSync(accountId: String, banks: List<Bank>) =
            banks.filter { accountId in it.accountIds }.mapNotNull { it.synced }.maxOrNull()
    }
}
