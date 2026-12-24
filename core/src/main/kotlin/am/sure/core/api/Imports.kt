package am.sure.core.api

import am.sure.core.session.Authorized
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import java.time.Instant

data class ImportJob(
    val id: String, val type: String, val status: String, val created: Instant,
    val rows: Int?, val validRows: Int?, val invalidRows: Int?, val terminal: Boolean,
)
data class ImportRow(
    val number: Int, val valid: Boolean, val errors: List<String>, val date: String?, val name: String?,
    val amount: String?, val currency: String?, val account: String?, val category: String?,
)
data class ImportRows(val rows: List<ImportRow>, val page: Int, val pages: Int, val total: Int)
data class FileCheck(val valid: Boolean, val count: Int, val headers: List<String>, val warnings: List<String>, val errors: List<String>)

data class Columns(
    val date: String? = null, val name: String? = null, val amount: String? = null, val category: String? = null,
    val notes: String? = null, val tags: String? = null, val currency: String? = null, val account: String? = null,
)
class Csv(
    val text: String, val accountId: String?, val columns: Columns = Columns(), val dateFormat: String? = null,
    val numberFormat: String? = null, val signage: String? = null, val separator: String? = null,
) {
    internal fun body(publish: Boolean): String {
        validInput(text.isNotBlank() && '\u0000' !in text)
        if (text.toByteArray().size > 10 * 1024 * 1024) throw Failure(Problem.TooLarge)
        return wire.encodeToString(CsvBody(text, "TransactionImport", accountId?.uuid(), if (publish) "true" else null,
            columns.date, columns.name, columns.amount, columns.category, columns.notes, columns.tags, columns.currency,
            columns.account, dateFormat, numberFormat, signage, separator))
    }
}
@Serializable private class CsvBody(
    val raw_file_content: String, val type: String, val account_id: String? = null, val publish: String? = null,
    val date_col_label: String? = null, val name_col_label: String? = null, val amount_col_label: String? = null,
    val category_col_label: String? = null, val notes_col_label: String? = null, val tags_col_label: String? = null,
    val currency_col_label: String? = null, val account_col_label: String? = null, val date_format: String? = null,
    val number_format: String? = null, val signage_convention: String? = null, val col_sep: String? = null,
)

class Imports internal constructor(private val auth: Authorized) {
    suspend fun dateFormat(): String {
        val family = decode<Family>(auth.request("family_settings"))
        requireData(family.month_start_day in 1..28 && family.date_format.isNotBlank() && family.currency.isNotBlank())
        return family.date_format
    }

    suspend fun list() = pages<ImportDTO>(id = { it.id }) {
        val result = decode<Jobs>(auth.request("imports", query = pageQuery(it)))
        result.data to result.meta.page()
    }.map { it.record() }

    suspend fun fetch(id: String): ImportJob {
        val job = decode<JobResult>(auth.request("imports/${id.uuid()}")).data
        requireData(job.id.uuid() == id && job.stats != null)
        return job.record()
    }

    suspend fun rows(id: String, page: Int): ImportRows {
        validInput(page > 0)
        val data = decode<Rows>(auth.request("imports/${id.uuid()}/rows", query = pageQuery(page)))
        data.meta.page().check(page, data.data.size, null)
        requireData(data.data.distinctBy { it.id.uuid() }.size == data.data.size)
        return ImportRows(data.data.map {
            requireData(it.row_number > 0)
            val f = it.fields
            ImportRow(it.row_number, it.valid, it.errors, f.date, f.name, f.amount, f.currency, f.account, f.category)
        }, page, data.meta.total_pages, data.meta.total_count)
    }

    suspend fun check(csv: Csv): FileCheck = checkBody(csv.body(false))

    suspend fun checkArchive(text: String): FileCheck {
        validInput(text.isNotBlank() && '\u0000' !in text)
        if (text.encodeToByteArray().size > 10 * 1024 * 1024) throw Failure(Problem.TooLarge)
        return checkBody(wire.encodeToString(CsvBody(text, "SureImport")))
    }

    private suspend fun checkBody(body: String): FileCheck {
        val payload = auth.request("imports/preflight", Method.POST, body = body)
        val result = decode<Preflight>(payload).data
        requireData(result.stats.rows_count >= 0)
        return FileCheck(result.valid, result.stats.rows_count, result.headers.orEmpty(), result.warnings,
            result.errors.map { it.message })
    }

    suspend fun publish(csv: Csv): ImportJob {
        val body = auth.request("imports", Method.POST, body = csv.body(true), expected = setOf(201))
        val job = decode<JobResult>(body).data.record()
        auth.downloads.invalidate()
        return job
    }

    /** Reusing the file's session identifier on a manual retry skips confirmed sequences. */
    suspend fun restore(
        text: String, sessionId: String, progress: (Int, Int) -> Unit = { _, _ -> }, pause: suspend (Long) -> Unit = { delay(it) },
    ): String {
        val parts = chunks(text)
        val payload = wire.encodeToString(Start("SureImport", sessionId, parts.size))
        var state = session(auth.request("import_sessions", Method.POST, body = payload, expected = setOf(201)), sessionId, parts.size)
        val route = "import_sessions/${state.id.uuid()}"
        fun accepted(raw: String): Session {
            val next = session(raw, sessionId, parts.size)
            requireData(state.id == next.id)
            return next
        }
        if (state.status == "pending") {
            parts.forEachIndexed { index, content ->
                val sequence = index + 1
                if (state.chunks.none { it.sequence == sequence }) {
                    val body = wire.encodeToString(Part(sequence, "$sessionId-$sequence", content))
                    state = accepted(auth.request("$route/chunks", Method.POST, body = body, expected = setOf(201)))
                }
                requireData(state.chunks.any { it.sequence == sequence })
                progress(sequence, parts.size)
            }
            state = accepted(auth.request("$route/publish", Method.POST, expected = setOf(202)))
            auth.downloads.invalidate()
        }
        repeat(30) {
            if (state.status == "complete" || state.status == "failed") return state.status
            pause(2000)
            state = accepted(auth.request(route))
        }
        return state.status
    }

    private fun session(raw: String, clientId: String, count: Int): Session {
        val data = decode<SessionResult>(raw).data
        requireData(data.type == "SureImport" && data.status in listOf("pending", "importing", "complete", "failed") &&
            (data.client_session_id == null || data.client_session_id == clientId) &&
            (data.expected_chunks == null || data.expected_chunks == count) &&
            data.chunks.size == data.chunks_count && data.chunks.distinctBy { it.sequence }.size == data.chunks.size &&
            data.chunks.all { it.sequence in 1..count })
        return data
    }

    companion object {
        internal fun chunks(text: String, limit: Int = 8 * 1024 * 1024): List<String> {
            val parts = mutableListOf<String>()
            val current = StringBuilder()
            var size = 0
            for (line in text.lineSequence()) {
                if (line.isBlank()) continue
                val bytes = line.encodeToByteArray().size + 1
                if (bytes > limit) throw Failure(Problem.TooLarge)
                if (size + bytes > limit) {
                    parts.add(current.toString())
                    current.clear()
                    size = 0
                }
                current.append(line).append('\n')
                size += bytes
            }
            if (current.isNotEmpty()) parts.add(current.toString())
            validInput(parts.isNotEmpty())
            return parts
        }
    }
}

@Serializable private class Family(val date_format: String, val month_start_day: Int, val currency: String)
@Serializable private class Jobs(val data: List<ImportDTO>, val meta: Meta)
@Serializable private class JobResult(val data: ImportDTO)
@Serializable private class JobState(val terminal: Boolean)
@Serializable private class Stats(val rows_count: Int, val valid_rows_count: Int? = null, val invalid_rows_count: Int? = null)
@Serializable private class ImportDTO(
    val id: String, val type: String, val status: String, val created_at: String, val rows_count: Int? = null,
    val stats: Stats? = null, val status_detail: JobState,
) {
    fun record(): ImportJob {
        requireData(status in listOf("pending", "importing", "complete", "failed", "reverting", "revert_failed") &&
            listOfNotNull(rows_count, stats?.rows_count, stats?.valid_rows_count, stats?.invalid_rows_count).all { it >= 0 })
        return ImportJob(id.uuid(), type, status, created_at.instant(), stats?.rows_count ?: rows_count,
            stats?.valid_rows_count, stats?.invalid_rows_count, status_detail.terminal)
    }
}
@Serializable private class Rows(val data: List<RowDTO>, val meta: Meta)
@Serializable private class RowDTO(
    val id: String, val row_number: Int, val valid: Boolean, val errors: List<String>, val fields: RowFields,
)
@Serializable private class RowFields(
    val date: String? = null, val name: String? = null, val amount: String? = null, val currency: String? = null,
    val account: String? = null, val category: String? = null,
)
@Serializable private class Preflight(val data: CheckDTO)
@Serializable private class CheckDTO(
    val valid: Boolean, val stats: Stats, val headers: List<String>? = null,
    val errors: List<CheckError>, val warnings: List<String>,
)
@Serializable private class CheckError(val message: String)
@Serializable private class Start(val type: String, val client_session_id: String, val expected_chunks: Int)
@Serializable private class Part(val sequence: Int, val client_chunk_id: String, val raw_file_content: String)
@Serializable private class SessionResult(val data: Session)
@Serializable private class Session(
    val id: String, val type: String, val status: String, val client_session_id: String? = null,
    val expected_chunks: Int? = null, val chunks_count: Int, val chunks: List<Chunk>,
)
@Serializable private class Chunk(val sequence: Int)
