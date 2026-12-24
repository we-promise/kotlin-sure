package am.sure.core.api

import am.sure.core.session.Authorized
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import java.time.Instant

data class Export(val id: String, val status: String, val filename: String, val downloadable: Boolean, val size: Long?, val created: Instant)

class Exports internal constructor(private val auth: Authorized) {
    suspend fun list(): List<Export> = pages<ExportDTO>(id = { it.id }) {
        val response = decode<ExportPage>(auth.request("family_exports", query = pageQuery(it)))
        response.data to response.meta
    }.map { it.record() }

    suspend fun request(): Export {
        val data = auth.request("family_exports", Method.POST, expected = setOf(202))
        return decode<ExportResult>(data).data.record()
    }

    suspend fun status(id: String): Export {
        val value = decode<ExportResult>(auth.request("family_exports/${id.uuid()}")).data.record()
        requireData(id == value.id)
        return value
    }

    suspend fun await(export: Export, pause: suspend (Long) -> Unit = { delay(it) }): Export {
        var current = export
        repeat(30) {
            if (current.status == "completed" || current.status == "failed") return current
            pause(2_000)
            current = status(export.id)
        }
        return current
    }

    suspend fun download(id: String): ByteArray {
        val url = auth.server.url("api/v1/family_exports/${id.uuid()}/download")
        val redirect = auth.transport.binary(CallSpec(url, authorization = auth.header()))
        if (redirect.status != 302) throw apiFailure(redirect.status, "", "family_exports")
        val target = redirect.location?.takeIf { it.isNotBlank() }?.let { url.resolve(it) }
            ?: throw Failure(Problem.Malformed)
        if (!target.isHttps || target.username.isNotEmpty() || target.password.isNotEmpty() || target.fragment != null) {
            throw Failure(Problem.Gateway)
        }
        auth.downloads.current()
        // The file host receives no API key, bearer token, cookie or follow-up redirects.
        val file = auth.transport.binary(CallSpec(target, accept = "*/*", limit = 64L * 1024 * 1024))
        auth.downloads.current()
        if (file.status != 200) throw apiFailure(file.status, "", "family_exports")
        if (file.type.contains("html", true)) throw Failure(Problem.Gateway)
        return file.bytes
    }
}

@Serializable private class ExportPage(val data: List<ExportDTO>, val meta: Page)
@Serializable private class ExportResult(val data: ExportDTO)
@Serializable private class ExportDTO(
    val id: String, val status: String, val filename: String, val downloadable: Boolean,
    val file: ExportFile, val created_at: String,
) {
    @Serializable class ExportFile(val attached: Boolean, val byte_size: Long? = null)
    fun record(): Export {
        requireData(status in listOf("pending", "processing", "completed", "failed") && (file.byte_size ?: 0) >= 0)
        return Export(id.uuid(), status, filename, downloadable && file.attached, file.byte_size, created_at.instant())
    }
}
