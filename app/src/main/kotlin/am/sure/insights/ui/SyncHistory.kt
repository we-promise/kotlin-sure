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
    var selected by remember(client, model.refreshId) { mutableStateOf<Sync?>(null) }
    val now = model.clock.millis()
    Column {
        SectionHeader(model, "Sync status")
        Page {
            BankList(client, model.refreshId)
            Remote(client, model.refreshId, fetch = { client.syncHistory() }) { history ->
                history.latest?.let { item ->
                    Heading("Latest sync")
                    Group { MenuRow(item.subject ?: "Sure", item.summary(now)) { selected = item } }
                }
                Heading("History")
                if (history.total > history.items.size) Caption("Sure has kept ${history.total} syncs. Only the latest page is shown.")
                Records(history.recent, "No syncs yet.") { item ->
                    MenuRow(item.subject ?: "Sure", item.summary(now)) { selected = item }
                }
            }
            Caption("Sure syncs automatically. To start a sync or reconnect a bank, use Sure on the web.")
        }
    }
    selected?.let { item ->
        Sheet(item.subject ?: "Sync", { selected = null }) {
            Fact("Status", item.status.name)
            Fact("Created", item.created.shortTime())
            item.started?.let { Fact("Started", it.shortTime()) }
            item.finished?.let { Fact("Finished", it.shortTime()) }
            Fact("Child syncs", item.children.toString())
        }
    }
}

private fun Sync.summary(now: Long): String {
    fun ago(time: java.time.Instant): String {
        val millis = time.toEpochMilli()
        if (now - millis < 60_000L) return "just now"
        return android.text.format.DateUtils.getRelativeTimeSpanString(millis, now, 60_000L).toString()
    }
    return when (status) {
        Sync.State.Pending -> "Waiting to start"
        Sync.State.Syncing -> "Syncing now"
        Sync.State.Completed -> "Finished " + ago(finished ?: created)
        Sync.State.Failed -> "Failed " + ago(finished ?: created)
        Sync.State.Stale -> "Stopped before it finished · started " + ago(started ?: created)
    }
}
