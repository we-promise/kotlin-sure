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
    Column {
        SectionHeader(model, "Bills") {
            Action("New bill", Icons.Default.Add) { creating = true }
        }
        Page {
            Remote(client, model.refreshId, fetch = { client.bills.list() }) { initial ->
                var list by remember(initial) { mutableStateOf(initial) }
                var picked by remember { mutableStateOf<Bill?>(null) }
                var suggestions by remember { mutableStateOf(false) }
                val today = model.today
                val suggested = remember(list) { BillSchedule.suggestions(list) }
                val active = list.filter { it.status == Bill.Status.Active }
                val monthly = active.filter { it.monthly }
                val other = active.filterNot { it.monthly }
                // An empty completed history is authoritative. An unavailable one is not.
                // Keep a successful bill edit even when its first payment check fails.
                val check = rememberAction()
                var payments by remember(today) { mutableStateOf<List<Transaction>?>(null) }
                fun checkPayments() = check.submit({
                    val start = today.withDayOfMonth(1).minusDays(7)
                    val read = client.transactions.history(History(start, today))
                    read.fallback?.let { throw Failure(it) }
                    read.value
                }) { payments = it }
                LaunchedEffect(monthly.isNotEmpty(), today) {
                    if (monthly.isNotEmpty() && payments == null) checkPayments()
                }
                val month = remember(list, payments, today) {
                    payments?.let { MonthlyBills(BillSchedule.statuses(list, it, today)) }
                }
                when {
                    monthly.isEmpty() -> Caption("No monthly bills tracked yet.")
                    month != null -> MonthlySummary(month, today) { picked = it }
                    check.problem != null -> {
                        Heading("Payment status unavailable")
                        Notice(requireNotNull(check.problem), ::checkPayments)
                        Records(monthly, "") { item -> BillRow(item) { picked = item } }
                    }
                    else -> Loading()
                }
                if (other.isNotEmpty()) {
                    Heading("Other schedules")
                    Records(other, "") { bill -> BillRow(bill) { picked = bill } }
                }
                if (suggested.isNotEmpty()) {
                    Group {
                        MenuRow("Suggested", if (suggested.size == 1) "1 recurring payment"
                            else "${suggested.size} recurring payments") { suggestions = true }
                    }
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
                    val status = month?.entries?.singleOrNull { it.bill.id == item.id }
                    BillDetails(model, client, item, status, { picked = null }) { update ->
                        list = if (update == null) list.filterNot { it.id == item.id }
                            else list.map { if (it.id == item.id) update else it }
                        picked = update?.takeIf { it.status == Bill.Status.Active }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlySummary(month: MonthlyBills, today: LocalDate, select: (Bill) -> Unit) {
    if (month.toPay.isNotEmpty() || month.paidSoFar.isNotEmpty()) {
        Panel {
            val name = today.month.getDisplayName(java.time.format.TextStyle.FULL, locale())
            Caption("Still to pay in $name")
            if (month.toPay.isEmpty()) Text("Every bill is paid", style = MaterialTheme.typography.titleLarge)
            month.toPay.forEach { Figure(it) }
            if (month.paidSoFar.isNotEmpty()) {
                RuleLine(0)
                val region = locale()
                Fact("Paid so far", month.paidSoFar.joinToString(" + ") { it.formatted(region) }, amount = true)
            }
        }
    }
    fun BillStatus.late() = paidBy == null && due < today
    for ((title, rows) in listOf("Coming up" to month.upcoming, "Paid" to month.paid, "Money coming in" to month.incoming)) {
        if (rows.isEmpty()) continue
        Heading(title)
        Records(rows, "") { entry ->
            val bill = entry.bill
            val tint = when {
                entry.late() && !bill.income -> Ink.negative
                bill.income -> Ink.positive
                else -> Ink.text
            }
            PriceRow(bill.title(), entry.description(today), entry.amount.show(bill.income), tint = tint) {
                select(bill)
            }
        }
    }
}

@Composable
private fun BillStatus.description(today: LocalDate): String {
    val verb = if (bill.income) "Expected" else "Due"
    val paid = paidBy
    return when {
        paid != null -> (if (bill.income) "Arrived " else "Paid ") + paid.date.shortDate()
        due < today -> if (bill.income) "Not seen yet · ${due.shortDate()}" else "Overdue · ${due.shortDate()}"
        due == today -> "$verb today"
        due == today.plusDays(1) -> "$verb tomorrow"
        else -> "$verb ${due.shortDate()}"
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
private fun BillDetails(model: SureModel, client: SureClient, bill: Bill, status: BillStatus?, close: () -> Unit, update: (Bill?) -> Unit) {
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
        Figure(status?.amount ?: bill.amount)
        status?.let { Caption(it.description(model.today)) }
        bill.account?.let { Fact(if (bill.income) "Arrives in" else "Paid from", it.name) }
        if (bill.monthly) Fact("Repeats", "Every month on day ${bill.day}")
        Fact("Next expected", bill.next.shortDate())
        if (!bill.income) Fact("Autopay", if (bill.autopay) "On" else "Off")
        if (bill.low != bill.high) {
            val lower = Money(bill.low, bill.amount.currency).show()
            val upper = Money(bill.high, bill.amount.currency).show()
            Fact("Usually", "$lower to $upper", amount = true)
        }
        Fact("Occurrences", bill.count.toString())
        bill.notes?.let { PrivateText(it) }
        status?.paidBy?.let { payment ->
            Heading(if (bill.income) "This month’s deposit" else "This month’s payment")
            Group { EntryRow(model, client, payment, showDate = true) {
                close()
                model.push(Screen.Detail(payment))
            } }
        }
        bill.link?.takeIf { status?.paidBy == null && (!bill.monthly || status != null) }?.let { url ->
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
    var next by remember { mutableStateOf(bill?.next ?: model.today) }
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
            Fact(bill.title(), bill.amount.show(), amount = true)
            bill.account?.let { Fact("Account", it.name) }
        }
        if (bill?.monthly != false) Field("Day of month", day, !action.busy, KeyboardType.Number) {
            day = it
            val number = it.toIntOrNull()
            if (bill != null && number != null && number in 1..31) {
                next = if (number == bill.day) bill.next else BillSchedule.cycle(number, model.today).second
            }
        }
        if (bill?.income != true) SwitchLine("Autopay", autopay) { if (!action.busy) autopay = it }
        if (bill != null) {
            DateField("Next expected", next, !action.busy) { next = it }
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
                } else client.bills.edit(bill, number, next, autopay, url, notes)
            }, success)
        }
    }
}
