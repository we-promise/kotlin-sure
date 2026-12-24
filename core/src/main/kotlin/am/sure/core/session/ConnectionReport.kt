package am.sure.core.session

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.core.api.Server
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

enum class ConnectionAction(val label: String) {
    Check("server check"), Password("password"), Passkey("passkey"), Provider("provider"),
    ApiKey("API key"), Signup("sign-up"), Link("link account"), Create("create account"),
}

enum class HostKind { Tailscale, IP, Local, Domain }

data class AddressKind(val host: HostKind, val port: Boolean, val path: Boolean) {
    companion object {
        internal fun of(server: Server): AddressKind {
            val host = server.base.host
            val kind = when {
                host.endsWith(".ts.net") -> HostKind.Tailscale
                ':' in host || host.split('.').all { s -> s.isNotEmpty() && s.all(Char::isDigit) } -> HostKind.IP
                '.' !in host || listOf(".local", ".lan", ".home.arpa").any { host.endsWith(it) } -> HostKind.Local
                else -> HostKind.Domain
            }
            return AddressKind(kind, server.base.port != 443, server.base.encodedPath != "/")
        }
    }
}

/** Fixed categories and counters only. Never retain an input address, user identifier or response text. */
data class ConnectionReport(
    val action: ConnectionAction,
    val demo: Boolean,
    val problem: Problem?,
    val kind: AddressKind?,
    val status: Int?,
    val attempts: Int,
    val at: Instant,
    val elapsed: Duration,
) {
    fun description() = buildString {
        append(at.truncatedTo(ChronoUnit.SECONDS))
        append(" · " + action.label)
        if (demo) append(" on demo")
        append(" · " + (problem?.name ?: "OK"))
        if (status != null) append(" · HTTP $status")
        if (action == ConnectionAction.Check) {
            append(" · " + attempts + if (attempts == 1) " try" else " tries")
            append(" · ${elapsed.toMillis().coerceAtLeast(0)} ms")
            kind?.let {
                append(" · ${it.host.name}")
                if (it.port) append(" with custom port")
                if (it.path) append(" with path")
            }
        }
    }
}

/** Each check or sign-in has its own context, isolated from unrelated background refreshes. */
internal class ConnectionTrace : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ConnectionTrace>
    var kind: AddressKind? = null
    var attempts = 0
    var status: Int? = null
}

suspend fun <T> reportConnection(
    clock: Clock, action: ConnectionAction, demo: Boolean, secondFactor: Boolean,
    record: (ConnectionReport) -> Unit, operation: suspend () -> T,
): T {
    val start = clock.instant()
    val trace = ConnectionTrace()
    fun complete(problem: Problem?) {
        val end = clock.instant()
        record(ConnectionReport(action, demo, problem, trace.kind, trace.status,
            trace.attempts, end, Duration.between(start, end)))
    }
    try {
        val outcome = withContext(trace) { operation() }
        currentCoroutineContext().ensureActive()
        if (outcome !is ProviderResult.Link) complete(null)
        return outcome
    } catch (error: Failure) {
        currentCoroutineContext().ensureActive()
        val issue = if (secondFactor && error.problem in setOf(Problem.CodeRequired, Problem.SignIn))
            Problem.InvalidCode else error.problem
        if (issue != Problem.CodeRequired && issue != Problem.StaleSession) complete(issue)
        if (issue == error.problem) throw error
        throw Failure(issue)
    }
}
