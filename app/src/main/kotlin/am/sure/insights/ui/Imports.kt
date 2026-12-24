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

private val ImportJob.label: String get() = when (type) {
    "TransactionImport" -> "Transactions"
    "SureImport" -> "Sure export"
    "PdfImport" -> "PDF statement"
    "QifImport" -> "QIF file"
    "YnabImport" -> "YNAB"
    else -> type.removeSuffix("Import").prose()
}

@Composable
fun ImportsPage(model: SureModel, api: SureClient) {
    val files = model.transfers ?: return
    val action = files.choosing
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), files::choose)
    Column {
        SectionHeader(model, "Imports")
        Page {
            Panel {
                Heading("Bring a file into Sure")
                Caption("Choose a UTF-8 transaction CSV up to 10 MB, or a Sure export (.ndjson or .jsonl) up to 24 MB.")
                if (api.server.isDemo) Caption("The demo is public. Only use fictional test data.")
                action.Feedback()
                MainButton("Choose a file", !action.busy) { picker.launch(arrayOf("*/*")) }
            }
            files.outcome?.let { Caption(it) }
            Heading("Imports on Sure")
            Remote(api, model.refreshId, files.importRevision, fetch = { api.imports.list().sortedByDescending { it.created } }) { jobs ->
                Records(jobs, "No imports yet.") { job ->
                    MenuRow(job.label, "${job.status.prose()} · ${job.created.shortTime()}") {
                        model.push(Screen.ImportInfo(job))
                    }
                }
            }
        }
    }
    files.draft?.let { ImportEditor(model, api, it, files::discard) }
}

@Composable
private fun ImportEditor(model: SureModel, api: SureClient, draft: UploadDraft, close: () -> Unit) {
    val document = draft.document
    val action = draft.action
    val result = draft.result
    if (draft.reviewed && !action.busy) {
        val records = when {
            document.archive -> "the accounts, transactions and other records in this file"
            result?.count == 1 -> "one transaction"
            result != null -> "${result.count} transactions"
            else -> "the checked transactions"
        }
        Confirm("Confirm import", "This adds $records to ${api.server.label}. You can only undo this on the web.",
            "Import into Sure", draft::cancelReview, draft::publish)
        return
    }
    Sheet(if (document.archive) "Restore a Sure export" else "Import transactions", close) {
        Fact("File size", "${document.bytes} bytes")
        Caption("This sends the file to ${api.server.label}. Only continue if you trust this server.")
        if (api.server.isDemo) Caption("The demo is public. Do not submit personal or financial data.", color = Ink.negative)
        if (!document.archive && !action.busy) {
            CsvFields(model, api.imports, draft.options, draft.headers, draft::edit)
        }
        if (document.skipCheck) {
            Caption("This archive is too large for Sure’s file check. Sure will process it in parts.")
        } else if (result != null) {
            val rows = if (result.count == 1) "1 row" else "${result.count} rows"
            Text(if (result.valid) "Ready to import · $rows" else "Check the file and settings",
                style = MaterialTheme.typography.titleMedium)
            (result.errors + result.warnings).forEach { PrivateText(it) }
        }
        draft.progress?.let { Caption(it) }
        val failure = draft.submissionFailure
        if (failure == null) action.Feedback() else {
            Caption(when {
                failure == Problem.Server || failure == Problem.InvalidInput ->
                    "Sure may have kept the file without starting the import. Check Imports and finish on the web if needed."
                failure == Problem.Conflict -> "Sure already has a different upload for this file. Choose it again to start over."
                failure.permitsOfflineRead -> "The upload may have reached Sure. Check Imports before sending it again."
                else -> failure.wording()
            }, color = Ink.negative)
            MainButton("Return to Imports", click = close)
        }
        when {
            !draft.ready -> MainButton("Check file with Sure", !action.busy, click = draft::check)
            !draft.reviewed -> MainButton("Review import", !action.busy, click = draft::review)
            else -> MainButton("Import into Sure", enabled = false, click = draft::publish)
        }
    }
}

@Composable
private fun CsvFields(model: SureModel, api: Imports, options: CsvOptions, headers: List<String>, update: (CsvOptions) -> Unit) {
    val accounts = model.accounts.value.orEmpty()
    val names = accounts.firstOrNull { it.id == options.account }?.name ?: "From file"
    Picker("Account", names, accounts, { it.name }, "From file", { update(options.copy(account = null)) }) {
        update(options.copy(account = it.id))
    }
    val fallback = "Sure’s default"
    var format by remember { mutableStateOf(false) }
    TextButton({ format = !format }) { Text(if (format) "Hide file format" else "File format") }
    if (format) {
        val base = listOf("%Y-%m-%d", "%m/%d/%Y", "%d/%m/%Y", "%d.%m.%Y", "%m-%d-%Y", "%d-%m-%Y")
        val family by produceState<String?>(null, api) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try { api.dateFormat() } catch (_: Failure) { null }
            }
        }
        fun example(pattern: String) = pattern.replace("%Y", "2026").replace("%m", "04").replace("%d", "23")
        Picker("Dates look like", options.date?.let(::example) ?: fallback, (listOfNotNull(family) + base).distinct(),
            ::example, fallback, { update(options.copy(date = null)) }) { update(options.copy(date = it)) }
        Picker("Numbers look like", options.number ?: fallback, listOf("1,234.56", "1.234,56", "1 234,56", "1,234"),
            { it }, fallback, { update(options.copy(number = null)) }) { update(options.copy(number = it)) }
        Picker("Money coming in is", options.sign?.substringAfter('_')?.prose() ?: fallback,
            listOf("inflows_positive", "inflows_negative"), { it.substringAfter('_').prose() }, fallback,
            { update(options.copy(sign = null)) }) { update(options.copy(sign = it)) }
        Picker("Split columns by", options.separator ?: fallback, listOf(",", ";"),
            { if (it == ",") "Comma" else "Semicolon" }, fallback,
            { update(options.copy(separator = null)) }) { update(options.copy(separator = it)) }
    }
    if (headers.isEmpty()) return
    Heading("Columns")
    val columns = options.columns
    @Composable fun column(title: String, current: String?, change: (String?) -> Columns) {
        Picker(title, current ?: fallback, headers, { it }, fallback, { update(options.copy(columns = change(null))) }) {
            update(options.copy(columns = change(it)))
        }
    }
    column("Date", columns.date) { columns.copy(date = it) }
    column("Name", columns.name) { columns.copy(name = it) }
    column("Amount", columns.amount) { columns.copy(amount = it) }
    column("Category", columns.category) { columns.copy(category = it) }
    column("Tags", columns.tags) { columns.copy(tags = it) }
    column("Notes", columns.notes) { columns.copy(notes = it) }
    column("Currency", columns.currency) { columns.copy(currency = it) }
    column("Account column", columns.account) { columns.copy(account = it) }
}

@Composable
fun ImportInfo(model: SureModel, client: SureClient, job: ImportJob) {
    var page by remember { mutableIntStateOf(1) }
    Column {
        Header(job.label, model::pop) {
            Symbol("Refresh import", R.drawable.icon_sync) { model.refresh() }
        }
        Page {
            Remote(client, job.id, model.refreshId, fetch = { client.imports.fetch(job.id) }) { item ->
                Panel {
                    Fact("Created", item.created.shortTime())
                    Fact("Status", item.status.prose())
                    item.rows?.let { Fact("Rows", it.toString()) }
                    item.validRows?.let { Fact("Valid rows", it.toString()) }
                    item.invalidRows?.let { Fact("Invalid rows", it.toString()) }
                }
            }
            Heading("Rows")
            Remote(client, job.id, page, model.refreshId, fetch = { client.imports.rows(job.id, page) }) { batch ->
                if (batch.pages > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ page-- }, enabled = page > 1) { Text("Previous") }
                    Caption("$page / ${batch.pages}")
                    TextButton({ page++ }, enabled = page < batch.pages) { Text("Next") }
                }
                Records(batch.rows, "No rows to show.") { entry ->
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Fact("Row ${entry.number}", if (entry.valid) "Valid" else "Invalid",
                            color = if (entry.valid) Ink.text else Ink.negative)
                        entry.name?.let { Text(it) }
                        entry.date?.let { Fact("Date", it) }
                        entry.amount?.let { Fact("Amount", listOfNotNull(it, entry.currency).joinToString(" "), amount = true) }
                        entry.account?.let { Fact("Account", it) }
                        entry.category?.let { Fact("Category", it) }
                        entry.errors.forEach { PrivateText(it) }
                    }
                }
            }
        }
    }
}
