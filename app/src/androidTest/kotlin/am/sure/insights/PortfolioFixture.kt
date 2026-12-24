package am.sure.insights

import am.sure.core.api.Answer
import am.sure.core.api.CallSpec
import am.sure.core.api.Method
import org.json.JSONObject
import java.util.concurrent.ConcurrentLinkedQueue

/** Prices in a holding or trade are intentionally opaque. Only the price series is numeric. */
internal class PortfolioFixture {
    private fun id(n: Int) = "00000000-0000-4000-8000-000000000$n"
    private val account = """{"id":"${id(103)}","name":"Long-Term Investments"}"""
    private val security = """{"id":"${id(800)}","name":"Example Fund","ticker":"EXM","kind":"standard",
        "country_code":"JP","exchange_name":"Example exchange","offline":false}"""
    private val holding = """{"id":"${id(801)}","account":$account,"security":$security,"date":"2024-02-14",
        "qty":"2.25","amount":"JPY 270,000","price":"JPY 120,000","avg_cost":"JPY 110,500","currency":"JPY"}"""
    private fun quote(n: Int, date: String, raw: String, currency: String = "JPY") =
        """{"id":"${id(n)}","date":"$date","security":$security,"price_amount":"$raw",
           "currency":"$currency","provisional":${n == 805}}"""

    private fun trade(n: Int, name: String) = JSONObject("""{"id":"${id(n)}","account":$account,"security":$security,
        "name":"$name","date":"2024-02-15","qty":"-1.25","price":"JPY 120,000",
        "amount":"JPY 150,000","currency":"JPY","investment_activity_label":"Sell"}""")
    private val trades = mutableListOf(trade(810, "Fund sale"))
    val accountFilters = ConcurrentLinkedQueue<String>()
    @Volatile var rejectChange = false
    @Volatile var rejectRead = false
    @Volatile var addedTicker: String? = null

    private fun answer(value: String, status: Int = 200) = Answer(status, value.encodeToByteArray())
    private fun page(key: String, vararg rows: String) = answer(
        """{"$key":[${rows.joinToString()}],"pagination":{"page":1,"per_page":100,
            "total_count":${rows.size},"total_pages":${if (rows.isEmpty()) 0 else 1}}}""")

    @Synchronized
    fun respond(path: String, spec: CallSpec): Answer? {
        if (path in setOf("holdings", "trades")) spec.url.queryParameter("account_id")?.let(accountFilters::add)
        return when {
            path == "holdings" -> page(path, holding,
                holding.replace(id(801), id(802)).replace("02-14", "02-12").replace("270,000", "234,000"))
            path == "securities" -> page(path, security)
            path == "securities/${id(800)}" -> answer(security)
            path == "security_prices" -> page(path, quote(803, "2024-01-20", "95.00", "USD"),
                quote(804, "2024-02-07", "117500.50"), quote(805, "2024-02-14", "120000"))
            path == "trades" && spec.method == Method.POST -> {
                val body = JSONObject(spec.body!!).getJSONObject("trade")
                check(body.getString("account_id") == id(103))
                check(body.getString("type") == "sell" && body.getString("qty").toBigDecimal().signum() > 0)
                addedTicker = body.getString("ticker")
                trades.add(trade(811, "New fund sale"))
                answer("""{"id":"${id(811)}"}""", 201)
            }
            path == "trades" && rejectRead -> answer("{}", 503)
            path == "trades" -> page(path, *trades.map { it.toString() }.toTypedArray())
            path == "trades/${id(810)}" && rejectChange -> answer("{}", 422)
            path == "trades/${id(810)}" && spec.method == Method.PATCH -> {
                val body = JSONObject(spec.body!!).getJSONObject("trade")
                check(!body.has("price") && !body.has("qty") && !body.has("type"))
                val row = trades.first { it.getString("id") == id(810) }
                answer(row.put("notes", body.getString("notes")).put("name", "Confirmed sale").toString())
            }
            path == "trades/${id(810)}" && spec.method == Method.DELETE -> {
                trades.removeAll { it.getString("id") == id(810) }
                answer("""{"message":"Deleted"}""")
            }
            else -> null
        }
    }
}
