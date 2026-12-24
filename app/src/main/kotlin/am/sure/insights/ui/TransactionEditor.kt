package am.sure.insights.ui

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.core.api.SureClient
import am.sure.core.api.TransactionEdit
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
    val existing = screen.transaction
    val accounts = model.accounts.value.orEmpty()
    var accountId by remember(screen, api) {
        mutableStateOf(existing?.account?.id ?: screen.accountId ?: model.lastTransactionAccount ?: accounts.singleOrNull()?.id)
    }
    val account = accounts.firstOrNull { it.id == accountId }
    val currency = existing?.money?.currency ?: account?.balance?.currency
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var amount by remember { mutableStateOf(existing?.money?.amount?.abs()?.toPlainString().orEmpty()) }
    var date by remember { mutableStateOf((existing?.date ?: model.today).toString()) }
    var income by remember { mutableStateOf(existing?.nature == Nature.Income) }
    var category by remember { mutableStateOf(existing?.category) }
    var merchant by remember { mutableStateOf(existing?.merchant) }
    var tags by remember { mutableStateOf(existing?.tags.orEmpty()) }
    var notes by remember { mutableStateOf(existing?.notes.orEmpty()) }
    var adding by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var choosingTags by remember { mutableStateOf(false) }
    val action = rememberAction()
    val service = api.transactions
    Column {
        Header(if (existing != null) "Edit transaction" else "New transaction", model::pop)
        Page {
            Panel {
                Field("Name", name) { name = it }
                Field("Amount" + (currency?.let { " ($it)" } ?: ""), amount,
                    keyboard = KeyboardType.Decimal) { amount = it }
                SwitchLine("Income", income) { income = it }
                Field("Date (YYYY-MM-DD)", date) { date = it }
            }
            Group {
                if (existing == null) {
                    Picker("Account", account?.name.orEmpty(), accounts, Account::name) { accountId = it.id }
                } else MenuRow("Account", existing.account.name, enabled = false) {}
                RuleLine()
                Remote(api, fetch = { service.categories() }) { labels ->
                    Picker("Category", category?.name ?: "Uncategorized", labels + listOfNotNull(category?.takeIf { new ->
                        labels.none { it.id == new.id }
                    }), Label::name, clear = "Uncategorized", onClear = { category = null }) { category = it }
                }
                TextButton(onClick = { adding = true }, modifier = Modifier.padding(horizontal = 12.dp)) {
                    Text("New category")
                }
                RuleLine()
                Remote(api, fetch = { service.merchants() }) { labels ->
                    Picker("Merchant", merchant?.name.orEmpty(), labels, Label::name) { merchant = it }
                }
                RuleLine()
                MenuRow("Tags", tags.joinToString { it.name }.ifEmpty { "None" }) { choosingTags = true }
            }
            Field("Notes", notes, multiline = true) { notes = it }
            action.Feedback()
            MainButton("Save", !action.busy && name.isNotBlank() && amount.isNotBlank() && currency != null) {
                val selectedAccount = accountId
                action.submit({
                    if (currency == null || selectedAccount == null) throw Failure(Problem.InvalidInput)
                    val ids = tags.map { it.id }.toSet()
                    val prior = existing?.tags.orEmpty().map { it.id }.toSet()
                    val draft = TransactionEdit(name.trim(), enteredDate(date), Money.entered(amount, currency),
                        if (income) Nature.Income else Nature.Expense, notes.trim(), category?.id,
                        merchant?.id?.takeIf { it != existing?.merchant?.id }, ids.takeIf { it != prior })
                    if (existing == null) service.create(selectedAccount, draft) else service.edit(existing.id, draft)
                }) {
                    if (existing == null) model.rememberAccount(it.account.id)
                    model.changed(it.id, it)
                    model.pop()
                }
            }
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
        action.submit({ service.delete(existing.id) }) {
            model.pop()
            model.changed(existing.id, null)
        }
    }
    if (adding) NameSheet("New category", "", { adding = false }, { service.addCategory(it) }) {
        category = it
        adding = false
    }
    if (choosingTags) Sheet("Tags", { choosingTags = false }) {
        Remote(api, fetch = { service.tags() }) { options ->
            val all = (options + tags).distinctBy { it.id }
            if (all.isEmpty()) Caption("Create a tag in More.")
            all.forEach { option ->
                SwitchLine(option.name, tags.any { it.id == option.id }) { checked ->
                    tags = if (checked) tags + option else tags.filterNot { it.id == option.id }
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
