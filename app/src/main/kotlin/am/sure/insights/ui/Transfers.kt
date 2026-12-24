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
fun TransfersPage(model: SureModel, client: SureClient) {
    var rejected by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Transfer?>(null) }
    Column {
        SectionHeader(model, "Transfers")
        Page {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!rejected, { rejected = false }, { Text("Transfers") })
                FilterChip(rejected, { rejected = true }, { Text("Rejected") })
            }
            Remote(client, model.refreshId, rejected, fetch = {
                client.transfers(rejected).sortedByDescending { it.date ?: it.outflow.date }
            }) { rows ->
                Records(rows, "No transfers here.") { item ->
                    val title = "${item.outflow.account.name} → ${item.inflow.account.name}"
                    val caption = "${(item.date ?: item.outflow.date).shortDate()} · ${item.status.prose()}"
                    PriceRow(title, caption, (item.amount ?: item.outflow.money).show()) { selected = item }
                }
            }
        }
    }
    selected?.let { transfer ->
        Sheet(transfer.kind?.prose() ?: "Transfer", { selected = null }) {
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
