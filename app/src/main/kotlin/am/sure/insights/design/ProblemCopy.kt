package am.sure.insights.design

import androidx.compose.ui.res.stringResource
import am.sure.insights.R
import am.sure.core.api.Problem

@androidx.compose.runtime.Composable
fun Problem.wording(): String = when (this) {
    Problem.Address -> stringResource(R.string.problem_address)
    Problem.Paused -> stringResource(R.string.problem_paused)
    Problem.Offline -> stringResource(R.string.problem_offline)
    Problem.Timeout -> stringResource(R.string.problem_timeout)
    Problem.Dns -> stringResource(R.string.problem_dns)
    Problem.Refused -> stringResource(R.string.problem_refused)
    Problem.Certificate -> stringResource(R.string.problem_certificate)
    Problem.Gateway -> stringResource(R.string.problem_gateway)
    Problem.Moved -> stringResource(R.string.problem_moved)
    Problem.SignIn -> stringResource(R.string.problem_sign_in)
    Problem.CodeRequired -> stringResource(R.string.problem_code_required)
    Problem.Scope -> stringResource(R.string.problem_scope)
    Problem.Preview -> stringResource(R.string.problem_preview)
    Problem.Unavailable -> stringResource(R.string.problem_unavailable)
    Problem.InvalidInput -> stringResource(R.string.problem_invalid_input)
    Problem.Conflict -> stringResource(R.string.problem_conflict)
    Problem.RateLimited -> stringResource(R.string.problem_rate_limited)
    Problem.Server -> stringResource(R.string.problem_server)
    Problem.Malformed -> stringResource(R.string.problem_malformed)
    Problem.Storage -> stringResource(R.string.problem_storage)
    Problem.Pending -> stringResource(R.string.problem_pending)
    Problem.TooLarge -> stringResource(R.string.problem_too_large)
    Problem.InvalidCode -> stringResource(R.string.problem_invalid_code)
    Problem.InvalidEmail -> stringResource(R.string.problem_invalid_email)
    Problem.PasswordLength -> stringResource(R.string.problem_password_length)
    Problem.PasswordCase -> stringResource(R.string.problem_password_case)
    Problem.PasswordNumber -> stringResource(R.string.problem_password_number)
    Problem.PasswordSymbol -> stringResource(R.string.problem_password_symbol)
    Problem.InviteRequired -> stringResource(R.string.problem_invite_required)
    Problem.Browser -> stringResource(R.string.problem_browser)
    Problem.AccountLink -> stringResource(R.string.problem_account_link)
    Problem.LinkExpired -> stringResource(R.string.problem_link_expired)
    Problem.LinkUnavailable -> stringResource(R.string.problem_link_unavailable)
    Problem.CreationUnavailable -> stringResource(R.string.problem_creation_unavailable)
    Problem.StaleSession -> stringResource(R.string.problem_stale_session)
}
