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
fun SyncPage(model: SureModel, client: SureClient) {
    var selected by remember { mutableStateOf<Sync?>(null) }
    Column {
        SectionHeader(model, "Sync status")
        Page {
            BankList(client, model.refreshId)
            Remote(client, model.refreshId, fetch = { client.syncHistory() }) { history ->
                history.latest?.let { item ->
                    Heading("Latest sync")
                    Group { MenuRow(item.subject ?: "Sure", "${item.status.prose()} · ${item.created.shortTime()}") { selected = item } }
                }
                Heading("History")
                if (history.total > history.items.size) Caption("Showing the most recent ${history.items.size} of ${history.total}.")
                Records(history.items, "No syncs yet.") { item ->
                    MenuRow(item.subject ?: "Sure", "${item.status.prose()} · ${item.created.shortTime()}") { selected = item }
                }
            }
        }
    }
    selected?.let { item ->
        Sheet(item.subject ?: "Sync", { selected = null }) {
            Fact("Status", item.status.prose())
            Fact("Created", item.created.shortTime())
            item.started?.let { Fact("Started", it.shortTime()) }
            item.finished?.let { Fact("Finished", it.shortTime()) }
            Fact("Child syncs", item.children.toString())
        }
    }
}
