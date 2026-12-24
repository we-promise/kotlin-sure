package am.sure.insights.ui

import androidx.compose.ui.res.stringResource
import am.sure.insights.R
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
        if (reporting.usageAvailable) SwitchLine(stringResource(R.string.usage_analytics), preferences.usage, change = reporting::enableUsage)
        else Fact(stringResource(R.string.usage_analytics), stringResource(R.string.reports_off))
        if (reporting.diagnosticsAvailable) SwitchLine(stringResource(R.string.crash_reports), preferences.diagnostics, change = reporting::enableDiagnostics)
        else Fact(stringResource(R.string.crash_reports), stringResource(R.string.reports_off))
    }
    if (preferences.failed) Caption(stringResource(R.string.privacy_issue))
    if (reporting.usageAvailable) Caption(stringResource(R.string.usage_disclosure))
    if (reporting.diagnosticsAvailable) Caption(stringResource(R.string.diagnostic_disclosure))
    if (reporting.usageAvailable || reporting.diagnosticsAvailable)
        Caption(stringResource(R.string.privacy_disable))
    else Caption(stringResource(R.string.reporting_off))
}

@Composable
internal fun SetupPrivacy(reporting: Reporting) {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) { Text(stringResource(R.string.privacy)) }
    if (open) Sheet(stringResource(R.string.privacy), { open = false }) {
        PrivacyControls(reporting)
        Caption(stringResource(R.string.on_device_privacy))
        MainButton(stringResource(R.string.done)) { open = false }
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
