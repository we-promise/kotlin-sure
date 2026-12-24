package am.sure.core.api

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class Problem {
    Address, Paused, Offline, Timeout, Dns, Refused, Certificate, Gateway, Moved,
    SignIn, CodeRequired, Scope, Preview, Unavailable, InvalidInput, Conflict,
    RateLimited, Server, Malformed, Storage, Pending, TooLarge, InviteRequired,
    InvalidCode, InvalidEmail, PasswordLength, PasswordCase, PasswordNumber, PasswordSymbol,
    Browser, AccountLink, LinkExpired, LinkUnavailable, CreationUnavailable, StaleSession;

    val permitsOfflineRead get() = this in setOf(Paused, Offline, Timeout, Dns, Refused)
}

// Error messages, response bodies and URLs from the network never become diagnostics.
open class Failure(val problem: Problem) : Exception(problem.name)

internal fun requireData(valid: Boolean) {
    if (!valid) throw Failure(Problem.Malformed)
}

internal fun validInput(valid: Boolean) {
    if (!valid) throw Failure(Problem.InvalidInput)
}

internal val wire = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
}

internal inline fun <T> decoded(block: () -> T): T = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (error: Failure) {
    throw error
} catch (_: java.nio.charset.CharacterCodingException) {
    throw Failure(Problem.Malformed)
} catch (_: IllegalArgumentException) {
    throw Failure(Problem.Malformed)
} catch (_: java.time.DateTimeException) {
    throw Failure(Problem.Malformed)
} catch (_: ArithmeticException) {
    throw Failure(Problem.Malformed)
}

internal inline fun <reified T> decode(response: String): T = decoded { wire.decodeFromString<T>(response) }

@Serializable
private class ErrorBody(val error: String? = null, val mfa_required: Boolean = false)

internal fun apiFailure(code: Int, body: String, route: String, sensitive: List<String> = emptyList()): Failure {
    when (route) {
        "auth/signup" -> if (code == 422) return accountValidation(body, sensitive)
        "auth/sso_create_account" -> when (code) {
            400, 401 -> return Failure(Problem.LinkExpired)
            403 -> return Failure(Problem.CreationUnavailable)
            422 -> return accountValidation(body, sensitive)
        }
        "auth/sso_link" -> when (code) {
            400 -> return Failure(Problem.LinkExpired)
            403 -> return Failure(Problem.LinkUnavailable)
        }
    }
    val detail = try { decode<ErrorBody>(body) } catch (_: Failure) { null }
    return Failure(when (code) {
        400, 422 -> Problem.InvalidInput
        401 -> if (detail?.mfa_required == true && route.startsWith("auth/")) Problem.CodeRequired else Problem.SignIn
        403 -> when {
            detail?.error == "insufficient_scope" -> Problem.Scope
            route == "auth/signup" -> Problem.InviteRequired
            route == "insights" -> Problem.Preview
            route.startsWith("chats") -> Problem.Unavailable
            else -> Problem.Scope
        }
        404, 405, 410 -> Problem.Unavailable
        407, in 300..399 -> Problem.Gateway
        409 -> Problem.Conflict
        413 -> Problem.TooLarge
        429 -> Problem.RateLimited
        in 500..599 -> Problem.Server
        else -> Problem.Malformed
    })
}

internal fun IOException.transportFailure() = Failure(when (this) {
    is SSLException -> Problem.Certificate
    is SocketTimeoutException, is java.io.InterruptedIOException -> Problem.Timeout
    is UnknownHostException -> Problem.Dns
    is ConnectException -> Problem.Refused
    else -> Problem.Offline
})
