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
fun InvestmentsPage(model: SureModel, client: SureClient, account: Account? = null) {
    var create by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var held by remember(client, model.refreshId) { mutableStateOf(emptySet<String>()) }
    val eligible = model.accounts.value.orEmpty().filter {
        AccountGroup.of(it) == AccountGroup.Investments || it.id in held
    }.filter { account == null || it.id == account.id }.sortedBy { it.name }
    val today = model.today
    val service = client.investments
    val trades = remember(client, account, today) { Resource<List<Trade>>() }
    DisposableEffect(trades) {
        model.visibleDetails.add(trades)
        onDispose { model.visibleDetails.remove(trades) }
    }
    LaunchedEffect(trades, model.refreshId) {
        trades.fetch {
            val entries = service.trades(today, account?.id)
            am.sure.core.session.Read(entries, model.clock.instant())
        }
    }
    Column {
        if (account != null) Header(account.name, model::pop) {
            Action("New trade", Icons.Default.Add, eligible.isNotEmpty()) { create = true }
            Symbol("Refresh", R.drawable.icon_sync) { model.refresh() }
        } else SectionHeader(model, "Investments") {
            Action("New trade", Icons.Default.Add, eligible.isNotEmpty()) { create = true }
        }
        Page {
            Heading("Holdings")
            Remote(client, account, model.refreshId, fetch = { service.holdings(today, account?.id) }) { shares ->
                val groups = remember(shares) { shares.groupBy { it.account } }
                LaunchedEffect(groups) { held = groups.keys.mapTo(mutableSetOf()) { it.id } }
                if (shares.isEmpty()) Caption("No holdings in the last 31 days.")
                groups.forEach { (label, lines) ->
                    val item = model.accounts.value?.firstOrNull { it.id == label.id }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(label.name, style = MaterialTheme.typography.titleMedium)
                            Caption(lines.first().date.shortDate())
                        }
                        if (account == null && item != null) TextButton({ model.push(Screen.InvestmentAccount(item)) }) {
                            Text("Open")
                        }
                    }
                    Records(lines, "") { holding ->
                        PriceRow(holding.security.ticker, holding.security.name, holding.amount) {
                            model.push(Screen.HoldingInfo(holding))
                        }
                    }
                }
            }
            Heading("Trades · Last year")
            trades.Show(model::refresh) { rows ->
                Records(rows, "No trades in the last year.") { trade ->
                    PriceRow(trade.name, "${trade.date.shortDate()} · ${trade.account.name}", trade.amount) { selected = trade.id }
                }
            }
        }
    }
    if (create) TradeEditor(model, service, eligible, null, { create = false }) {
        create = false
        model.refresh()
    }
    trades.value?.firstOrNull { it.id == selected }?.let { trade ->
        TradeDetails(model, service, trade, { selected = null }) { saved ->
            // Publish only the confirmed update. Keep it visible if the subsequent list read fails.
            selected = saved?.id
            trades.modify { rows ->
                rows.mapNotNull { if (it.id == trade.id) saved else it }
                    .sortedWith(compareByDescending<Trade> { it.date }.thenByDescending { it.id })
            }
            model.refresh()
        }
    }
}

@Composable
fun HoldingInfo(model: SureModel, client: SureClient, holding: Holding) {
    val id = holding.security.id
    Column {
        Header(holding.security.ticker, model::pop)
        Page {
            Panel {
                Caption(holding.account.name)
                Text(holding.amount, Modifier.amountPrivacy(), style = MaterialTheme.typography.headlineMedium)
                Fact("Shares", holding.quantity.stripTrailingZeros().toPlainString(), amount = true)
                Fact("Price", holding.price, amount = true)
                holding.averageCost?.let { Fact("Average cost", it, amount = true) }
                Fact("As of", holding.date.shortDate())
            }
            Heading("Price · 90 days")
            Remote(client, id, model.refreshId, fetch = { client.investments.prices(id, model.today) }) { prices ->
                if (prices.isEmpty()) Caption("No prices in the last 90 days.")
                else Panel {
                    val latest = prices.last()
                    Fact(latest.date.shortDate(), latest.value.show(), amount = true)
                    TrendPlot(prices.map { PlotPoint(it.date, it.value) })
                    if (latest.provisional) Caption("The latest price is provisional.")
                }
            }
            Heading("Security")
            Remote(client, id, model.refreshId, fetch = { client.investments.security(id) }) { security ->
                Panel {
                    security.name?.let { Text(it, style = MaterialTheme.typography.titleLarge) }
                    Fact("Ticker", security.ticker)
                    security.kind?.let { Fact("Type", it.prose()) }
                    security.exchange?.let { Fact("Exchange", it) }
                    security.country?.let { Fact("Country", it) }
                    security.firstPrice?.let { Fact("First price", it.shortDate()) }
                    security.website?.let { Fact("Website", it) }
                    if (security.offline) Caption("Prices are recorded manually.")
                }
            }
        }
    }
}

@Composable
private fun TradeDetails(model: SureModel, service: Investments, trade: Trade, close: () -> Unit, update: (Trade?) -> Unit) {
    val action = rememberAction()
    var edit by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    when {
        edit -> TradeEditor(model, service, emptyList(), trade, { edit = false }) { edit = false; update(it) }
        delete -> Confirm("Delete this trade?", "Sure will remove this trade from ${trade.account.name}. This cannot be undone.",
            "Delete trade", { delete = false }) {
            delete = false
            action.submit({ service.delete(trade.id) }) { update(null) }
        }
        else -> Sheet(trade.name, { if (!action.busy) close() }) {
            Text(trade.amount, Modifier.amountPrivacy(), style = MaterialTheme.typography.headlineMedium)
            Fact("Account", trade.account.name)
            trade.security?.let { Fact("Ticker", it.ticker) }
            Fact("Activity", trade.activity?.takeIf { it.isNotBlank() }?.prose() ?: trade.side.name)
            Fact("Shares", trade.quantity.toPlainString(), amount = true)
            Fact("Price", trade.price, amount = true)
            Fact("Date", trade.date.shortDate())
            trade.category?.let { Fact("Category", it) }
            trade.notes?.let { PrivateText(it) }
            action.Feedback()
            MainButton("Edit trade", !action.busy) { edit = true }
            TextButton({ delete = true }, enabled = !action.busy) { Text("Delete trade", color = Ink.negative) }
        }
    }
}

@Composable
private fun TradeEditor(model: SureModel, service: Investments, accounts: List<Account>, trade: Trade?,
                        close: () -> Unit, success: (Trade?) -> Unit) {
    val action = rememberAction()
    var account by remember { mutableStateOf(accounts.singleOrNull()) }
    var security by remember { mutableStateOf<Security?>(null) }
    var ticker by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(trade?.date ?: model.today) }
    var notes by remember { mutableStateOf(trade?.notes.orEmpty()) }
    var terms by remember { mutableStateOf(trade == null) }
    var side by remember { mutableStateOf(trade?.side ?: Side.Buy) }
    var quantity by remember { mutableStateOf(trade?.quantity?.abs()?.toPlainString().orEmpty()) }
    var price by remember { mutableStateOf("") }
    Sheet(if (trade == null) "New trade" else "Edit trade", { if (!action.busy) close() }) {
        if (trade == null) {
            Picker("Account", account?.name.orEmpty(), accounts, { it.name }) { account = it }
            Remote(service, fetch = { service.securities() }) { options ->
                if (options.isNotEmpty()) Picker("Security", security?.ticker ?: "Use ticker", options,
                    { listOfNotNull(it.ticker, it.name).joinToString(" · ") }, "Use ticker", { security = null }) {
                    security = it
                }
            }
            if (security == null) Field("Ticker", ticker, !action.busy) { ticker = it }
        } else {
            Fact(trade.name, trade.amount, amount = true)
            Field("Notes", notes, !action.busy, multiline = true) { notes = it }
            SwitchLine("Change trade terms", terms) { terms = it }
        }
        DateField("Date", date, !action.busy) { date = it }
        if (terms) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Side.entries.forEach { item -> FilterChip(item == side, { side = item }, { Text(item.name) }) }
            }
            Field("Shares", quantity, !action.busy, KeyboardType.Decimal) { quantity = it }
            trade?.let { Fact("Current price", it.price, amount = true) }
            Field("Price per share", price, !action.busy, KeyboardType.Decimal) { price = it }
        }
        action.Feedback()
        val ready = (trade != null || account != null && (security != null || ticker.isNotBlank())) &&
            (!terms || quantity.isNotBlank() && price.isNotBlank())
        MainButton("Save trade", !action.busy && ready) {
            action.submit({
                val values = if (terms) Terms(side, enteredDecimal(quantity), enteredDecimal(price)) else null
                val day = date
                if (trade == null) {
                    val selected = account ?: throw Failure(Problem.InvalidInput)
                    service.create(selected.id, day, values ?: throw Failure(Problem.InvalidInput),
                        ticker.takeIf { security == null }, security?.id)
                    null
                } else service.edit(trade.id, day, notes, values)
            }, success)
        }
    }
}
