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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

@Composable
fun ExportsPage(model: SureModel, client: SureClient) {
    val files = model.transfers ?: return
    val action = files.exporting
    val exports = client.exports
    val pending = files.pendingExport
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, files, pending) {
        if (pending != null) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            files.observeExport(pending)
        }
    }
    var creating by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"), files::save)
    Column {
        SectionHeader(model, "Exports")
        Page {
            Panel {
                Heading("A copy of your data")
                Caption("Ask Sure to prepare your household’s records. The file contains private information. Save it in a location you trust.")
                MainButton("Request export", !action.busy && pending == null) { creating = true }
                files.exportMessage?.let { Caption(it) }
                action.Feedback()
            }
            Heading("Exports on Sure")
            Remote(client, model.refreshId, files.exportRevision, fetch = { exports.list().sortedByDescending { it.created } }) { rows ->
                Records(rows, "No exports yet.") { row ->
                    val size = row.size?.let { " · $it bytes" }.orEmpty()
                    val available = row.downloadable && row.size?.let { it <= 64L * 1024 * 1024 } != false
                    val caption = if (row.downloadable && !available) "Use the web for exports over 64 MB."
                        else (if (available) "Save file" else row.status.prose()) + size
                    MenuRow(row.created.shortTime(), caption, enabled = !action.busy && available) {
                        save.launch(files.destinationFor(row))
                    }
                }
            }
        }
    }
    if (creating) Sheet("Request a new export?", { creating = false }) {
        Caption("Sure will prepare a file on ${client.server.label}. You can choose where to save it when it’s ready.")
        MainButton("Prepare export") {
            creating = false
            files.request()
        }
    }
}
