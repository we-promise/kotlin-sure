package am.sure.core.reporting

import am.sure.core.api.Problem
import am.sure.core.session.ConnectionAction
import am.sure.core.session.ConnectionReport

enum class UsageScreen(val code: String) {
    Home("overview"), Activity("activity"), Plan("budget"), Chat("assistant"), More("more"),
    Settings("connection_settings"), SignIn("sign_in"), Setup("onboarding")
}

enum class HistoryScope(val code: String) {
    Account("account"), Recent("recent_activity"), Activity("all_activity")
}

// Only fixed names and small enumerations cross these boundaries. Do not accept caller-supplied text.
class UsageEvent private constructor(val name: String, val fields: Map<String, String>) {
    companion object {
        val opened = UsageEvent("app_opened", emptyMap())
        fun screen(value: UsageScreen) = UsageEvent("\$screen", mapOf("\$screen_name" to value.code))
        fun connection(report: ConnectionReport): UsageEvent? {
            if (report.problem?.ignored == true) return null
            val check = report.action == ConnectionAction.Check
            val event = (if (check) "server_check" else "sign_in") +
                (if (report.problem == null) "_succeeded" else "_failed")
            return UsageEvent(event, buildMap {
                if (!check) {
                    put("method", report.action.code)
                    put("server", if (report.demo) "demo" else "own")
                }
                report.problem?.let { put("failure", it.code) }
            })
        }
    }
}

class DiagnosticRecord private constructor(val name: String, val tags: Map<String, String>) {
    companion object {
        val launched = DiagnosticRecord("app.launched", emptyMap())
        val cleanupFailed = DiagnosticRecord("cleanup.failed", mapOf("operation" to "app_data_reset"))

        fun connection(report: ConnectionReport): DiagnosticRecord? {
            val problem = report.problem?.takeUnless { it.ignored } ?: return null
            val check = report.action == ConnectionAction.Check
            return DiagnosticRecord(if (check) "server.check_failed" else "sign_in.failed", buildMap {
                put("failure", problem.code)
                if (check) put("attempts", report.attempts.coerceIn(0, 2).toString())
                else put("method", report.action.code)
                report.status?.takeIf { it in 100..599 }?.let { put("http_status", it.toString()) }
            })
        }

        fun transactions(scope: HistoryScope, problem: Problem, hasData: Boolean) =
            if (problem.ignored || hasData) null else DiagnosticRecord("transactions.load_failed",
                mapOf("source" to "sure", "scope" to scope.code, "failure" to problem.code))

        fun budget(problem: Problem, hasData: Boolean) =
            if (problem.ignored) null else DiagnosticRecord("budgets.load_failed", mapOf(
                "failure" to problem.code, "downloaded_data" to if (hasData) "available" else "none"))
    }
}

private val ConnectionAction.code get() = when (this) {
    ConnectionAction.Check -> "server_check"
    ConnectionAction.Password -> "password"
    ConnectionAction.Passkey -> "passkey"
    ConnectionAction.ApiKey -> "api_key"
    ConnectionAction.Provider -> "provider"
    ConnectionAction.Signup -> "sign_up"
    ConnectionAction.Link -> "link_account"
    ConnectionAction.Create -> "create_account"
}

private val Problem.ignored get() = this == Problem.CodeRequired || this == Problem.StaleSession

private val Problem.code get() = when (this) {
    Problem.Address -> "invalid_address"
    Problem.Paused -> "subscription"
    Problem.Offline -> "offline"
    Problem.Timeout -> "timed_out"
    Problem.Dns -> "host_not_found"
    Problem.Refused -> "cannot_connect"
    Problem.Certificate -> "certificate"
    Problem.Gateway -> "sign_in_gateway"
    Problem.Moved -> "moved_address"
    Problem.SignIn -> "authentication"
    Problem.Scope -> "permission"
    Problem.Preview -> "preview"
    Problem.Unavailable -> "unavailable"
    Problem.InvalidCode -> "second_factor_rejected"
    Problem.RateLimited -> "rate_limited"
    Problem.Server -> "server_error"
    Problem.Malformed -> "decoding"
    Problem.Storage -> "storage"
    Problem.Browser -> "browser"
    Problem.AccountLink, Problem.LinkExpired, Problem.LinkUnavailable, Problem.CreationUnavailable -> "account_link"
    Problem.InviteRequired -> "invite_required"
    Problem.InvalidInput, Problem.InvalidEmail, Problem.PasswordLength, Problem.PasswordCase,
    Problem.PasswordSymbol, Problem.PasswordNumber -> "validation"
    else -> "unknown"
}
