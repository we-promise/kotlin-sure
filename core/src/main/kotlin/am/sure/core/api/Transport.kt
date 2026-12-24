package am.sure.core.api

import am.sure.core.session.ConnectionTrace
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

class CallSpec(
    val url: HttpUrl,
    val method: Method = Method.GET,
    val body: String? = null,
    val authorization: Pair<String, String>? = null,
    val accept: String = "application/json",
    val contentType: String = "application/json",
    val limit: Long = 16L * 1024 * 1024,
) {
    // The pinned X-Sure-Client enum has no native Kotlin category. Neither Swift nor Flutter is accurate.
    val clientCategory get() = if (authorization != null) "other" else null
}

class Answer(
    val status: Int,
    val bytes: ByteArray,
    val type: String = "application/json",
    val location: String? = null,
) {
    fun text() = decoded { bytes.decodeToString(throwOnInvalidSequence = true) }

    fun rejectInterception() {
        if (status == 407) throw Failure(Problem.Gateway)
        if (status in 200..299 || status == 401 || status == 403) {
            val content = type.substringBefore(';').trim().lowercase()
            if (content == "text/html" || content == "application/xhtml+xml" ||
                (type.startsWith("application/json", true) && bytes.firstOrNull { it > 32 } == '<'.code.toByte())) {
                throw Failure(Problem.Gateway)
            }
        }
    }
}

fun interface Exchange {
    suspend fun execute(spec: CallSpec): Answer
}

private class GatewayChallenge : IOException()

internal class HttpExchange(builder: OkHttpClient.Builder = OkHttpClient.Builder()) : Exchange {
    private val client = builder
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .addNetworkInterceptor { chain ->
            val response = chain.proceed(chain.request())
            when (response.code) {
                // OkHttp otherwise replays a 503 with Retry-After: 0 even for POST and DELETE.
                // Only the typed retry policy may start a second exchange.
                503 -> response.newBuilder().removeHeader("Retry-After").build()
                // Direct proxy challenges are converted to a protocol error by OkHttp.
                407 -> {
                    response.close()
                    throw GatewayChallenge()
                }
                else -> response
            }
        }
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
            .apply {
                spec.authorization?.let { (key, value) -> header(key, value) }
                spec.clientCategory?.let { header("X-Sure-Client", it) }
            }
            .build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(if (e is GatewayChallenge) Failure(Problem.Gateway) else e.transportFailure())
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
        sensitive: List<String> = emptyList(),
    ): String {
        val target = server.url(if (oauth) route else "api/v1/$route", query)
        val type = if (form) "application/x-www-form-urlencoded" else "application/json"
        val answer = follow(server, CallSpec(target, method, body, authorization, contentType = type))
            ?: throw Failure(Problem.Gateway)
        answer.rejectInterception()
        if (answer.status !in expected) throw apiFailure(answer.status, answer.text(), route, sensitive)
        return answer.text()
    }

    /** A missing provider route is compatible with password sign-in. Only use the home page on a
     * listing error or redirect loop. Never retry a cross-origin redirect or a sign-in gateway. */
    suspend fun providerListing(server: Server): String? {
        val listing = follow(server, CallSpec(server.url("api/v1/auth/sso_providers")))
        if (listing != null) {
            listing.rejectInterception()
            if (listing.status == 200) return listing.text()
            if (listing.status < 500) return null
        }
        val home = follow(server, CallSpec(server.base, accept = "text/html"))
            ?: throw Failure(Problem.Gateway)
        if (home.status == 407) throw Failure(Problem.Gateway)
        if (home.status >= 500) throw Failure(Problem.Server)
        return null
    }

    private suspend fun follow(server: Server, initial: CallSpec): Answer? {
        var current = initial
        repeat(5) {
            val answer = binary(current)
            if (answer.status !in 300..399 || answer.status == 304) return answer
            val source = current.url
            val next = answer.location?.let { source.resolve(it) } ?: throw Failure(Problem.Gateway)
            if (next.host != source.host && next.encodedPath == source.encodedPath && next.encodedQuery == source.encodedQuery) {
                throw Failure(Problem.Moved)
            }
            if (!server.owns(next) || initial.method != Method.GET ||
                answer.status !in setOf(301, 302, 303, 307, 308)) throw Failure(Problem.Gateway)
            current = CallSpec(next, authorization = initial.authorization, accept = initial.accept)
        }
        return null
    }

    suspend fun binary(call: CallSpec): Answer {
        currentCoroutineContext().ensureActive()
        access.check(call.url)
        val trace = currentCoroutineContext()[ConnectionTrace]
        return exchange.execute(call).also { trace?.status = it.status.takeIf { code -> code in 100..599 } }
    }

    /** A signed export may be served by a separate object store. Gate the verified Sure server
     * again and construct a credential-free request. No redirects or authorization retries. */
    suspend fun file(server: Server, target: HttpUrl): Answer {
        currentCoroutineContext().ensureActive()
        access.check(server.base)
        if (!target.isHttps || target.username.isNotEmpty() || target.password.isNotEmpty() || target.fragment != null) {
            throw Failure(Problem.Gateway)
        }
        // A signed download can leave the configured origin. The demo grant covers only its own origin.
        access.check(target)
        return exchange.execute(CallSpec(target, accept = "*/*", limit = 64L * 1024 * 1024))
    }
}
