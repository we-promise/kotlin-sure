package am.sure.insights.ui

import am.sure.core.domain.Transaction
import am.sure.core.reporting.*
import am.sure.insights.design.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun PrivacyControls(reporting: Reporting) {
    val preferences by reporting.state.collectAsStateWithLifecycle()
    Panel {
        if (reporting.usageAvailable) SwitchLine("Usage analytics", preferences.usage, change = reporting::enableUsage)
        else Fact("Usage analytics", "Off")
        if (reporting.diagnosticsAvailable) SwitchLine("Crash reports", preferences.diagnostics, change = reporting::enableDiagnostics)
        else Fact("Crash reports", "Off")
    }
    if (preferences.failed) Caption("A privacy preference could not be applied. Check it again before continuing.")
    if (reporting.usageAvailable) Caption("PostHog receives anonymous screen names, server checks and sign-in outcomes. This app sends no account names, addresses or amounts.")
    if (reporting.diagnosticsAvailable) Caption("Sentry receives the app version, app code locations for crashes and fixed error categories. Screens, prompts and server responses are excluded.")
    if (reporting.usageAvailable || reporting.diagnosticsAvailable)
        Caption("Turning a service off stops future collection. It cannot remove reports already sent.")
    else Caption("Sure’s usage analytics and crash reporting are off.")
}

@Composable
internal fun SetupPrivacy(reporting: Reporting) {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) { Text("Privacy") }
    if (open) Sheet("Privacy", { open = false }) {
        PrivacyControls(reporting)
        Caption("Your credentials, saved chats and downloads are encrypted on this device.")
        MainButton("Done") { open = false }
    }
}

@Composable
internal fun ReportScreen(model: SureModel) {
    val visible = when (model.step) {
        Step.Launch -> null
        Step.Login, Step.Signup, Step.Code, Step.Link -> UsageScreen.SignIn
        Step.Connected -> when (model.tab) {
            Tab.Home -> UsageScreen.Home
            Tab.Activity -> UsageScreen.Activity
            Tab.Plan -> UsageScreen.Plan
            Tab.Chat -> UsageScreen.Chat
            Tab.More -> if (model.stack.firstOrNull() == Screen.More(Section.Settings)) UsageScreen.Settings else UsageScreen.More
        }
        else -> UsageScreen.Setup
    }
    LaunchedEffect(visible) { visible?.let(model.reporting::screen) }
}

@Composable
internal fun ReportHistoryFailure(
    model: SureModel, history: Resource<List<Transaction>>, scope: HistoryScope,
) {
    LaunchedEffect(history, history.failure, history.loading) {
        history.visibleFailure()?.let {
            model.reporting.record(DiagnosticRecord.transactions(scope, it, history.data != null))
        }
    }
}
