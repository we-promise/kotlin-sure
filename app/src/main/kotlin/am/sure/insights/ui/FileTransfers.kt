package am.sure.insights.ui

import am.sure.core.api.*
import am.sure.insights.design.ActionState
import am.sure.insights.platform.ChosenDocument
import am.sure.insights.platform.DocumentAccess
import android.net.Uri
import androidx.compose.runtime.*
import kotlinx.coroutines.*

/** One verified connection owns the in-memory picker and transfer state. Recreating the
 * activity never resubmits a file, discards an in-flight response or persists an export URI. */
class FileTransfers(
    private val client: SureClient,
    private val documents: DocumentAccess,
    parent: CoroutineScope,
    private val imported: (ImportJob?) -> Unit,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    val choosing = ActionState(scope)
    var draft by mutableStateOf<UploadDraft?>(null)
        private set
    var outcome by mutableStateOf<String?>(null)
        private set
    var importRevision by mutableIntStateOf(0)
        private set

    fun choose(uri: Uri?) {
        if (uri == null || choosing.busy || draft != null) return
        choosing.submit({ documents.read(uri) }) { document ->
            outcome = null
            draft = UploadDraft(document, client.imports, scope,
                checkList = { importRevision++ },
                completed = { job, message ->
                    draft = null
                    outcome = message
                    importRevision++
                    imported(job)
                })
        }
    }

    fun discard() {
        if (draft?.action?.busy == false) draft = null
    }

    private var selected: Export? = null
    var exportMessage by mutableStateOf<String?>(null)
        private set
    var exportRevision by mutableIntStateOf(0)
        private set
    private var requesting = false
    val exporting = ActionState(scope) { error ->
        exportMessage = when {
            requesting -> "Check the export list before requesting another copy."
            error == Problem.Conflict -> "This export isn’t ready. Refresh to check again."
            error == Problem.Unavailable -> "This file is no longer available on Sure."
            else -> null
        }
        if (requesting) exportRevision++
    }

    fun request() {
        if (exporting.busy) return
        requesting = true
        exportMessage = "Preparing your export…"
        val service = client.exports
        exporting.submit({ service.await(service.request()) }) { item ->
            exportMessage = when (item.status) {
                "completed" -> "Your export is ready."
                "failed" -> "The export failed."
                else -> "Still preparing. Refresh to check again."
            }
            exportRevision++
        }
    }

    fun destinationFor(item: Export): String {
        selected = item
        exportMessage = null
        exporting.clear()
        val suffix = item.filename.substringAfterLast('.', "").lowercase()
            .takeIf { it in setOf("zip", "csv", "json", "ndjson", "jsonl", "gz") } ?: "ndjson"
        return "Sure-${item.created.toString().take(10)}.$suffix"
    }

    fun save(uri: Uri?) {
        val item = selected
        selected = null
        if (uri == null || item == null || exporting.busy) return
        requesting = false
        exportMessage = "Downloading…"
        exporting.submit({
            val data = client.exports.download(item.id)
            try { documents.write(uri, data) } finally { data.fill(0) }
        }) { exportMessage = "Export saved." }
    }

    fun close() {
        scope.cancel()
        draft = null
        selected = null
    }
}
