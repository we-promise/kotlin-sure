package am.sure.insights.ui

import am.sure.core.api.SureClient
import am.sure.core.api.Transfer
import am.sure.core.api.transfers
import am.sure.insights.R
import am.sure.insights.design.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

@Composable
fun TransfersPage(model: SureModel, client: SureClient) {
    var selected by remember(client, model.refreshId) { mutableStateOf<Transfer?>(null) }
    Column {
        SectionHeader(model, "Transfers")
        Page {
            Remote(client, model.refreshId, fetch = { client.transferGroups() }) { groups ->
                if (groups.isEmpty()) Caption("No transfers here.")
                groups.forEach { (heading, records) ->
                    Heading(heading)
                    Records(records, "", inset = 68) { item ->
                        TransferRow(item) { selected = item }
                    }
                }
                if (groups.any { (_, rows) -> rows.first().status != "confirmed" }) {
                    Caption("Confirm or change these in Sure on the web.")
                }
            }
        }
    }
    selected?.let { transfer ->
        Sheet(transfer.title(), { selected = null }) {
            Fact("Status", transfer.status.prose())
            transfer.amount?.let { Fact("Amount", it.show(), amount = true) }
            listOf("From" to transfer.outflow, "To" to transfer.inflow).forEach { (title, side) ->
                Heading(title)
                Fact(side.account.name, side.money.show(), amount = true)
                Fact(side.name, side.date.shortDate())
            }
            transfer.notes?.let { PrivateText(it) }
        }
    }
}

private suspend fun SureClient.transferGroups() = coroutineScope {
    val rejected = async { transfers(rejected = true) }
    val matched = transfers()
    val byDate = compareByDescending<Transfer> { it.date ?: it.outflow.date }.thenBy { it.id }
    listOf(
        "Waiting for review" to matched.filter { it.status == "pending" }.sortedWith(byDate),
        "Transfers" to matched.filter { it.status == "confirmed" }.sortedWith(byDate),
        "Marked as not a transfer" to rejected.await().sortedWith(byDate),
    ).filter { it.second.isNotEmpty() }
}

private fun Transfer.title() = when {
    status == "rejected" -> "Not a transfer"
    kind == "liability_payment" -> "Card payment"
    kind == "loan_payment" -> "Loan payment"
    else -> "Transfer"
}

@Composable
private fun TransferRow(item: Transfer, open: () -> Unit) {
    val amount = item.amount ?: item.outflow.money.let { it.copy(amount = it.amount.abs()) }
    val formatted = amount.show()
    val stacked = LocalDensity.current.fontScale > 1.35f || formatted.length > 14
    val caption = listOfNotNull((item.date ?: item.outflow.date).shortDate(),
        item.kind?.let { item.title() }).joinToString(" · ")
    val note = if (item.status == "rejected") item.outflow.name else item.notes
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open)
        .heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile(R.drawable.icon_transfer, round = true)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("${item.outflow.account.name} to ${item.inflow.account.name}", style = MaterialTheme.typography.titleMedium)
            Caption(caption)
            if (!note.isNullOrBlank()) PrivateText(note)
            if (stacked) Text(formatted, Modifier.amountPrivacy(), style = MaterialTheme.typography.labelLarge)
        }
        if (!stacked) Text(formatted, Modifier.amountPrivacy(), style = MaterialTheme.typography.labelLarge)
    }
}
