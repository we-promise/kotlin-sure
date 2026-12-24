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

@Composable
fun AccountsPage(model: SureModel, client: SureClient) {
    Column {
        SectionHeader(model, "Accounts")
        Page {
            var banks by remember(client, model.refreshId) { mutableStateOf(emptyList<Bank>()) }
            model.accounts.Show(model::refresh) { accounts ->
                if (accounts.isEmpty()) Caption("No accounts yet.")
                for ((type, group) in accounts.groupBy(AccountGroup::of).toSortedMap()) {
                    val subtotal = AccountGroup.subtotal(group)
                    TitledActions(title = { Heading(if (type == AccountGroup.Credit) "Credit cards" else type.name) }) {
                        subtotal?.let { Text(it.show(), Modifier.amountPrivacy(), style = MaterialTheme.typography.titleMedium) }
                    }
                    Records(group, "", 68) { account ->
                        val sync = Bank.lastSync(account.id, banks)?.shortTime()
                        val caption = listOfNotNull(account.institution, sync).joinToString(" · ")
                        PriceRow(account.name, caption, account.shownBalance.show(),
                            when (type) {
                                AccountGroup.Cash -> R.drawable.icon_bank
                                AccountGroup.Credit -> R.drawable.icon_card
                                AccountGroup.Investments -> R.drawable.icon_invest
                                AccountGroup.Property -> R.drawable.tab_home
                            }) {
                            model.showHistory(account)
                        }
                    }
                }
            }
            BankList(client, model.refreshId) { banks = it }
        }
    }
}

@Composable
fun BankList(client: SureClient, refreshId: Int, onLoad: (List<Bank>) -> Unit = {}) {
    Remote(client, refreshId, fetch = {
        try { client.banks() } catch (error: Failure) {
            if (error.problem == Problem.Scope || error.problem == Problem.Unavailable) null else throw error
        }
    }) { value ->
        if (!value.isNullOrEmpty()) {
            LaunchedEffect(value) { onLoad(value) }
            Heading("Bank connections")
            Records(value, "") { bank ->
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Fact(bank.name, when (bank.status) {
                        Bank.Health.Healthy -> "Connected"
                        Bank.Health.Syncing -> "Syncing"
                        Bank.Health.Reconnect -> "Reconnect on the web"
                        Bank.Health.Failed -> "Sync failed"
                    }, color = if (bank.status == Bank.Health.Failed) Ink.negative else Ink.text)
                    Caption("${bank.linked} linked · ${bank.synced?.shortTime() ?: "Never synced"}")
                }
            }
        }
    }
}

@Composable
fun AccountValues(model: SureModel, client: SureClient, account: Account) {
    var duration by remember { mutableIntStateOf(90) }
    var edit by remember { mutableStateOf<Valuation?>(null) }
    var editing by remember { mutableStateOf(false) }
    val today = model.today
    val days = duration
    val balances = model.liveDetail(client, account, today, days) {
        client.balances(account, today.minusDays(days - 1L), today).map { row ->
            val shown = if (account.liability) row.amount.copy(amount = row.amount.amount.negate()) else row.amount
            PlotPoint(row.date, shown)
        }
    }
    val valuations = model.liveDetail(client, account) { client.valuations(account.id) }
    Column {
        Header("Balance history", model::pop) {
            Action("Record a value", Icons.Default.Add) { edit = null; editing = true }
        }
        Page {
            val current = model.accounts.value?.firstOrNull { it.id == account.id } ?: account
            Panel {
                Caption(current.name)
                val latest = balances.value?.lastOrNull()
                if (latest != null) {
                    Figure(latest.value)
                    Caption("On ${latest.date.shortDate()}")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 90, 365).forEach { days ->
                        FilterChip(duration == days, { duration = days }, { Text(if (days == 365) "1 year" else "$days days") })
                    }
                }
                balances.Show(model::refresh) { series ->
                    if (series.isEmpty()) Caption("No balances for these dates.")
                    else {
                        TrendPlot(series)
                        Fact("High", series.maxBy { it.value.amount }.value.show(), amount = true)
                        Fact("Low", series.minBy { it.value.amount }.value.show(), amount = true)
                        Fact("Change", (series.last().value - series.first().value).show(true), amount = true)
                    }
                }
            }
            Heading("Recorded values")
            valuations.Show(model::refresh) { rows ->
                Records(rows, "No recorded values yet.") { item ->
                    PriceRow(item.date.shortDate(), item.notes ?: item.kind.prose(),
                        item.value?.let { Money(it, item.currency).show() } ?: item.display) {
                        edit = item
                        editing = true
                    }
                }
            }
        }
    }
    if (editing) ValueEditor(model, client, account, edit, { editing = false }) { confirmed ->
        valuations.modify { prior ->
            (prior.filterNot { it.id == confirmed.id || it.id == edit?.id } + confirmed)
                .sortedByDescending { it.date }
        }
        editing = false
        model.refresh()
    }
}

@Composable
private fun ValueEditor(
    model: SureModel, client: SureClient, account: Account, saved: Valuation?,
    close: () -> Unit, confirm: (Valuation) -> Unit,
) {
    val action = rememberAction()
    var amount by remember { mutableStateOf(saved?.value?.toPlainString().orEmpty()) }
    var date by remember { mutableStateOf(saved?.date ?: model.today) }
    var notes by remember { mutableStateOf(saved?.notes.orEmpty()) }
    Sheet(if (saved == null) "Record a value" else "Edit recorded value", { if (!action.busy) close() }) {
        Fact("Account", account.name)
        if (saved != null && saved.value == null) Fact("Recorded value", saved.display, amount = true)
        Field("Value (${account.balance.currency})", amount, !action.busy, KeyboardType.Decimal) { amount = it }
        // Many Android decimal keyboards have no minus key.
        SwitchLine("Negative value", amount.trimStart().startsWith('-') || amount.trimStart().startsWith('−'), enabled = !action.busy) { negative ->
            amount = (if (negative) "-" else "") + amount.trimStart().trimStart('-', '−')
        }
        DateField("Date", date, !action.busy) { date = it }
        Field("Notes", notes, !action.busy, multiline = true) { notes = it }
        action.Feedback()
        MainButton("Save", !action.busy && amount.isNotBlank()) {
            action.submit({
                client.saveValue(account, date, enteredDecimal(amount, signed = true), notes, saved?.id)
            }, confirm)
        }
    }
}
