package am.sure.insights

import am.sure.core.api.Answer
import am.sure.core.api.CallSpec
import am.sure.core.api.Method
import org.json.JSONObject
import java.util.concurrent.ConcurrentLinkedQueue

internal class AccountHistoryFixture {
    private fun id(n: Int) = "00000000-0000-4000-8000-000000000$n"
    private val account = """{"id":"${id(101)}"}"""
    private val records = mutableListOf(JSONObject("""{"id":"${id(871)}","account":$account,"currency":"USD",
        "kind":"reconciliation","amount":"USD 1,205.10","date":"2024-02-11","notes":"Opening record"}"""))
    private fun response(value: String, status: Int = 200) = Answer(status, value.encodeToByteArray())
    private fun page(key: String, rows: List<String>) = response(
        """{"$key":[${rows.joinToString()}],"pagination":{"page":1,"per_page":100,"total_count":${rows.size},"total_pages":1}}""")

    val starts = ConcurrentLinkedQueue<String>()
    @Volatile var lastAmount: String? = null
    @Volatile var failRead = false
    @Synchronized
    fun respond(path: String, spec: CallSpec): Answer? {
        if (path == "balances") {
            check(spec.url.queryParameter("account_id") == id(101))
            val from = spec.url.queryParameter("start_date")!!
            starts.add(from)
            fun balance(n: Int, value: Long, day: String) =
                """{"id":"${id(n)}","account":$account,"date":"$day","currency":"USD","balance_cents":$value}"""
            return page(path, listOf(balance(880, 84500, from), balance(881, 113000, "2024-02-03"),
                balance(882, 109200, "2024-02-11"), balance(883, 132500, "2024-02-15")))
        }
        if (path == "valuations" && spec.method == Method.GET) {
            check(spec.url.queryParameter("account_id") == id(101))
            return if (failRead) response("{}", 503) else page(path, records.map { it.toString() })
        }
        if ((path == "valuations" && spec.method == Method.POST) ||
            (path == "valuations/${id(871)}" && spec.method == Method.PATCH)) {
            val input = JSONObject(spec.body!!).getJSONObject("valuation")
            val adding = spec.method == Method.POST
            check(if (adding) input.getString("account_id") == id(101) else !input.has("account_id"))
            val saved = if (adding) JSONObject(records.first().toString()).put("id", id(872)).also(records::add)
                else records.first()
            lastAmount = input.getString("amount")
            val row = saved.put("amount", lastAmount).put("date", input.getString("date"))
                .put("notes", input.optString("notes"))
            return response(row.toString(), if (adding) 201 else 200)
        }
        return null
    }
}
