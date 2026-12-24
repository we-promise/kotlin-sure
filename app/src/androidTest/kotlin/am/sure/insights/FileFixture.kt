package am.sure.insights

import am.sure.core.api.Answer
import am.sure.core.api.CallSpec
import am.sure.core.api.Method
import org.json.JSONObject

internal class FileFixture {
    private val id = "00000000-0000-4000-8000-000000000860"
    private val job = """{"id":"$id","type":"TransactionImport","status":"complete",
        "created_at":"2024-02-15T12:00:00Z","status_detail":{"terminal":true},
        "stats":{"rows_count":1,"valid_rows_count":1,"invalid_rows_count":0}}"""
    private val export = """{"id":"$id","status":"completed","created_at":"2024-02-15T12:00:00Z",
        "filename":"private-records.ndjson","downloadable":true,"file":{"attached":true,"byte_size":2}}"""
    private val row = """{"id":"00000000-0000-4000-8000-000000000861","row_number":1,"valid":true,
        "errors":[],"fields":{"name":"Book","amount":"-2.00","currency":"USD","account":"Everyday Checking"}}"""
    @Volatile var refuseImport = false
    @Volatile var preparing = false
    val checkingExport = kotlinx.coroutines.CompletableDeferred<Unit>()
    val stoppedChecking = kotlinx.coroutines.CompletableDeferred<Unit>()
    private val exportSnapshot get() = if (preparing) export.replace("completed", "processing")
        .replace("true", "false") else export

    suspend fun blockFirstCheck(path: String) {
        if (path == "family_exports/$id" && preparing) {
            checkingExport.complete(Unit)
            try { kotlinx.coroutines.awaitCancellation() } finally { stoppedChecking.complete(Unit) }
        }
    }
    private var submitted = false
    private var requested = false
    private fun answer(body: String, status: Int = 200) = Answer(status, body.encodeToByteArray())
    private fun page(value: String?, label: String = "current_page"): Answer {
        val count = if (value == null) 0 else 1
        return answer("""{"data":[${value.orEmpty()}],"meta":{"$label":1,"per_page":100,
            "total_pages":$count,"total_count":$count}}""")
    }

    @Synchronized
    fun respond(path: String, spec: CallSpec): Answer? = when {
        path == "imports/preflight" -> {
            check(!JSONObject(spec.body!!).has("publish"))
            answer("""{"data":{"valid":true,"stats":{"rows_count":1},
                "headers":["Date","Description","Amount","Account"],"warnings":[],"errors":[]}}""")
        }
        path == "imports" && spec.method == Method.POST -> {
            val data = JSONObject(spec.body!!)
            check(data.getString("publish") == "true")
            check(data.getString("name_col_label") == "Description")
            submitted = true
            if (refuseImport) answer("""{"error":"unpublished","import_id":"$id"}""", 500)
            else answer("""{"data":$job}""", 201)
        }
        path == "imports" -> page(if (!submitted) null else if (refuseImport)
            job.replace("complete", "pending").replace("true", "false") else job)
        path == "imports/$id" -> answer("""{"data":$job}""")
        path == "imports/$id/rows" -> page(row)
        path == "family_exports" && spec.method == Method.POST -> {
            requested = true
            answer("""{"data":$exportSnapshot}""", 202)
        }
        path == "family_exports" -> page(exportSnapshot.takeIf { requested }, "page")
        path == "family_exports/$id" -> answer("""{"data":$exportSnapshot}""")
        path == "family_exports/$id/download" -> Answer(302, byteArrayOf(), location = "/example-signed-file")
        path == "/example-signed-file" -> {
            check(spec.authorization == null && spec.clientCategory == null)
            Answer(200, "{}".encodeToByteArray(), "application/x-ndjson")
        }
        else -> null
    }
}
