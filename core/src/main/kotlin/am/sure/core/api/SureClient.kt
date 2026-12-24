package am.sure.core.api

import am.sure.core.domain.*
import am.sure.core.session.Authorized
import am.sure.core.session.Read
import kotlinx.serialization.Serializable
import java.util.concurrent.atomic.AtomicReference

/** Every service is permanently bound to one verified identity. */
class SureClient internal constructor(internal val auth: Authorized, verified: List<Account>? = null) {
    val server: Server get() = auth.server
    val connectionId get() = auth.downloads.sessionId
    fun isCurrent() = auth.downloads.isCurrent()
    val usesApiKey get() = auth.usesApiKey
    private val initial = AtomicReference(verified)
    val preferences = am.sure.core.session.SessionPreferences(auth.downloads)
    val transactions = Transactions(auth)
    val chats = Chats(auth)
    val bills = Bills(auth)
    val investments = Investments(auth)
    val imports = Imports(auth)
    val exports = Exports(auth)

    suspend fun accounts(): Read<List<Account>> = auth.downloads.read("accounts") {
        initial.getAndSet(null) ?: loadAccounts { auth.request("accounts", query = it) }
    }

    /** For Home while a live read is underway. This is never a credential check. */
    suspend fun downloadedBalance(): Read<BalanceSheet>? = auth.downloads.preview("balance_sheet")

    suspend fun balanceSheet(): Read<BalanceSheet> = auth.downloads.read("balance_sheet") {
        decode<SheetDTO>(auth.request("balance_sheet")).record()
    }

    suspend fun banks(): List<Bank> {
        val data = decode<Banks>(auth.request("provider_connections")).data
        requireData(data.map { it.id.uuid() }.distinct().size == data.size)
        return data.filterNot { it.scheduled_for_deletion == true }.map { it.record() }
    }

    suspend fun insights(): Read<List<Insight>> = auth.downloads.read("insights") {
        val list = decode<Insights>(auth.request("insights")).insights.map { it.record() }
        requireData(list.map { it.id }.distinct().size == list.size)
        list
    }

    suspend fun acknowledge(id: String) {
        auth.request("insights/${id.uuid()}/acknowledge", Method.PATCH, expected = setOf(204))
        auth.downloads.revise<List<Insight>>("insights") { list -> list.filterNot { it.id == id } }
    }

    suspend fun budget(): Read<Budget?> = auth.downloads.read("budget/categories-v2") { auth.budget() }

    suspend fun enableAi(): Boolean =
        decode<AiResponse>(auth.request("auth/enable_ai", Method.PATCH)).user.ai_enabled

    suspend fun deleteAccount() {
        validInput(!server.isDemo)
        decode<Deletion>(auth.request("users/me", Method.DELETE))
    }
}

@Serializable private class AiResponse(val user: AiUser)
@Serializable private class AiUser(val ai_enabled: Boolean)
@Serializable private class Deletion(val message: String)
@Serializable private class Insights(val insights: List<InsightDTO>)
@Serializable
private class InsightDTO(
    val id: String, val type: String, val title: String, val body: String, val priority: String,
    val status: String, val generated_at: String? = null,
) {
    fun record(): Insight {
        requireData(priority in listOf("low", "medium", "high") && status in listOf("active", "read"))
        return Insight(id.uuid(), title, body, priority, status, generated_at?.instant(), type)
    }
}

@Serializable
private class SheetDTO(val currency: String, val net_worth: Total, val assets: Total, val liabilities: Total) {
    fun record(): BalanceSheet {
        fun Total.money(): Money {
            requireData(this.currency == this@SheetDTO.currency)
            return Money(exactDecimal(amount), currency)
        }
        return BalanceSheet(net_worth.money(), assets.money(), liabilities.money())
    }
}
@Serializable private class Total(val amount: String, val currency: String)
