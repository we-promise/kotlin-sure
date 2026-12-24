package am.sure.insights

import am.sure.core.api.*
import am.sure.core.session.PrivateStorage
import android.content.res.AssetManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

internal class TestStorage : PrivateStorage {
    val map = ConcurrentHashMap<String, ByteArray>()
    override fun read(key: String) = map[key]
    override fun replace(key: String, bytes: ByteArray?) {
        if (bytes == null) map.remove(key) else map[key] = bytes
    }
    override fun clearDownloads(groups: Set<String>, keeping: Set<String>) {
        map.keys.filter { it !in keeping && it.startsWith("cache/") && (groups.isEmpty() || it.split('/')[2] in groups) }.forEach(map::remove)
    }
}

/** All app traffic terminates here. The production OkHttp exchange is never constructed by this test host. */
internal class TestServer(private val assets: AssetManager) : Exchange {
    val requests = ConcurrentLinkedQueue<String>()
    val unmapped = ConcurrentLinkedQueue<String>()
    @Volatile var offline = false
    @Volatile var rejectKey = false
    @Volatile var mfa = false
    @Volatile var offerSso = false
    @Volatile var requireName = false
    @Volatile var allowAi = false
    @Volatile var allowDeletion = false
    @Volatile var sent = false
    @Volatile var savedName: String? = null
    @Volatile var transactionReply: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    @Volatile var tagName: String? = null
    @Volatile var changedMerchant = false
    @Volatile var clearedTags = false
    private val merchant = """{"id":"00000000-0000-4000-8000-000000000409","name":"Corner Market"}"""
    @Volatile var overviewFailed = false
    @Volatile var toAllocate = 130000
    @Volatile var rejected = false
    @Volatile var rejectAcknowledgment = false
    @Volatile var portfolio: PortfolioFixture? = null
    @Volatile var accountHistory: AccountHistoryFixture? = null
    @Volatile var files: FileFixture? = null
    @Volatile var readOnly: ReadOnlyFixture? = null
    @Volatile var importReply: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    @Volatile var monthlyBills = false
    @Volatile var paymentsUnavailable = false
    private val recurring = JSONArray().apply {
        fun add(number: Int, name: String, cents: Int, day: Int, state: String = "active") {
            put(JSONObject().put("id", "00000000-0000-4000-8000-000000000$number").put("name", name)
                .put("amount_cents", cents).put("currency", "USD").put("expected_day_of_month", day)
                .put("next_expected_date", "2024-03-$day").put("status", state).put("occurrence_count", 4)
                .put("account", JSONObject().put("id", "00000000-0000-4000-8000-000000000101")
                    .put("name", "Everyday Checking")))
        }
        add(751, "Market box", 5100, 15)
        add(752, "Gym", 2800, 24)
        add(753, "Salary", -250000, 13)
        add(754, "Streaming", 995, 19, "suggested")
    }

    private fun fixture(name: String) = assets.open("fixtures/$name.json").bufferedReader().use { it.readText() }
        .replace("2026-08-27", "2024-02-15").replace("2026-08-25", "2024-02-13").replace("2026-08-24", "2024-02-12")
        .replace("2026-08-31", "2024-02-29").replace("2026-08-01", "2024-02-01")
        .replace("August 2026", "February 2024")

    private fun flow(): String {
        val root = JSONObject(fixture("cash-flow-success")
            .replace("\"1000.0\"", "\"3800.00\"").replace("\"32.345\"", "\"1240.50\"")
            .replace("\"967.655\"", "\"2559.50\"").replace("\"96.7655\"", "\"67.355\""))
        val graph = root.getJSONObject("sankey")
        graph.getJSONArray("nodes").getJSONObject(3).put("percentage", "67.4")
        fun category(label: String, value: String, percent: String, color: String) {
            val nodes = graph.getJSONArray("nodes")
            graph.getJSONArray("links").put(JSONObject()
                .put("source", 2).put("target", nodes.length()).put("value", value).put("percentage", percent))
            nodes.put(JSONObject().put("id", "example_" + nodes.length()).put("name", label)
                .put("kind", "expense").put("value", value).put("percentage", percent).put("color", color))
        }
        category("Food", "645.25", "52.0", "#446BDD")
        category("Furniture", "403.00", "32.5", "#8451D9")
        category("Books", "192.25", "15.5", "#C65491")
        val comparison = root.getJSONObject("spending_comparison")
        val current = listOf("45", "80", "82", "125.50", "532.65", "546", "546", "650", "724", "734", "747", "984", "994", "1187", "1240.50")
        val baseline = listOf(54, 180, 183, 204, 298, 402, 756, 864, 864, 970, 1134, 1164, 1170, 1230, 1452)
        val previous = comparison.getJSONArray("previous")
        current.forEachIndexed { i, n -> comparison.getJSONArray("current").getJSONObject(i).put("amount", n) }
        repeat(previous.length()) { i ->
            previous.getJSONObject(i).put("amount", (baseline.getOrNull(i) ?: (1452 + (i - 14) * 92)).toString())
        }
        comparison.put("comparison_total", "1452").put("delta", "-211.50")
        return root.toString()
    }

    private fun json(raw: String, status: Int = 200) = Answer(status, raw.encodeToByteArray())
    private fun empty(key: String, meta: String = "pagination") =
        json("""{"$key":[],"$meta":{"page":1,"per_page":100,"total_count":0,"total_pages":0}}""")

    override suspend fun execute(spec: CallSpec): Answer {
        val path = spec.url.encodedPath.substringAfter("/api/v1/")
        val page = spec.url.queryParameter("page") ?: "1"
        requests.add("${spec.method} $path")
        if (offline) throw Failure(Problem.Offline)
        portfolio?.respond(path, spec)?.let { return it }
        readOnly?.respond(path, spec)?.let { return it }
        accountHistory?.respond(path, spec)?.let { return it }
        if (path == "imports" && spec.method == Method.POST) importReply?.await()
        files?.blockFirstCheck(path)
        files?.respond(path, spec)?.let { return it }
        val accounts = spec.url.queryParameter("account_id")
        return when {
            path == "auth/sso_providers" && offerSso -> json("""{"providers":[{"name":"oidc","label":"Sample provider"}]}""")
            path == "auth/sso_providers" -> json("""{"providers":[]}""")
            path == "auth/signup" && requireName -> json(
                """{"errors":["Example9!","Invite-123","Enter your first name.","  ","Choose your surname."]}""", 422)
            path in setOf("auth/signup", "auth/sso_link", "auth/sso_create_account") && spec.method == Method.POST ->
                json("""{"access_token":"test-session"}""", 201)
            path == "auth/enable_ai" && spec.method == Method.PATCH -> json("""{"user":{"ai_enabled":$allowAi}}""")
            path == "users/me" && spec.method == Method.DELETE ->
                if (allowDeletion) json("""{"message":"Deleted"}""") else json(fixture("error-validation"), 422)
            path == "auth/login" -> if (mfa && "otp_code" !in spec.body.orEmpty()) json("""{"mfa_required":true}""", 401)
                else json("""{"access_token":"test-session"}""")
            path == "accounts" && rejectKey && spec.authorization?.first == "X-Api-Key" -> json("{}", 401)
            path == "accounts" -> json(fixture("accounts-page-$page"))
            path == "balance_sheet" -> json(fixture("balance-sheet-success").replace("0.98765432109e9", "48210.37")
                .replace("0.10000000001e10", "62500").replace("0.1234567901e8", "14289.63"))
            path == "transactions" && spec.url.queryParameter("per_page") == "1" -> {
                val data = JSONObject(fixture("transactions-page-1"))
                data.getJSONArray("transactions").remove(1)
                data.getJSONObject("pagination").put("per_page", 1).put("total_pages", 3)
                json(data.toString())
            }
            path == "transactions" && paymentsUnavailable -> json("{}", 503)
            path == "transactions" -> {
                val data = JSONObject(fixture("transactions-page-$page"))
                if (page == "1") savedName?.let { data.getJSONArray("transactions").getJSONObject(0).put("name", it) }
                if (accounts != null) {
                    val list = data.getJSONArray("transactions")
                    val match = JSONArray()
                    repeat(list.length()) { index ->
                        val row = list.getJSONObject(index)
                        if (row.getJSONObject("account").getString("id") == accounts) match.put(row)
                    }
                    data.put("transactions", match)
                    data.getJSONObject("pagination").put("total_pages", 1).put("total_count", match.length())
                }
                json(data.toString())
            }
            path.startsWith("transactions/") && spec.method == Method.PATCH -> {
                transactionReply?.await()
                if (rejected) json(fixture("error-validation"), 422) else {
                    val row = JSONObject(fixture("transactions-page-1")).getJSONArray("transactions").getJSONObject(0)
                    val fields = JSONObject(spec.body!!).getJSONObject("transaction")
                    savedName = fields.optString("name", savedName ?: "Neighborhood Market")
                    if (fields.has("merchant_id")) changedMerchant = true
                    if (fields.has("tag_ids")) clearedTags = fields.getJSONArray("tag_ids").length() == 0
                    if (changedMerchant) row.put("merchant", JSONObject(merchant))
                    if (clearedTags) row.put("tags", JSONArray())
                    json(row.put("name", savedName).toString())
                }
            }
            path.startsWith("merchants/") && path.endsWith("/logo") -> json("{}", 404)
            path == "categories" -> empty("categories")
            path.startsWith("tags/") && spec.method == Method.PATCH -> {
                val name = JSONObject(spec.body!!).getJSONObject("tag").getString("name")
                tagName = name
                json(JSONObject().put("id", path.substringAfter('/')).put("name", name).toString())
            }
            path.startsWith("tags/") && spec.method == Method.DELETE -> {
                tagName = null
                json("", 204)
            }
            path == "recurring_transactions" && monthlyBills -> json(
                """{"recurring_transactions":$recurring,"pagination":{"page":1,"per_page":100,"total_count":4,"total_pages":1}}""")
            path.startsWith("recurring_transactions/") && spec.method == Method.PATCH -> {
                val item = (0 until recurring.length()).map(recurring::getJSONObject)
                    .single { it.getString("id") == path.substringAfter('/') }
                val fields = JSONObject(spec.body!!).getJSONObject("recurring_transaction")
                if (rejected) json(fixture("error-validation"), 422) else {
                    fields.keys().forEach { key -> item.put(key, fields.get(key)) }
                    json(item.toString())
                }
            }
            path == "tags" -> json(tagName?.let {
                JSONArray().put(JSONObject().put("id", "00000000-0000-4000-8000-000000000501")
                    .put("name", it)).toString()
            } ?: "[]")
            path == "merchants" -> json("[$merchant]")
            path == "provider_connections" -> json(fixture("provider-connections-success"))
            path == "cash_flow" -> json(flow())
            path == "budgets" -> json(fixture("budgets-page-$page"))
            path.startsWith("budgets/") && overviewFailed -> json("{}", 503)
            path.startsWith("budgets/") -> json("""{"id":"${path.substringAfter('/')}","currency":"USD","budgeted_spending_cents":120000,"actual_spending_cents":92460,"expected_income_cents":240000,"actual_income_cents":250000,"available_to_allocate_cents":$toAllocate}""")
            path == "budget_categories" -> json(fixture("budget-categories-page-$page"))
            path.startsWith("budget_categories/") -> json(fixture(if (path.endsWith("611")) "budget-category-groceries-detail" else "budget-category-housing-detail"))
            path == "insights" -> json(fixture("insights-success"))
            path.startsWith("insights/") -> if (rejectAcknowledgment) json(fixture("error-validation"), 422) else json("", 204)
            path == "chats" && spec.method == Method.POST -> json(fixture("chat-empty"), 201)
            path == "chats" -> json(fixture("chats-page-$page"))
            path.endsWith("/messages") -> { sent = true; json(fixture("chat-message-submission"), 201) }
            path.startsWith("chats/") -> json(fixture(if (sent) "chat-with-reply" else "chat-empty"))
            path in setOf("transfers", "rejected_transfers", "valuations", "balances", "trades", "holdings", "recurring_transactions") -> empty(path)
            path == "family_exports" || path == "syncs" -> empty("data", "meta")
            path == "syncs/latest" -> json("""{"data":null}""")
            path in setOf("imports", "rules", "rule_runs") -> json("""{"data":[],"meta":{"current_page":1,"per_page":100,"total_count":0,"total_pages":0}}""")
            else -> { unmapped.add(path); json("{}", 404) }
        }
    }
}
