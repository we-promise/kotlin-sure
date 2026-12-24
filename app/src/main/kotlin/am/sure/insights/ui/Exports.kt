package am.sure.insights.ui

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.insights.R
import am.sure.insights.design.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

@Composable
fun ExportsPage(model: SureModel, client: SureClient) {
    val action = rememberAction()
    val exports = client.exports
    var pending by remember { mutableStateOf<Export?>(null) }
    var creating by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val selected = pending
        pending = null
        if (uri != null && selected != null) {
            status = "Downloading…"
            action.submit({
                val data = exports.download(selected.id)
                try { model.documents.write(uri, data) } finally { data.fill(0) }
            }) { status = "Export saved." }
        }
    }
    Column {
        SectionHeader(model, "Exports")
        Page {
            Panel {
                Heading("A copy of your data")
                Caption("Ask Sure to prepare your household’s records. The file contains private information. Save it in a location you trust.")
                MainButton("Request export", !action.busy) { creating = true }
                if (action.problem == null) status?.let { Caption(it) }
                action.Feedback()
            }
            Heading("Exports on Sure")
            Remote(client, model.refreshId, revision, fetch = { exports.list().sortedByDescending { it.created } }) { rows ->
                Records(rows, "No exports yet.") { row ->
                    val size = row.size?.let { " · $it bytes" }.orEmpty()
                    val available = row.downloadable && row.size?.let { it <= 64L * 1024 * 1024 } != false
                    val caption = if (row.downloadable && !available) "Use the web for exports over 64 MB."
                        else (if (available) "Save file" else row.status.prose()) + size
                    MenuRow(row.created.shortTime(), caption, enabled = !action.busy && available) {
                        pending = row
                        status = null
                        val suffix = row.filename.substringAfterLast('.', "").lowercase()
                            .takeIf { it in setOf("zip", "csv", "json", "ndjson", "jsonl", "gz") } ?: "ndjson"
                        save.launch("Sure-${row.created.toString().take(10)}.$suffix")
                    }
                }
            }
        }
    }
    if (creating) Sheet("Request a new export?", { creating = false }) {
        Caption("Sure will prepare a file on ${client.server.label}. You can choose where to save it when it’s ready.")
        MainButton("Prepare export") {
            creating = false
            status = "Preparing your export…"
            action.submit({ exports.await(exports.request()) }) { item ->
                status = when (item.status) {
                    "completed" -> "Your export is ready."
                    "failed" -> "The export failed."
                    else -> "Still preparing. Refresh to check again."
                }
                revision++
            }
        }
    }
}
