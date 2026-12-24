package am.sure.core.api

import am.sure.core.domain.*
import am.sure.core.session.Authorized
import am.sure.core.session.Read
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.time.LocalDate

data class TransactionEdit(
    val name: String, val date: LocalDate, val amount: Money, val nature: Nature, val notes: String,
    val categoryId: String?, val merchantId: String? = null, val tagIds: Set<String>? = null,
)

class Transactions internal constructor(private val auth: Authorized) {
    private val catalogLock = Mutex()
    private var catalog: List<Label>? = null

    suspend fun count(): Int {
        val query = listOf("page" to "1", "per_page" to "1")
        val result = decode<TransactionPage>(auth.request("transactions", query = query))
        result.pagination.check(1, result.transactions.size, null)
        result.transactions.forEach { it.record() }
        return result.pagination.total_count
    }

    /** Display-only fallback. Bill matching and other calculations always request exact history. */
    suspend fun window(filter: History): Read<List<Transaction>> {
        val start = filter.start ?: throw Failure(Problem.InvalidInput)
        val end = filter.end ?: throw Failure(Problem.InvalidInput)
        val span = end.toEpochDay() - start.toEpochDay()
        validInput(span in listOf(6L, 30L) && filter.accounts.size <= 1 &&
            filter == History(start, end, filter.accounts))
        val reference = "transactions/latest/$span/" + (filter.accounts.singleOrNull()?.uuid() ?: "all")
        val result = try {
            history(filter, reference to end.toString())
        } catch (error: Failure) {
            if (!error.problem.permitsOfflineRead) throw error
            val last = auth.downloads.preview<String>(reference)?.value?.date() ?: throw error
            if (last >= end) throw error
            val prior = filter.copy(start = last.minusDays(span), end = last)
            val preview = auth.downloads.preview<List<Transaction>>(key(prior)) ?: throw error
            preview.copy(fallback = error.problem, coverage = prior)
        }
        val coverage = result.coverage ?: filter
        auth.downloads.registerWindow(reference, key(coverage), coverage)
        return result
    }

    private fun key(filter: History) =
        "transactions/" + auth.server.url("transactions", filter.query()).encodedQuery.orEmpty()

    suspend fun history(filter: History = History()): Read<List<Transaction>> = history(filter, null)

    private suspend fun history(filter: History, reference: Pair<String, String>?): Read<List<Transaction>> {
        val parameters = filter.query()
        return auth.downloads.read(key(filter), reference) {
            pages<TransactionDTO>(id = { it.id }) { page ->
                val result = decode<TransactionPage>(auth.request("transactions", query = pageQuery(page) + parameters))
                result.transactions to result.pagination
            }.map { it.record() }.onEach {
                requireData(filter.accounts.isEmpty() || it.account.id in filter.accounts)
                requireData(filter.start == null || it.date >= filter.start)
                requireData(filter.end == null || it.date <= filter.end)
            }.sortedWith(TransactionChange.newestFirst)
        }.copy(coverage = filter)
    }

    /** At most one catalog load per session at a time, including concurrent detail and list menus. */
    suspend fun categories(): List<Label> = catalogLock.withLock {
        auth.downloads.current()
        catalog ?: pages<LabelDTO>(id = { it.id }) { page ->
            val result = decode<CategoryPage>(auth.request("categories", query = pageQuery(page)))
            result.categories to result.pagination
        }.map { it.record() }.sortedBy { it.name.lowercase() }.also { catalog = it }
    }

    suspend fun forgetCategories() = catalogLock.withLock { catalog = null }

    suspend fun tags() = labels("tags")
    suspend fun merchants() = labels("merchants")
    private suspend fun labels(route: String): List<Label> {
        val list = decode<List<LabelDTO>>(auth.request(route)).map { it.record() }
        requireData(list.distinctBy { it.id }.size == list.size)
        return list
    }

    suspend fun addCategory(name: String): Label {
        validInput(name.isNotBlank())
        val payload = wire.encodeToString(CategoryBody(Named(name.trim())))
        val created = decode<LabelDTO>(auth.request("categories", Method.POST, body = payload, expected = setOf(201))).record()
        catalogLock.withLock {
            catalog = catalog?.let { existing ->
                (existing.filterNot { it.id == created.id } + created).sortedBy { it.name.lowercase() }
            }
        }
        return created
    }

    suspend fun saveTag(name: String, id: String? = null): Label {
        validInput(name.isNotBlank())
        val body = wire.encodeToString(TagBody(Named(name.trim())))
        val response = if (id == null) auth.request("tags", Method.POST, body = body, expected = setOf(201))
            else auth.request("tags/${id.uuid()}", Method.PATCH, body = body)
        val tag = decode<LabelDTO>(response).record()
        requireData(id == null || id.uuid() == tag.id)
        if (id != null) auth.downloads.changed(TransactionChange.Tag(tag.id, tag))
        return tag
    }

    suspend fun deleteTag(id: String) {
        auth.request("tags/${id.uuid()}", Method.DELETE, expected = setOf(200, 204))
        auth.downloads.changed(TransactionChange.Tag(id.uuid(), null))
    }

    suspend fun create(accountId: String, draft: TransactionEdit) = save(null, draft.fields(accountId.uuid()))
    suspend fun edit(id: String, draft: TransactionEdit) = save(id.uuid(), draft.fields(null))
    suspend fun move(id: String, categoryId: String?) =
        save(id.uuid(), Fields(category_id = categoryId?.uuid()?.let(::JsonPrimitive) ?: JsonNull))

    suspend fun assignMerchant(id: String, merchant: String) =
        save(id.uuid(), Fields(merchant_id = merchant.uuid()))

    suspend fun assignTags(id: String, tags: Set<String>) =
        save(id.uuid(), Fields(tag_ids = tags.map { it.uuid() }.sorted()))

    suspend fun delete(id: String) {
        auth.request("transactions/${id.uuid()}", Method.DELETE, expected = setOf(200, 204))
        auth.downloads.changed(TransactionChange.Deleted(id.uuid()))
        auth.downloads.invalidate("budget", "month", "accounts", "balance_sheet")
    }

    private suspend fun save(id: String?, fields: Fields): Transaction {
        val payload = wire.encodeToString(TransactionBody(fields))
        val result = if (id == null) auth.request("transactions", Method.POST, body = payload, expected = setOf(200, 201))
            else auth.request("transactions/$id", Method.PATCH, body = payload)
        val record = decode<TransactionDTO>(result).record()
        requireData((id == null || id == record.id) && (fields.account_id == null || fields.account_id == record.account.id))
        auth.downloads.changed(TransactionChange.Saved(record))
        auth.downloads.invalidate("budget", "month", "accounts", "balance_sheet")
        return record
    }

    suspend fun logo(merchant: Label): ByteArray? {
        val target = merchant.logo?.toHttpUrlOrNull() ?: return null
        val canonical = auth.server.url("api/v1/merchants/${merchant.id.uuid()}/logo")
        if (!auth.server.owns(target) || target.encodedPath != canonical.encodedPath) return null
        val answer = auth.artwork(target)
        return answer.bytes.takeIf { answer.status == 200 && answer.type.startsWith("image/", true) }
    }
}

private fun History.query(): Query = buildList {
    validInput(start == null || end == null || start <= end)
    if (accounts.size == 1) add("account_id" to accounts.single().uuid())
    else accounts.sorted().forEach { add("account_ids[]" to it.uuid()) }
    categories.sorted().forEach { add("category_ids[]" to it.uuid()) }
    tags.sorted().forEach { add("tag_ids[]" to it.uuid()) }
    merchants.sorted().forEach { add("merchant_ids[]" to it.uuid()) }
    start?.let { add("start_date" to it.toString()) }
    end?.let { add("end_date" to it.toString()) }
    nature?.let { add("type" to it.name.lowercase()) }
    if (search.isNotBlank()) add("search" to search.trim())
}

@Serializable internal class LabelDTO(
    val id: String, val name: String, val color: String? = null, val icon: String? = null,
    val logo_url: String? = null,
) {
    fun record(): Label {
        val logo = logo_url?.toHttpUrlOrNull()?.takeIf {
            it.isHttps && it.username.isEmpty() && it.password.isEmpty() && it.fragment == null
        }
        return Label(id.uuid(), name, color, icon, logo?.toString())
    }
}

@Serializable private class CategoryPage(val categories: List<LabelDTO>, val pagination: Page)
@Serializable private class TransactionPage(val transactions: List<TransactionDTO>, val pagination: Page)
@Serializable private class TransactionDTO(
    val id: String, val date: String, val amount: String, val amount_cents: Long? = null,
    val signed_amount_cents: Long? = null, val currency: String, val name: String, val notes: String? = null,
    val source: String? = null, val external_id: String? = null, val user_modified: Boolean? = null,
    val classification: String, val account: LabelDTO, val category: LabelDTO? = null,
    val merchant: LabelDTO? = null, val tags: List<LabelDTO>, val created_at: String, val updated_at: String,
) {
    fun record(): Transaction {
        val nature = when (classification.lowercase()) {
            "income" -> Nature.Income
            "expense" -> Nature.Expense
            else -> throw Failure(Problem.Malformed)
        }
        // The pinned serializer provides exact units beyond the formatted OpenAPI amount.
        val units = signed_amount_cents ?: amount_cents?.let { if (nature == Nature.Income) it else -it }
            ?: throw Failure(Problem.Malformed)
        requireData(if (nature == Nature.Income) units >= 0 else units <= 0)
        return Transaction(id.uuid(), name, date.date(), Money.minor(units, currency), nature, account.record(),
            category?.record(), merchant?.record(), tags.map { it.record() }, notes, source, external_id, user_modified,
            created_at.instant(), updated_at.instant())
    }
}

@Serializable private class TransactionBody(val transaction: Fields)
@Serializable private class Fields(
    val account_id: String? = null, val date: String? = null, val amount: JsonPrimitive? = null,
    val name: String? = null, val nature: String? = null, val notes: String? = null,
    val category_id: JsonElement? = null, val merchant_id: String? = null, val tag_ids: List<String>? = null,
)

private fun TransactionEdit.fields(account: String?): Fields {
    validInput(name.isNotBlank() && amount.amount.signum() > 0)
    val category = categoryId?.let { JsonPrimitive(it.uuid()) } ?: if (account == null) JsonNull else null
    return Fields(account, date.toString(), JsonPrimitive(amount.amount), name.trim(), nature.name.lowercase(),
        notes.takeIf { account == null || it.isNotEmpty() }, category, merchantId?.uuid(), tagIds?.map { it.uuid() }?.sorted())
}

@Serializable private class Named(val name: String)
@Serializable private class CategoryBody(val category: Named)
@Serializable private class TagBody(val tag: Named)
