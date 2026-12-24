package am.sure.insights.ui

import am.sure.core.api.SureClient
import am.sure.core.domain.*
import am.sure.insights.design.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun TransactionEditor(model: SureModel, api: SureClient, screen: Screen.Editor) {
    val draft = screen.draft
    val existing = draft.original
    val accounts = model.accounts.value.orEmpty()
    val account = accounts.firstOrNull { it.id == draft.accountId }
    val currency = existing?.money?.currency ?: account?.balance?.currency
    var adding by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var choosingTags by remember { mutableStateOf(false) }
    val action = draft.action
    val service = api.transactions
    Column {
        Header(if (existing != null) "Edit transaction" else "New transaction", model::pop)
        Page {
            Panel {
                Field("Name", draft.name, !action.busy) { draft.name = it }
                Field("Amount" + (currency?.let { " ($it)" } ?: ""), draft.amount, !action.busy,
                    keyboard = KeyboardType.Decimal) { draft.amount = it }
                SwitchLine("Income", draft.income, !action.busy) { draft.income = it }
                DateField("Date", draft.date, !action.busy) { draft.date = it }
            }
            Group {
                if (existing == null) {
                    Picker("Account", account?.name.orEmpty(), accounts, Account::name, enabled = !action.busy) { draft.accountId = it.id }
                } else MenuRow("Account", existing.account.name, enabled = false) {}
                RuleLine()
                Remote(api, fetch = { service.categories() }) { labels ->
                    Picker("Category", draft.category?.name ?: "Uncategorized", labels + listOfNotNull(draft.category?.takeIf { new ->
                        labels.none { it.id == new.id }
                    }), Label::name, clear = "Uncategorized", onClear = { draft.category = null },
                        enabled = !action.busy) { draft.category = it }
                }
                TextButton(enabled = !action.busy, onClick = { adding = true }, modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text("New category")
                }
                RuleLine()
                Remote(api, fetch = { service.merchants() }) { labels ->
                    Picker("Merchant", draft.merchant?.name.orEmpty(), labels, Label::name,
                        enabled = !action.busy) { draft.merchant = it }
                }
                RuleLine()
                MenuRow("Tags", draft.tags.joinToString { it.name }.ifEmpty { "None" }, enabled = !action.busy) { choosingTags = true }
            }
            Field("Notes", draft.notes, !action.busy, multiline = true) { draft.notes = it }
            action.Feedback()
            val ready = !action.busy && draft.name.isNotBlank() && draft.amount.isNotBlank() && currency != null
            MainButton("Save", ready) { currency?.let(draft::save) }
            if (existing != null) {
                TextButton(enabled = !action.busy, onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Delete transaction", color = Ink.negative)
                }
            }
        }
    }
    if (confirm && existing != null) Confirm("Delete transaction?", "This removes it from your Sure server.",
        "Delete", { confirm = false }) {
        confirm = false
        draft.delete()
    }
    if (adding) NameSheet("New category", "", { adding = false }, { service.addCategory(it) }) {
        draft.category = it
        adding = false
    }
    if (choosingTags) Sheet("Tags", { choosingTags = false }) {
        Remote(api, fetch = { service.tags() }) { options ->
            val all = (options + draft.tags).distinctBy { it.id }
            if (all.isEmpty()) Caption("Create a tag in More.")
            all.forEach { option ->
                SwitchLine(option.name, draft.tags.any { it.id == option.id }) { checked ->
                    draft.tags = if (checked) draft.tags + option else draft.tags.filterNot { it.id == option.id }
                }
            }
            MainButton("Done") { choosingTags = false }
        }
    }
}

@Composable
fun <T> NameSheet(
    title: String, initial: String, cancel: () -> Unit, save: suspend (String) -> T, success: (T) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    val action = rememberAction()
    Sheet(title, cancel) {
        Field("Name", value, enabled = !action.busy) { value = it }
        action.Feedback()
        MainButton("Save", !action.busy && value.isNotBlank()) { action.submit({ save(value.trim()) }, success) }
    }
}
