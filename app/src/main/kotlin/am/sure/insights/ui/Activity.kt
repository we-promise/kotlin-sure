package am.sure.insights.ui

import am.sure.core.api.SureClient
import am.sure.core.domain.*
import am.sure.insights.R
import am.sure.core.reporting.HistoryScope
import am.sure.insights.design.*
import am.sure.insights.platform.MerchantImages
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

val LocalImages = staticCompositionLocalOf<MerchantImages?> { null }

@Composable
fun ActivityList(model: SureModel, client: SureClient, history: Screen.HistoryList? = null, picked: Transaction? = null) {
    val account = history?.account?.let { original ->
        model.accounts.value?.firstOrNull { it.id == original.id } ?: original
    }
    val resource = if (history == null) model.activity else model.history(account)
    ReportHistoryFailure(model, resource, when {
        account != null -> HistoryScope.Account
        history != null -> HistoryScope.Recent
        else -> HistoryScope.Activity
    })
    val title = when {
        account != null -> account.name
        history != null -> "Recent activity"
        else -> "Activity"
    }
    val filters = model.filters(history)
    Column(Modifier.fillMaxSize()) {
        Header(title, if (history != null) model::pop else null) {
            Action("Search transactions", Icons.Default.Search) {
                filters.searching = !filters.searching
                if (!filters.searching) filters.query = ""
            }
            Box {
                var show by remember { mutableStateOf(false) }
                Symbol("Filter transactions", R.drawable.filter) { show = true }
                DropdownMenu(show, { show = false }) {
                    listOf(null, Nature.Income, Nature.Expense).forEach { option ->
                        val label = when (option) { Nature.Income -> "Income"; Nature.Expense -> "Expenses"; null -> "All" }
                        DropdownMenuItem(text = { Text(label) }, onClick = { filters.type = option; show = false },
                            trailingIcon = { if (filters.type == option) Icon(Icons.Default.Check, null) })
                    }
                }
            }
            Action("New transaction", Icons.Default.Add) { model.push(Screen.Editor(null, account?.id)) }
        }
        if (filters.searching) Box(Modifier.padding(horizontal = 16.dp)) {
            Field("Search by name, merchant or category", filters.query) { filters.query = it }
        }
        if (account != null) {
            TitledActions(Modifier.padding(horizontal = 16.dp), title = {
                Text(account.shownBalance.show(), Modifier.amountPrivacy(), style = MaterialTheme.typography.titleLarge)
            }) {
                TextButton(onClick = { model.push(Screen.AccountValues(account)) }) { Text("Balance history") }
            }
        }
        resource.Show(model::refresh) { transactions ->
            val matches = remember(transactions, filters.type, filters.query) { filters.apply(transactions) }
            val selected = matches.firstOrNull { it.id == picked?.id } ?: matches.firstOrNull()
            val split = LocalWide.current && selected != null
            val days = if (history != null && account == null) 7 else 31
            val coverage = resource.data?.coverage
            val interval = if (coverage?.end != null && coverage.end != model.today) {
                coverage.start?.shortDate().orEmpty() + " – " + coverage.end?.shortDate().orEmpty()
            } else "Last $days days"
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f)) {
                    Caption("$interval · ${matches.size}" + (filters.type?.let { " · ${it.name}" } ?: ""),
                        Modifier.padding(horizontal = 16.dp, vertical = 9.dp))
                    if (matches.isEmpty()) Caption(if (transactions.isEmpty()) "No transactions in this period." else "No matches.",
                        Modifier.padding(16.dp))
                    val date = DateTimeFormatter.ofPattern("EEEE, MMM d", locale())
                    val groups = remember(matches) { matches.groupBy { it.date } }
                    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                        groups.forEach { (day, rows) ->
                            item(key = day.toString()) {
                                Caption(date.format(day), Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                                    .background(Ink.card).padding(start = 16.dp, top = 14.dp, bottom = 4.dp))
                            }
                            itemsIndexed(rows, key = { _, it -> it.id }) { i, entry ->
                                val last = i == rows.lastIndex
                                Column(Modifier.then(if (last) Modifier.padding(bottom = 14.dp)
                                    .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)) else Modifier)
                                    .background(Ink.card)) {
                                    if (i > 0) RuleLine(68)
                                    EntryRow(model, client, entry, selected = split && selected?.id == entry.id) {
                                        if (picked != null) model.pop()
                                        model.push(Screen.Detail(entry))
                                    }
                                }
                            }
                        }
                    }
                }
                if (split) {
                    Column(Modifier.weight(1f)) {
                        key(selected.id) { TransactionDetail(model, client, selected, transactions, true) }
                    }
                }
            }
        }
    }
}

class ActivityFilter {
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)
    var type by mutableStateOf<Nature?>(null)
    fun apply(records: List<Transaction>) = records.filter { entry ->
        (type == null || entry.nature == type) &&
            (query.isBlank() || listOfNotNull(entry.name, entry.merchant?.name, entry.category?.name)
                .any { it.contains(query.trim(), ignoreCase = true) })
    }
}

@Composable
fun CategoryTile(category: Label?, merchant: Label? = null) {
    val images = LocalImages.current
    val bitmap = key(images, merchant?.id, merchant?.logo) {
        produceState(merchant?.let { images?.cached(it) }) {
            value = merchant?.let { images?.image(it) }
        }.value
    }
    if (bitmap != null) {
        Image(bitmap.asImageBitmap(), null, Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)))
        return
    }
    val name = (category?.icon.orEmpty() + " " + category?.name.orEmpty()).lowercase()
    val (icon, tint) = when {
        "shopping-cart" in name || "grocer" in name -> R.drawable.icon_cart to Color(0xff256ba4)
        "home" in name || "housing" in name || "rent" in name -> R.drawable.tab_home to Color(0xffa87414)
        "food" in name || "dining" in name || "eating" in name -> R.drawable.icon_dining to Color(0xff128c77)
        "train" in name || "trans" in name || "auto" in name -> R.drawable.icon_car to Color(0xff1481a7)
        "income" in name || "pay" in name || "salary" in name -> R.drawable.icon_cash to Color(0xff3b8c30)
        "shop" in name -> R.drawable.icon_bag to Color(0xffac4284)
        "interest" in name -> R.drawable.icon_percent to Color(0xff458833)
        "invest" in name -> R.drawable.icon_invest to Color(0xff6755ab)
        else -> R.drawable.icon_card to Color(0xff657489)
    }
    val color = categoryColor(category?.color, tint)
    Tile(icon, color = if (LocalDark.current) androidx.compose.ui.graphics.lerp(color, Color.White, .35f)
        else androidx.compose.ui.graphics.lerp(color, Color.Black, .18f))
}

@Composable
fun EntryRow(
    model: SureModel, client: SureClient, entry: Transaction, selected: Boolean = false,
    showDate: Boolean = false, click: () -> Unit,
) {
    var move by remember { mutableStateOf(false) }
    val income = entry.nature == Nature.Income
    val detail = entry.category?.name ?: "Uncategorized"
    val date = DateTimeFormatter.ofPattern("MMM d", locale())
    Row(Modifier.fillMaxWidth().background(if (selected) Ink.track else Ink.card)
        .combinedClickable(role = Role.Button, onClick = click, onLongClickLabel = "Change category",
            onLongClick = { move = true }).padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
        CategoryTile(entry.category, entry.merchant)
        val stacked = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.45f
        val price = entry.money.show(income)
        val tint = if (income) Ink.positive else Ink.text
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (showDate) detail + " · " + date.format(entry.date) else detail,
                color = Ink.muted, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (stacked) Text(price, Modifier.amountPrivacy(), color = tint, style = MaterialTheme.typography.titleMedium)
        }
        if (!stacked) Text(price, Modifier.widthIn(max = 146.dp).amountPrivacy(), color = tint,
            style = MaterialTheme.typography.titleMedium)
    }
    if (move) MoveSheet(model, client, entry) { move = false }
}

@Composable
fun TransactionDetail(
    model: SureModel, client: SureClient, entry: Transaction,
    siblings: List<Transaction>, embedded: Boolean = false,
) {
    var move by remember { mutableStateOf(false) }
    var merchant by remember { mutableStateOf(false) }
    var tags by remember { mutableStateOf(false) }
    val income = entry.nature == Nature.Income
    Column {
        Header("Transaction", if (embedded) null else model::pop) {
            Action("Edit transaction", Icons.Default.Edit) { model.push(Screen.Editor(entry)) }
        }
        Page {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CategoryTile(entry.category, entry.merchant)
                    Column {
                        Text(entry.name, style = MaterialTheme.typography.titleMedium)
                        Caption(if (income) "Money in" else "Money out")
                    }
                }
                Figure(entry.money, color = if (income) Ink.positive else Ink.text)
            }
            Panel {
                Fact("Date", DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale()).format(entry.date))
                RuleLine(0)
                Fact("Account", entry.account.name)
                RuleLine(0)
                ChoiceFact("Category", entry.category?.name ?: "Uncategorized") { move = true }
                RuleLine(0)
                ChoiceFact("Merchant", entry.merchant?.name ?: "None") { merchant = true }
                RuleLine(0)
                ChoiceFact("Tags", entry.tags.joinToString { it.name }.ifEmpty { "None" }) { tags = true }
                RuleLine(0)
                Fact("From", entry.source?.ifBlank { null } ?: "Sure")
            }
            entry.notes?.takeIf { it.isNotBlank() }?.let { Heading("Notes"); Panel { PrivateText(it) } }
            val related = siblings.filter {
                it.id != entry.id && if (entry.merchant != null) it.merchant?.id == entry.merchant?.id else it.name == entry.name
            }.take(5)
            if (related.isNotEmpty()) {
                Heading("Also at " + (entry.merchant?.name ?: entry.name))
                Group {
                    related.forEach { row ->
                        EntryRow(model, client, row, showDate = true) { model.push(Screen.Detail(row)) }
                    }
                }
            }
        }
    }
    if (move) MoveSheet(model, client, entry) { move = false }
    if (merchant) MerchantSheet(model, client, entry) { merchant = false }
    if (tags) TagsSheet(model, client, entry) { tags = false }
}

@Composable
private fun ChoiceFact(name: String, value: String, select: () -> Unit) {
    Fact(name, value, modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Change " + name.lowercase(),
        onClick = select).heightIn(min = 48.dp))
}

@Composable
private fun MerchantSheet(model: SureModel, client: SureClient, entry: Transaction, close: () -> Unit) {
    val action = rememberAction()
    var query by remember { mutableStateOf("") }
    Sheet("Change merchant", { if (!action.busy) close() }) {
        Field("Search merchants", query, !action.busy) { query = it }
        action.Feedback()
        Remote(client, fetch = { client.transactions.merchants() }) { choices ->
            val rows = choices.filter { it.name.contains(query.trim(), ignoreCase = true) }
            Records(rows, "No matching merchants.") { row ->
                MenuRow(row.name, selected = row.id == entry.merchant?.id, enabled = !action.busy) {
                    action.submit({ client.transactions.assignMerchant(entry.id, row.id) }) {
                        model.changed(entry.id, it)
                        close()
                    }
                }
            }
        }
    }
}

@Composable
private fun TagsSheet(model: SureModel, client: SureClient, entry: Transaction, close: () -> Unit) {
    val action = rememberAction()
    var selected by remember(entry) { mutableStateOf(entry.tags.map { it.id }.toSet()) }
    Sheet("Change tags", { if (!action.busy) close() }) {
        action.Feedback()
        Remote(client, fetch = { client.transactions.tags() }) { choices ->
            val rows = (choices + entry.tags).distinctBy { it.id }.sortedBy { it.name.lowercase() }
            if (rows.isEmpty()) Caption("Create a tag in More.")
            rows.forEach { tag ->
                SwitchLine(tag.name, tag.id in selected) { checked ->
                    if (!action.busy) selected = if (checked) selected + tag.id else selected - tag.id
                }
            }
            MainButton("Save tags", enabled = !action.busy && rows.isNotEmpty()) {
                val chosen = selected
                action.submit({ client.transactions.assignTags(entry.id, chosen) }) {
                    model.changed(entry.id, it)
                    close()
                }
            }
        }
    }
}

@Composable
private fun MoveSheet(model: SureModel, client: SureClient, entry: Transaction, close: () -> Unit) {
    val action = rememberAction()
    var query by remember { mutableStateOf("") }
    fun move(id: String?) = action.submit({ client.transactions.move(entry.id, id) }) {
        model.changed(entry.id, it)
        close()
    }
    Sheet("Change category", { if (!action.busy) close() }) {
        Field("Search categories", query) { query = it }
        action.Feedback()
        Remote(client, fetch = { client.transactions.categories() }) { categories ->
            MenuRow("Uncategorized", selected = entry.category == null) { move(null) }
            categories.filter { it.name.contains(query, ignoreCase = true) }.forEach { category ->
                MenuRow(category.name, selected = category.id == entry.category?.id) { move(category.id) }
            }
            if (query.isNotBlank()) MainButton("Create “$query”", !action.busy) {
                action.submit({
                    val category = client.transactions.addCategory(query)
                    client.transactions.move(entry.id, category.id)
                }) { model.changed(entry.id, it); close() }
            }
        }
    }
}
