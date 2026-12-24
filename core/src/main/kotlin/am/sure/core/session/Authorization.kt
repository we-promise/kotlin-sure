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
    val usesApiKey: Boolean get() = credentials().key

    fun header(): Pair<String, String> {
        downloads.current()
        return credentials().header()
    }

    suspend fun request(
        route: String,
        method: Method = Method.GET,
        query: Query = emptyList(),
        body: String? = null,
        expected: Set<Int> = setOf(200),
    ): String {
        downloads.current()
        val sent = credentials()
        suspend fun send(auth: Credentials): String {
            downloads.current()
            val response = transport.send(server, route, method, query, body, auth.header(), expected)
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
                val rotated = if (sent.clientId == null) {
                    val payload = wire.encodeToString(RefreshBody(sent.refresh, Install(install)))
                    transport.send(server, "auth/refresh", Method.POST, body = payload)
                } else {
                    val encoded = form("grant_type" to "refresh_token", "refresh_token" to sent.refresh,
                        "client_id" to sent.clientId)
                    transport.send(server, "oauth/token", Method.POST, body = encoded, oauth = true, form = true)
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
