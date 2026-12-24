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
import androidx.compose.ui.platform.LocalUriHandler
import java.time.LocalDate

@Composable
fun BillsPage(model: SureModel, client: SureClient) {
    var creating by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Bill?>(null) }
    var suggestions by remember { mutableStateOf(false) }
    val today = model.today
    Column {
        SectionHeader(model, "Bills") {
            Action("New bill", Icons.Default.Add) { creating = true }
        }
        Page {
            Remote(client, model.refreshId, fetch = { client.bills.list() }) { initial ->
                var list by remember(initial) { mutableStateOf(initial) }
                val suggested = remember(list) { BillSchedule.suggestions(list) }
                val other = list.filter { !it.monthly && it.status == Bill.Status.Active }
                if (suggested.isNotEmpty()) {
                    Group { MenuRow("Suggested", "${suggested.size} recurring payments") { suggestions = true } }
                }
                Heading("This month")
                val hasMonthly = list.any { it.monthly && it.status == Bill.Status.Active }
                if (hasMonthly) {
                    Remote(client, model.refreshId, today, fetch = {
                        val start = today.withDayOfMonth(1).minusDays(7)
                        val read = client.transactions.history(History(start, today))
                        read.fallback?.let { throw Failure(it) }
                        read.value
                    }) { transactions ->
                        val schedule = remember(list, transactions, today) { BillSchedule.statuses(list, transactions, today) }
                        for (group in schedule.groupBy { it.paidBy != null }.toSortedMap()) {
                            if (group.key) Heading("Paid")
                            Records(group.value, "") { entry ->
                                val item = entry.bill
                                val paid = entry.paidBy
                                val caption = when {
                                    paid != null -> "Paid ${paid.date.shortDate()}"
                                    entry.due.isBefore(today) -> "Overdue · ${entry.due.shortDate()}"
                                    entry.due == today -> "Due today"
                                    else -> "Due ${entry.due.shortDate()}"
                                }
                                PriceRow(item.title(), caption, item.amount.show(item.income),
                                    tint = if (paid == null && entry.due < today) Ink.negative else Ink.text) {
                                    picked = item
                                }
                            }
                        }
                    }
                } else Caption("No monthly bills tracked yet.")
                if (other.isNotEmpty()) {
                    Heading("Other schedules")
                    Records(other, "") { bill -> BillRow(bill) { picked = bill } }
                }
                if (suggestions) Sheet("Suggested", { suggestions = false }) {
                    Records(suggested, "No more suggestions.") { bill ->
                        BillRow(bill) { suggestions = false; picked = bill }
                    }
                }
                if (creating) BillEditor(model, client, null, { creating = false }) {
                    list = list + it
                    creating = false
                }
                picked?.let { item ->
                    BillDetails(model, client, item, { picked = null }) { update ->
                        list = if (update == null) list.filterNot { it.id == item.id }
                            else list.map { if (it.id == item.id) update else it }
                        picked = update?.takeIf { it.status == Bill.Status.Active }
                    }
                }
            }
        }
    }
}

@Composable private fun Bill.title() = name.ifBlank { if (income) "Recurring income" else "Recurring payment" }

@Composable
private fun BillRow(bill: Bill, select: () -> Unit) {
    PriceRow(bill.title(), listOfNotNull(bill.account?.name, bill.next.shortDate()).joinToString(" · "),
        bill.amount.show(bill.income), click = select)
}

private enum class BillIntent { Stop, Delete }

@Composable
private fun BillDetails(model: SureModel, client: SureClient, bill: Bill, close: () -> Unit, update: (Bill?) -> Unit) {
    var edit by remember { mutableStateOf(false) }
    var intent by remember { mutableStateOf<BillIntent?>(null) }
    val action = rememberAction()
    val uri = LocalUriHandler.current
    var linkFailure by remember { mutableStateOf(false) }
    if (edit) {
        BillEditor(model, client, bill, { edit = false }) { edit = false; update(it) }
        return
    }
    if (intent != null) {
        val deleting = intent == BillIntent.Delete
        Confirm(if (deleting) "Delete this bill?" else "Stop tracking this bill?",
            if (deleting) "This removes the recurring payment from Sure. Your transactions stay as they are."
            else "Sure will stop tracking this payment. The payment itself will continue.",
            if (deleting) "Delete bill" else "Stop tracking", { intent = null }) {
            intent = null
            action.submit({
                if (deleting) { client.bills.delete(bill.id); null } else client.bills.track(bill, false)
            }, update)
        }
        return
    }
    Sheet(bill.title(), { if (!action.busy) close() }) {
        Figure(bill.amount)
        bill.account?.let { Fact("Account", it.name) }
        Fact("Next expected", bill.next.shortDate())
        Fact("Autopay", if (bill.autopay) "On" else "Off")
        Fact("Occurrences", bill.count.toString())
        bill.notes?.let { PrivateText(it) }
        bill.link?.let { url ->
            TextButton({ try { uri.openUri(url) } catch (_: IllegalArgumentException) { linkFailure = true } }) {
                Text("Open payment link · $url")
            }
            if (linkFailure) Caption("Couldn’t open this link.")
        }
        action.Feedback()
        if (bill.status == Bill.Status.Suggested) {
            MainButton("Track payment", !action.busy) { action.submit({ client.bills.track(bill, true) }, update) }
        } else {
            MainButton("Edit", !action.busy) { edit = true }
            TextButton({ intent = BillIntent.Stop }, enabled = !action.busy) { Text("Stop tracking") }
            TextButton({ intent = BillIntent.Delete }, enabled = !action.busy) { Text("Delete bill", color = Ink.negative) }
        }
    }
}

@Composable
private fun BillEditor(model: SureModel, client: SureClient, bill: Bill?, close: () -> Unit, success: (Bill) -> Unit) {
    val accounts = model.accounts.value.orEmpty().sortedBy { it.name }
    var account by remember { mutableStateOf(accounts.firstOrNull()) }
    var name by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var day by remember { mutableStateOf((bill?.day ?: model.today.dayOfMonth).toString()) }
    var next by remember { mutableStateOf(bill?.next?.toString().orEmpty()) }
    var autopay by remember { mutableStateOf(bill?.autopay ?: false) }
    var url by remember { mutableStateOf(bill?.link.orEmpty()) }
    var notes by remember { mutableStateOf(bill?.notes.orEmpty()) }
    val action = rememberAction()
    Sheet(if (bill == null) "New bill" else "Edit bill", { if (!action.busy) close() }) {
        if (bill == null) {
            Field("Name", name, !action.busy) { name = it }
            Picker("Account", account?.name ?: "Choose", accounts, { it.name }) { account = it }
            Field("Amount (${account?.balance?.currency.orEmpty()})", amount, !action.busy, KeyboardType.Decimal) { amount = it }
        } else {
            Fact(bill.title(), bill.amount.show(), true)
            bill.account?.let { Fact("Account", it.name) }
        }
        Field("Day of month", day, !action.busy, KeyboardType.Number) { day = it }
        SwitchLine("Autopay", autopay) { autopay = it }
        if (bill != null) {
            Field("Next expected (YYYY-MM-DD)", next, !action.busy) { next = it }
            Field("Payment link", url, !action.busy, KeyboardType.Uri) { url = it }
            Field("Notes", notes, !action.busy, multiline = true) { notes = it }
        }
        action.Feedback()
        MainButton("Save bill", !action.busy && (bill != null || (name.isNotBlank() && amount.isNotBlank() && account != null))) {
            action.submit({
                val number = day.toIntOrNull() ?: throw Failure(Problem.InvalidInput)
                if (bill == null) {
                    val selected = account ?: throw Failure(Problem.InvalidInput)
                    client.bills.create(name, selected, Money.entered(amount, selected.balance.currency), number, autopay, model.today)
                } else client.bills.edit(bill, number, enteredDate(next), autopay, url, notes)
            }, success)
        }
    }
}
