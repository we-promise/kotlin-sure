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
import am.sure.insights.platform.ChosenDocument
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.launch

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
    var document by remember { mutableStateOf<ChosenDocument?>(null) }
    var outcome by remember { mutableStateOf<String?>(null) }
    val action = rememberAction()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) action.submit({ model.documents.read(uri) }) { document = it; outcome = null }
    }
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
            outcome?.let { Caption(it) }
            Heading("Imports on Sure")
            Remote(api, model.refreshId, fetch = { api.imports.list().sortedByDescending { it.created } }) { jobs ->
                Records(jobs, "No imports yet.") { job ->
                    MenuRow(job.label, "${job.status.prose()} · ${job.created.shortTime()}") {
                        model.push(Screen.ImportInfo(job))
                    }
                }
            }
        }
    }
    document?.let { file ->
        ImportEditor(model, api, file, { document = null }) { job, result ->
            document = null
            outcome = result
            model.refresh()
            if (job != null) model.push(Screen.ImportInfo(job))
        }
    }
}

@Composable
private fun ImportEditor(model: SureModel, api: SureClient, document: ChosenDocument, close: () -> Unit,
                         completed: (ImportJob?, String?) -> Unit) {
    val service = api.imports
    val action = rememberAction()
    var options by remember { mutableStateOf(CsvOptions()) }
    var checked by remember { mutableStateOf<Pair<CsvOptions, FileCheck>?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<String?>(null) }
    val result = checked?.takeIf { it.first == options }?.second
    val scope = rememberCoroutineScope()
    Sheet(if (document.archive) "Restore a Sure export" else "Import transactions", { if (!action.busy) close() }) {
        Fact("File size", "${document.bytes} bytes")
        Caption("This sends the file to ${api.server.label}. Only continue if you trust this server.")
        if (api.server.isDemo) Caption("The demo is public. Do not submit personal or financial data.", color = Ink.negative)
        if (!document.archive && !action.busy) {
            CsvFields(model, service, options, checked?.second?.headers.orEmpty()) { options = it; confirm = false }
        }
        if (document.skipCheck) {
            Caption("This archive is too large for Sure’s file check. Sure will process it in parts.")
        } else if (result != null) {
            Text(if (result.valid) "Ready to import · ${result.count} rows" else "Check the file and settings",
                style = MaterialTheme.typography.titleMedium)
            (result.errors + result.warnings).forEach { PrivateText(it) }
        }
        progress?.let { Caption(it) }
        action.Feedback()
        if (!document.skipCheck && result?.valid != true) {
            MainButton("Check file with Sure", !action.busy) {
                val draft = options
                action.submit({
                    if (document.archive) draft to service.checkArchive(document.text) else {
                        val first = service.check(draft.file(document.text))
                        val guessed = if (checked == null) draft.guess(first.headers) else draft
                        guessed to if (guessed == draft) first else service.check(guessed.file(document.text))
                    }
                }) { options = it.first; checked = it }
            }
        } else if (!confirm) {
            MainButton("Review import", !action.busy) { confirm = true }
        } else {
            Caption(if (document.archive) "Sure will add the accounts, transactions and other records in this file. You can only undo this on the web."
                else "Sure will add ${result?.count} rows as transactions. You can only undo this on the web.")
            MainButton("Import into Sure", !action.busy) {
                val draft = options
                action.submit({
                    if (document.archive) {
                        val state = service.restore(document.text, document.sessionId, progress = { count, total ->
                            scope.launch { progress = "Uploaded $count of $total parts" }
                        })
                        null to when (state) {
                            "complete" -> "Sure finished importing this file."
                            "failed" -> "The import failed. Check Sure for details."
                            else -> "Sure is still processing the file. Check the import list for progress."
                        }
                    } else service.publish(draft.file(document.text)) to null
                }) { completed(it.first, it.second) }
            }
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
