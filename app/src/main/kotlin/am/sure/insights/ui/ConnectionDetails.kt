package am.sure.insights.ui

import androidx.compose.ui.res.stringResource
import am.sure.insights.R
import am.sure.insights.BuildConfig
import am.sure.insights.design.Caption
import am.sure.insights.design.MainButton
import am.sure.insights.design.Sheet
import android.os.Build
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*

val LocalShareReport = staticCompositionLocalOf<((String) -> Boolean)?> { null }

@Composable
fun ConnectionDetails(model: SureModel) {
    val reports = listOfNotNull(model.lastCheck, model.lastSignIn)
    if (reports.isEmpty()) return
    var preview by remember { mutableStateOf(false) }
    TextButton({ preview = true }) { Text(stringResource(R.string.share_details)) }
    if (preview) {
        val details = buildString {
            append("Sure ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Android API ${Build.VERSION.SDK_INT}")
            reports.forEach { appendLine(); append(it.description()) }
        }
        Sheet(stringResource(R.string.connection_details), { preview = false }) {
            Caption(stringResource(R.string.connection_details_note))
            SelectionContainer { Text(details) }
            val share = LocalShareReport.current
            var failed by remember { mutableStateOf(false) }
            if (failed) Caption(stringResource(R.string.no_sharing_app))
            if (share != null) MainButton(stringResource(R.string.share)) { failed = !share(details) }
            TextButton({ preview = false }) { Text(stringResource(R.string.close)) }
        }
    }
}
