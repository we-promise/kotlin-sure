package am.sure.insights.ui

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
    TextButton({ preview = true }) { Text("Share details") }
    if (preview) {
        val details = buildString {
            append("Sure ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Android API ${Build.VERSION.SDK_INT}")
            reports.forEach { appendLine(); append(it.description()) }
        }
        Sheet("Connection details", { preview = false }) {
            Caption("Only the text below will be shared. It leaves out your server address and sign-in details.")
            SelectionContainer { Text(details) }
            val share = LocalShareReport.current
            var failed by remember { mutableStateOf(false) }
            if (failed) Caption("No sharing app is available. Select the text above to copy it.")
            if (share != null) MainButton("Share") { failed = !share(details) }
            TextButton({ preview = false }) { Text("Close") }
        }
    }
}
