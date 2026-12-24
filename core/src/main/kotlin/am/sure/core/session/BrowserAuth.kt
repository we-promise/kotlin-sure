package am.sure.core.session

import am.sure.core.api.*
import kotlinx.serialization.Serializable
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

const val LOOPBACK_PORT = 53921
const val LOOPBACK_PATH = "/oauth/callback"
private const val redirect = "http://127.0.0.1:$LOOPBACK_PORT$LOOPBACK_PATH"

fun interface BrowserAuth {
    /** Returns the callback only for the currently pending browser attempt. */
    suspend fun authorize(url: String, loopback: Boolean): String
}

class AccountLink internal constructor(
    internal val server: Server, internal val code: String, val email: String?, val first: String?,
    val last: String?, val allowCreation: Boolean,
)

sealed interface ProviderResult {
    class Connected(val client: SureClient) : ProviderResult
    class Link(val account: AccountLink) : ProviderResult
}

private fun callback(value: String, prefix: String): Map<String, String> {
    if (value.length > 16_384 || value.substringBefore('?') != prefix || '#' in value) throw Failure(Problem.Browser)
    val result = mutableMapOf<String, String>()
    try {
        val query = URI(value).rawQuery ?: throw Failure(Problem.Browser)
        for (field in query.split('&')) {
            val key = URLDecoder.decode(field.substringBefore('='), "UTF-8")
            val item = URLDecoder.decode(field.substringAfter('=', ""), "UTF-8")
            if (result.put(key, item) != null) throw Failure(Problem.Browser)
        }
    } catch (_: IllegalArgumentException) {
        throw Failure(Problem.Browser)
    } catch (_: java.net.URISyntaxException) {
        throw Failure(Problem.Browser)
    }
    if ("error" in result || "error_description" in result) throw Failure(Problem.SignIn)
    return result
}

suspend fun Connection.provider(server: Server, provider: Provider, browser: BrowserAuth): ProviderResult {
    validInput(provider.name.matches(Regex("[a-zA-Z0-9_-]{1,128}")))
    val ticket = begin()
    val target = server.url("auth/mobile/${provider.name}", listOf(
        "device_id" to device.device_id, "device_name" to device.device_name, "device_type" to device.device_type,
        "os_version" to device.os_version, "app_version" to device.app_version,
    ))
    access.check(target)
    val response = callback(browser.authorize(target.toString(), false), "sureapp://oauth/callback")
    val code = response["code"]?.takeIf { it.isNotBlank() }
    val linkingCode = response["linking_code"]?.takeIf { it.isNotBlank() }
    if (code != null && linkingCode == null) {
        val raw = transport.send(server, "auth/sso_exchange", Method.POST, body = wire.encodeToString(ExchangeCode(code)))
        return ProviderResult.Connected(finish(server, decode<Tokens>(raw), ticket))
    }
    if (code == null && linkingCode != null && response["status"] == "account_not_linked") {
        return ProviderResult.Link(AccountLink(server, linkingCode, response["email"], response["first_name"],
            response["last_name"], response["allow_account_creation"] == "true"))
    }
    throw Failure(Problem.Browser)
}

suspend fun Connection.link(link: AccountLink, email: String, password: String): SureClient = try {
    mobile(link.server, "sso_link", wire.encodeToString(Link(link.code, email.trim(), password)))
} catch (error: Failure) {
    if (error.problem == Problem.CodeRequired) throw Failure(Problem.AccountLink)
    throw error
}

suspend fun Connection.create(link: AccountLink, first: String?, last: String?): SureClient {
    validInput(link.allowCreation)
    return mobile(link.server, "sso_create_account", wire.encodeToString(CreateLink(link.code, first, last)),
        sensitive = listOf(link.code))
}

private fun encoded(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

suspend fun Connection.passkey(server: Server, browser: BrowserAuth, random: SecureRandom = SecureRandom()): SureClient {
    val ticket = begin()
    val body = wire.encodeToString(Registration("Insights for Android", listOf(redirect)))
    val registered = transport.send(server, "register", Method.POST, body = body, oauth = true, expected = setOf(200, 201))
    val clientId = decode<ClientId>(registered).client_id
    requireData(clientId.isNotBlank())
    val verifier = encoded(ByteArray(32).also(random::nextBytes))
    val challenge = encoded(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
    val state = encoded(ByteArray(32).also(random::nextBytes))
    val target = server.url("oauth/authorize", listOf(
        "client_id" to clientId, "redirect_uri" to redirect, "response_type" to "code", "scope" to "read_write",
        "code_challenge" to challenge, "code_challenge_method" to "S256", "state" to state,
    ))
    access.check(target)
    val response = callback(browser.authorize(target.toString(), true), redirect)
    val code = response["code"]
    if (response["state"] != state || code.isNullOrBlank()) throw Failure(Problem.Browser)
    val tokenRequest = form("grant_type" to "authorization_code", "code" to code, "client_id" to clientId,
        "redirect_uri" to redirect, "code_verifier" to verifier)
    val result = transport.send(server, "oauth/token", Method.POST, body = tokenRequest, oauth = true, form = true)
    return finish(server, decode<Tokens>(result), ticket, clientId)
}

@Serializable private class Registration(val client_name: String, val redirect_uris: List<String>)
@Serializable private class ClientId(val client_id: String)
@Serializable private class ExchangeCode(val code: String)
@Serializable private class Link(val linking_code: String, val email: String, val password: String)
@Serializable private class CreateLink(val linking_code: String, val first_name: String? = null, val last_name: String? = null)
