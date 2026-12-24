package am.sure.core.session

import am.sure.core.api.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.time.Clock
import java.util.UUID

@Serializable
class Provider(val name: String, val label: String = name, val strategy: String = "")

@Serializable
internal class Device(
    val device_id: String,
    val os_version: String,
    val app_version: String,
    val device_name: String,
    val device_type: String,
)

@Serializable
private class Providers(val providers: List<Provider>)
@Serializable
private class Login(val email: String, val password: String, val device: Device, val otp_code: String? = null)
@Serializable
private class NewUser(val email: String, val password: String, val first_name: String? = null, val last_name: String? = null)
@Serializable
private class Signup(val user: NewUser, val device: Device, val invite_code: String? = null)

class Connection(
    private val storage: PrivateStorage,
    internal val access: BackendAccess,
    private val osVersion: String,
    private val version: String,
    private val clock: Clock,
    private val id: () -> String,
    exchange: Exchange,
) {
    constructor(
        storage: PrivateStorage, access: BackendAccess, osVersion: String, version: String,
        clock: Clock = Clock.systemDefaultZone(), id: () -> String = { UUID.randomUUID().toString() },
    ) : this(storage, access, osVersion, version, clock, id, HttpExchange())

    val selfHostedAvailable get() = access.hasDevelopmentEntitlement()
    internal val transport = Transport(access, exchange)
    private val commitLock = Mutex()
    @Volatile private var active: Credentials? = null
    val currentId: String? get() = active?.connectionId
    private var attempt = 0L

    internal val device by lazy {
        val key = "installation"
        val value = storage.read(key)?.decodeToString() ?: id().also { storage.replace(key, it.encodeToByteArray()) }
        Device(value, osVersion, version, "Android", "android")
    }

    suspend fun restore(): SureClient? = commitLock.withLock {
        val saved = storage.read("session") ?: return null
        val restored = decode<Credentials>(saved.decodeToString())
        val server = Server.parse(restored.address)
        active = restored
        client(server, restored)
    }

    suspend fun probe(server: Server): List<Provider> {
        val trace = currentCoroutineContext()[ConnectionTrace]
        trace?.kind = AddressKind.of(server)
        for (attempt in 1..2) {
            trace?.attempts = attempt
            try {
                val data = transport.providerListing(server) ?: return emptyList()
                return decode<Providers>(data).providers.onEach {
                    requireData(it.name.matches(Regex("[a-zA-Z0-9_-]{1,128}")) && it.label.isNotBlank())
                }
            } catch (error: Failure) {
                if (error.problem == Problem.Unavailable) return emptyList()
                if (attempt == 2 || error.problem !in setOf(Problem.Refused, Problem.Timeout)) throw error
            }
        }
        throw Failure(Problem.Offline)
    }

    // These are Sure's published sample sign-in details. They can only go to the canonical demo.
    suspend fun demo(): SureClient = password(Server.demo, "user@example.com", "Password1!")

    suspend fun password(server: Server, email: String, password: String, code: String? = null): SureClient =
        mobile(server, "login", wire.encodeToString(Login(email.trim(), password, device, code?.ifBlank { null })))

    suspend fun signUp(
        server: Server, email: String, password: String, first: String?, last: String?, invite: String?,
    ): SureClient {
        val address = email.trim()
        val parts = address.split('@')
        if (parts.size != 2 || parts.first().isBlank() || '.' !in parts.last() || address.any(Char::isWhitespace))
            throw Failure(Problem.InvalidEmail)
        if (password.codePointCount(0, password.length) < 8) throw Failure(Problem.PasswordLength)
        if (!password.any(Char::isLowerCase) || !password.any(Char::isUpperCase)) throw Failure(Problem.PasswordCase)
        if (!password.any(Char::isDigit)) throw Failure(Problem.PasswordNumber)
        if (!password.any { !it.isLetterOrDigit() && !it.isWhitespace() }) throw Failure(Problem.PasswordSymbol)
        fun String?.optional() = this?.trim()?.ifBlank { null }
        val body = Signup(NewUser(address, password, first.optional(), last.optional()), device, invite.optional())
        return mobile(server, "signup", wire.encodeToString(body), listOfNotNull(password, invite.optional()))
    }

    suspend fun apiKey(server: Server, key: String): SureClient {
        val value = key.trim()
        validInput(value.isNotBlank() && value.all { it.code in 33..126 })
        val ticket = begin()
        return verify(server, Credentials(server.address, id(), value, true), ticket)
    }

    internal suspend fun mobile(server: Server, action: String, body: String, sensitive: List<String> = emptyList()): SureClient {
        val ticket = begin()
        val response = transport.send(server, "auth/$action", Method.POST, body = body, expected = setOf(200, 201),
            sensitive = sensitive)
        return finish(server, decode<Tokens>(response), ticket)
    }

    internal suspend fun begin() = commitLock.withLock { ++attempt }

    internal suspend fun finish(server: Server, tokens: Tokens, ticket: Long, clientId: String? = null): SureClient =
        verify(server, Credentials(server.address, id(), tokens.access_token, false,
            tokens.refresh_token?.ifBlank { null }, clientId), ticket)

    private suspend fun verify(server: Server, candidate: Credentials, ticket: Long): SureClient {
        // No cached reads or credential rotation while verifying a candidate.
        val accounts = loadAccounts { query ->
            transport.send(server, "accounts", query = query, authorization = candidate.header())
        }
        currentCoroutineContext().ensureActive()
        return commitLock.withLock {
            currentCoroutineContext().ensureActive()
            if (ticket != attempt) throw Failure(Problem.StaleSession)
            // Commit first so failed storage never erases a working session’s offline data.
            device.device_id
            persist(candidate)
            try { clearPrevious() } catch (_: Failure) {
                // Each file also checks the owner. Logout retries cleanup.
            }
            client(server, candidate, accounts)
        }
    }

    private fun persist(value: Credentials) {
        storage.replace("session", wire.encodeToString(value).encodeToByteArray())
        active = value
    }

    private fun client(server: Server, auth: Credentials, verified: List<am.sure.core.domain.Account>? = null): SureClient {
        val current = { active?.connectionId == auth.connectionId }
        val downloads = Downloads(storage, clock, auth.connectionId, current, commitLock)
        val credentials = { active?.takeIf { it.connectionId == auth.connectionId } ?: throw Failure(Problem.StaleSession) }
        return SureClient(Authorized(server, transport, downloads, credentials, ::persist, device.device_id), verified)
    }

    private fun clearPrevious() {
        try { storage.replace(LocalChats.key, null) } finally {
            try { storage.replace(SessionPreferences.key, null) } finally { storage.clearDownloads() }
        }
    }

    suspend fun logout() {
        val previous = commitLock.withLock {
            attempt++
            val old = active
            active = null
            try { storage.replace("session", null) } finally { clearPrevious() }
            old
        }
        if (previous?.clientId != null) {
            try {
                val body = form("client_id" to previous.clientId, "token" to previous.access)
                transport.send(Server.parse(previous.address), "oauth/revoke", Method.POST, body = body,
                    oauth = true, form = true, expected = setOf(200, 204))
            } catch (_: Failure) {
                // Local logout is final even when revocation is unreachable.
            }
        }
    }
}
