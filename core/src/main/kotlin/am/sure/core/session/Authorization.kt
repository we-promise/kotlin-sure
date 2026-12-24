package am.sure.core.session

import am.sure.core.api.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.net.URLEncoder

@Serializable
internal class Credentials(
    val address: String,
    val connectionId: String,
    val access: String,
    val key: Boolean,
    val refresh: String? = null,
    val clientId: String? = null,
) {
    init {
        requireData(access.isNotBlank() && access.all { it.code in 33..126 })
    }

    fun header() = if (key) "X-Api-Key" to access else "Authorization" to "Bearer $access"
    fun rotate(tokens: Tokens) = Credentials(
        address, connectionId, tokens.access_token, false, tokens.refresh_token?.ifBlank { null } ?: refresh, clientId
    )
}

@Serializable
internal class Tokens(val access_token: String, val refresh_token: String? = null)
@Serializable
private class RefreshBody(val refresh_token: String, val device: Install)
@Serializable
private class Install(val device_id: String)

internal fun form(vararg fields: Pair<String, String>) = fields.joinToString("&") {
    it.first + "=" + URLEncoder.encode(it.second, "UTF-8")
}

internal class Authorized(
    val server: Server,
    val transport: Transport,
    val downloads: Downloads,
    private val credentials: () -> Credentials,
    private val save: (Credentials) -> Unit,
    private val install: String,
) {
    private val rotation = Mutex()
    val usesApiKey: Boolean = credentials().key
    private var expired: Credentials? = null

    /** Decorative images must not initiate a credential refresh or follow a redirect. */
    suspend fun artwork(url: okhttp3.HttpUrl): Answer {
        if (!server.owns(url)) throw Failure(Problem.Gateway)
        downloads.current()
        val response = transport.binary(
            CallSpec(url, authorization = credentials().header(), accept = "image/*", limit = 5L * 1024 * 1024)
        )
        downloads.current()
        return response
    }

    suspend fun binary(url: okhttp3.HttpUrl, accept: String = "application/json",
                       limit: Long = 16L * 1024 * 1024): Answer {
        if (!server.owns(url)) throw Failure(Problem.Gateway)
        return authorized { auth ->
            val answer = transport.binary(CallSpec(url, authorization = auth.header(), accept = accept, limit = limit))
            answer.rejectInterception()
            if (answer.status == 401) throw Failure(Problem.SignIn)
            answer
        }
    }

    suspend fun request(
        route: String,
        method: Method = Method.GET,
        query: Query = emptyList(),
        body: String? = null,
        expected: Set<Int> = setOf(200),
    ): String = authorized { auth ->
        transport.send(server, route, method, query, body, auth.header(), expected)
    }

    private suspend fun <T> authorized(operation: suspend (Credentials) -> T): T {
        downloads.current()
        val sent = credentials()
        suspend fun send(auth: Credentials): T {
            downloads.current()
            val response = operation(auth)
            downloads.current()
            return response
        }
        return try {
            send(sent)
        } catch (failure: Failure) {
            if (failure.problem != Problem.SignIn || sent.key || sent.refresh == null) throw failure
            val next = rotation.withLock {
                downloads.current()
                if (credentials() !== sent) return@withLock credentials()
                if (expired === sent) throw failure
                val rotated = try {
                    if (sent.clientId == null) {
                        val payload = wire.encodeToString(RefreshBody(sent.refresh, Install(install)))
                        transport.send(server, "auth/refresh", Method.POST, body = payload)
                    } else {
                        val encoded = form("grant_type" to "refresh_token", "refresh_token" to sent.refresh,
                            "client_id" to sent.clientId)
                        transport.send(server, "oauth/token", Method.POST, body = encoded, oauth = true, form = true)
                    }
                } catch (error: Failure) {
                    if (error.problem == Problem.SignIn) expired = sent
                    throw error
                }
                val updated = sent.rotate(decode<Tokens>(rotated))
                downloads.lock.withLock {
                    downloads.current()
                    save(updated)
                }
                updated
            }
            currentCoroutineContext().ensureActive()
            send(next)
        }
    }
}
