package am.sure.insights.ui

import am.sure.core.api.*
import am.sure.insights.design.ActionState
import am.sure.insights.platform.ChosenDocument
import androidx.compose.runtime.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class UploadDraft(
    val document: ChosenDocument,
    private val service: Imports,
    private val scope: CoroutineScope,
    checkList: () -> Unit,
    private val completed: (ImportJob?, String?) -> Unit,
) {
    var options by mutableStateOf(CsvOptions())
        private set
    private var checked by mutableStateOf<Pair<CsvOptions, FileCheck>?>(null)
    val result get() = checked?.takeIf { it.first == options }?.second
    val headers get() = checked?.second?.headers.orEmpty()
    val ready get() = document.skipCheck || result?.valid == true
    var reviewed by mutableStateOf(false)
        private set
    var progress by mutableStateOf<String?>(null)
        private set
    var submissionFailure by mutableStateOf<Problem?>(null)
        private set

    private var publishing = false
    val action = ActionState(scope) { error ->
        progress = null
        if (publishing) {
            // A refused publish can leave an upload on Sure. Do not repeat the POST.
            publishing = false
            reviewed = false
            submissionFailure = error
            checkList()
        }
    }

    fun edit(value: CsvOptions) {
        if (action.busy) return
        options = value
        reviewed = false
        submissionFailure = null
        action.clear()
    }

    fun check() {
        if (ready || action.busy) return
        val chosen = options
        val infer = checked == null
        action.submit({
            if (document.archive) chosen to service.checkArchive(document.text) else {
                val first = service.check(chosen.file(document.text))
                val guessed = if (infer) chosen.guess(first.headers) else chosen
                guessed to if (guessed == chosen) first else service.check(guessed.file(document.text))
            }
        }) { (mapping, result) ->
            options = mapping
            checked = mapping to result
        }
    }

    fun review() {
        if (ready && !action.busy) reviewed = true
    }

    fun publish() {
        if (!ready || !reviewed || action.busy) return
        val chosen = options
        publishing = true
        submissionFailure = null
        action.submit({
            if (document.archive) {
                val state = service.restore(document.text, document.sessionId, progress = { count, total ->
                    scope.launch { if (publishing) progress = "Uploaded $count of $total parts" }
                })
                null to when (state) {
                    "complete" -> "Sure finished importing this file."
                    "failed" -> "The import failed. Check Sure for details."
                    else -> "Sure is still processing the file. Check the import list for progress."
                }
            } else service.publish(chosen.file(document.text)) to null
        }) {
            publishing = false
            reviewed = false
            completed(it.first, it.second)
        }
    }
}
