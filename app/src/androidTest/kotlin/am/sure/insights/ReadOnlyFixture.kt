package am.sure.insights

import am.sure.core.api.Answer
import am.sure.core.api.CallSpec
import am.sure.core.api.Method

/** Nonempty histories on the three read-only destinations in More. */
internal class ReadOnlyFixture {
    private fun id(n: Int) = "00000000-0000-4000-8000-000000000$n"
    private val rule = """{"id":"${id(700)}","resource_type":"transaction","name":"Market rule","active":true,
        "effective_date":"2024-02-14","conditions":[{"id":"${id(701)}","condition_type":"transaction_name",
        "operator":"like","value":"Market","sub_conditions":[]}],"actions":[{"id":"${id(702)}",
        "action_type":"set_transaction_merchant","value":"${id(409)}"}]}"""
    private val run = """{"id":"${id(703)}","rule_id":"${id(700)}","rule_name":"Market rule","execution_type":"scheduled",
        "status":"success","transactions_queued":10,"transactions_processed":10,"transactions_modified":2,
        "pending_jobs_count":0,"executed_at":"2024-02-15T06:00:00Z"}"""
    private val page = """{"current_page":1,"per_page":100,"total_pages":1,"total_count":1}"""

    private fun sync(n: Int, name: String, parent: Int? = null) =
        """{"id":"${id(n)}","status":"completed","syncable":{"id":"${id(n+5)}","type":"Account","name":"$name"},
            "parent_id":${parent?.let { "\"" + id(it) + "\"" } ?: "null"},"children_count":${if (parent == null) 1 else 0},
            "created_at":"2024-02-15T10:00:00Z","completed_at":"2024-02-15T10:01:00Z"}"""

    private fun side(n: Int, account: String, amount: Long, code: String) =
        """{"id":"${id(n)}","entry_id":"${id(n+50)}","account":{"id":"${id(n+100)}","name":"$account"},
            "name":"Payment $n","date":"2024-02-10","currency":"$code","amount_cents":$amount,"kind":"funds_movement"}"""

    private fun pair(n: Int, target: String, status: String?) = buildString {
        append("""{"id":"${id(n)}","outflow_transaction":${side(n+1, "Checking", -2100, "USD")},"inflow_transaction":""")
        append(side(n + 2, target, 1900, "EUR"))
        if (status != null) {
            append(""","status":"$status","amount_cents":1900,"currency":"EUR","date":"2024-02-10","transfer_type":"liability_payment"""")
        }
        append("}")
    }

    fun respond(path: String, spec: CallSpec): Answer? {
        if (spec.method != Method.GET) return null
        val body = when (path) {
            "rules" -> """{"data":[$rule],"meta":$page}"""
            "rules/${id(700)}" -> """{"data":$rule}"""
            "rule_runs" -> """{"data":[$run],"meta":$page}"""
            "syncs/latest" -> """{"data":${sync(711, "Family update")}}"""
            "syncs" -> """{"data":[${sync(711, "Family update")},${sync(712, "Nested job", 711)},${sync(713, "Older account update", 710)}],
                "meta":{"page":1,"per_page":3,"total_pages":2,"total_count":5}}"""
            "transfers" -> """{"transfers":[${pair(721, "Travel card", "pending")},${pair(731, "Store card", "confirmed")}],
                "pagination":{"page":1,"per_page":100,"total_pages":1,"total_count":2}}"""
            "rejected_transfers" -> """{"rejected_transfers":[${pair(741, "Other checking", null)}],
                "pagination":{"page":1,"per_page":100,"total_pages":1,"total_count":1}}"""
            else -> return null
        }
        return Answer(200, body.encodeToByteArray())
    }
}
