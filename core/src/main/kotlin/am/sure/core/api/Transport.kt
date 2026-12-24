package am.sure.core.api

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class CallSpec(
    val url: HttpUrl,
    val method: Method = Method.GET,
    val body: String? = null,
    val authorization: Pair<String, String>? = null,
    val accept: String = "application/json",
    val contentType: String = "application/json",
    val limit: Long = 16L * 1024 * 1024,
)

internal class Answer(
    val status: Int,
    val bytes: ByteArray,
    val type: String = "application/json",
    val location: String? = null,
) {
    fun text() = decoded { bytes.decodeToString(throwOnInvalidSequence = true) }
}

internal fun interface Exchange {
    suspend fun execute(spec: CallSpec): Answer
}

internal class HttpExchange : Exchange {
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(30, TimeUnit.SECONDS)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    override suspend fun execute(spec: CallSpec): Answer = suspendCancellableCoroutine { continuation ->
        val body = when (spec.method) {
            Method.GET, Method.DELETE -> null
            else -> (spec.body ?: "").toRequestBody(spec.contentType.toMediaType())
        }
        val request = Request.Builder().url(spec.url)
            .method(spec.method.name, body)
            .header("Accept", spec.accept)
            .header("Cache-Control", "no-store")
            .apply { spec.authorization?.let { (key, value) -> header(key, value) } }
            .build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e.transportFailure())
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        val source = it.body.source()
                        if (it.body.contentLength() > spec.limit || source.request(spec.limit + 1)) {
                            throw Failure(Problem.TooLarge)
                        }
                        continuation.resume(Answer(
                            it.code, source.readByteArray(), it.header("Content-Type").orEmpty(),
                            it.header("Location")
                        ))
                    }
                } catch (error: IOException) {
                    continuation.resumeWithException(error.transportFailure())
                } catch (error: Failure) {
                    continuation.resumeWithException(error)
                }
            }
        })
    }
}

internal class Transport(
    private val access: BackendAccess,
    private val exchange: Exchange,
) {
    suspend fun send(
        server: Server,
        route: String,
        method: Method = Method.GET,
        query: Query = emptyList(),
        body: String? = null,
        authorization: Pair<String, String>? = null,
        expected: Set<Int> = setOf(200),
        oauth: Boolean = false,
        form: Boolean = false,
    ): String {
        var target = server.url(if (oauth) route else "api/v1/$route", query)
        repeat(5) {
            currentCoroutineContext().ensureActive()
            if (!server.owns(target)) throw Failure(Problem.Gateway)
            access.check(target)
            val type = if (form) "application/x-www-form-urlencoded" else "application/json"
            val answer = exchange.execute(CallSpec(target, method, body, authorization, contentType = type))
            if (answer.status in setOf(301, 302, 303, 307, 308) && method == Method.GET) {
                target = answer.location?.let { target.resolve(it) } ?: throw Failure(Problem.Gateway)
                return@repeat
            }
            val content = answer.text()
            if (answer.type.contains("html", true) || content.trimStart().startsWith("<")) {
                throw Failure(Problem.Gateway)
            }
            if (answer.status !in expected) throw apiFailure(answer.status, content, route)
            return content
        }
        throw Failure(Problem.Gateway)
    }

    suspend fun binary(call: CallSpec): Answer {
        access.check(call.url)
        return exchange.execute(call)
    }
}
