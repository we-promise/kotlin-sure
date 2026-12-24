package am.sure.core.api

import am.sure.core.domain.Account
import am.sure.core.domain.Bank
import am.sure.core.domain.Money
import kotlinx.serialization.Serializable

internal suspend fun loadAccounts(request: suspend (Query) -> String): List<Account> =
    pages<AccountDTO>(id = { it.id }) { page ->
        val data = decode<Accounts>(request(pageQuery(page)))
        data.accounts to data.pagination
    }.map { it.record() }

@Serializable private class Accounts(val accounts: List<AccountDTO>, val pagination: Page)

@Serializable
private class AccountDTO(
    val id: String, val name: String, val balance_cents: Long, val currency: String,
    val classification: String, val account_type: String?, val status: String,
    val institution_name: String? = null, val created_at: String, val updated_at: String,
) {
    fun record(): Account {
        requireData(status in setOf("active", "draft", "disabled", "pending_deletion"))
        requireData(classification == "asset" || classification == "liability")
        created_at.instant()
        updated_at.instant()
        return Account(id.uuid(), name, account_type, institution_name, Money.minor(balance_cents, currency),
            classification == "liability", status)
    }
}

@Serializable internal class Banks(val data: List<BankDTO>)
@Serializable
internal class BankDTO(
    val id: String, val name: String, val provider: String, val requires_update: Boolean? = null,
    val scheduled_for_deletion: Boolean? = null, val pending_account_setup: Boolean? = null,
    val institution: Institution, val accounts: Linked, val sync: Sync,
) {
    @Serializable class Institution(val name: String? = null)
    @Serializable class Linked(val total_count: Int, val linked_count: Int, val linked_account_ids: List<String>? = null)
    @Serializable class Sync(val syncing: Boolean, val last_synced_at: String? = null, val latest: Latest? = null)
    @Serializable class Latest(val status: String)
    fun record(): Bank {
        // The baseline predates linked_account_ids. An omitted ID list never permits a name match.
        val ids = accounts.linked_account_ids.orEmpty().map { it.uuid() }
        requireData(accounts.total_count >= 0 && accounts.linked_count >= 0 && ids.distinct().size == ids.size)
        val health = when {
            requires_update == true -> Bank.Health.Reconnect
            sync.syncing -> Bank.Health.Syncing
            sync.latest?.status in listOf("failed", "stale") -> Bank.Health.Failed
            else -> Bank.Health.Healthy
        }
        return Bank(id.uuid(), institution.name?.trim()?.ifBlank { null } ?: name, accounts.linked_count,
            if (pending_account_setup == true) emptySet() else ids.toSet(), sync.last_synced_at?.instant(), health)
    }
}
