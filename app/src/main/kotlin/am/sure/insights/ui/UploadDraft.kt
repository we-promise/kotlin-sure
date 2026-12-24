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
    var result by mutableStateOf<FileCheck?>(null)
        private set
    var headers by mutableStateOf<List<String>>(emptyList())
        private set
    private var inferred = false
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
        if (action.busy || value == options) return
        options = value
        result = null
        reviewed = false
        submissionFailure = null
        action.clear()
    }

    fun check() {
        if (ready || action.busy) return
        val chosen = options
        val infer = !inferred
        action.submit({
            if (document.archive) chosen to service.checkArchive(document.text) else {
                val first = service.check(chosen.file(document.text))
                val guessed = if (infer) chosen.guess(first.headers) else chosen
                guessed to if (guessed == chosen) first else service.check(guessed.file(document.text))
            }
        }) { (mapping, response) ->
            inferred = true
            options = mapping
            headers = response.headers
            result = response
        }
    }

    fun review() {
        if (ready && !action.busy) reviewed = true
    }

    fun cancelReview() {
        if (!action.busy) reviewed = false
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
