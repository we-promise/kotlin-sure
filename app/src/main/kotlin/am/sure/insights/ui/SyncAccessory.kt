package am.sure.insights.ui

import am.sure.core.api.Problem
import am.sure.insights.R
import am.sure.insights.design.*
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.Instant

internal enum class Freshness(val title: String, val retry: Boolean = false) {
    Current("Up to date"),
    Downloaded("Net worth downloaded"),
    Offline("Offline", true),
    Behind("Not fully updated", true),
    Paused("Sync paused"),
    SignIn("Sign in again"),
}

internal data class SyncReport(val status: Freshness, val since: Instant? = null, val problem: Problem? = null)

internal fun syncReport(reads: List<Resource<*>>): SyncReport {
    val failures = reads.mapNotNull { resource ->
        val issue = resource.failure ?: resource.data?.fallback ?: return@mapNotNull null
        if (resource.data == null && issue != Problem.SignIn && issue != Problem.Paused) return@mapNotNull null
        issue to resource.data?.fetchedAt
    }
    val since = failures.mapNotNull { it.second }.minOrNull()
    val reasons = failures.map { it.first }
    val offline = reasons.firstOrNull { it.permitsOfflineRead && it != Problem.Paused }
    return when {
        Problem.SignIn in reasons -> SyncReport(Freshness.SignIn, problem = Problem.SignIn)
        Problem.Paused in reasons -> SyncReport(Freshness.Paused, since, Problem.Paused)
        offline != null -> SyncReport(Freshness.Offline, since, offline)
        failures.isNotEmpty() -> SyncReport(Freshness.Behind, since, reasons.first())
        else -> reads.firstOrNull { it.preview }?.let { SyncReport(Freshness.Downloaded, it.data?.fetchedAt) }
            ?: SyncReport(Freshness.Current)
    }
}

@Composable
fun SyncAccessory(model: SureModel) {
    val states = model.resources + model.accountHistories + model.visibleDetails
    val report = syncReport(states)
    val status = report.status
    var previous by remember { mutableStateOf(status) }
    var hidden by remember(status) { mutableStateOf(false) }
    var recovered by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(status) {
        recovered = status == Freshness.Current && previous != Freshness.Current && previous != Freshness.Downloaded
        previous = status
        if (status == Freshness.Current) open = false
        if (recovered) {
            delay(2_000)
            recovered = false
        }
    }
    if (hidden || model.tab == Tab.Chat || status == Freshness.Current && !recovered) return
    val drag = Modifier.pointerInput(status) {
        var distance = 0f
        detectVerticalDragGestures(
            onDragStart = { distance = 0f },
            onDragEnd = { if (distance > 24.dp.toPx()) hidden = true },
        ) { change, movement -> change.consume(); distance += movement }
    }
    Surface(shape = RoundedCornerShape(28.dp), color = Ink.raised, modifier = Modifier.padding(6.dp).then(drag)
        .semantics { dismiss { hidden = true; true } }) {
        Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f, fill = false).clickable(enabled = status != Freshness.Current) { open = true }
                .heightIn(min = 48.dp).padding(horizontal = 8.dp), verticalArrangement = Arrangement.Center) {
                Text(status.title, style = MaterialTheme.typography.labelMedium)
                report.since?.let { date ->
                    var now by remember(date) { mutableLongStateOf(model.clock.millis()) }
                    LaunchedEffect(date) {
                        while (true) {
                            delay(30_000)
                            now = model.clock.millis()
                        }
                    }
                    val whenFetched = date.toEpochMilli()
                    val age = if (now - whenFetched < 60_000L) "just now" else DateUtils.getRelativeTimeSpanString(
                        whenFetched, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE
                    ).toString()
                    Text(age, color = Ink.muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (status.retry) Symbol("Retry sync", R.drawable.icon_sync, !states.any { it.loading }) { model.refresh() }
        }
    }
    if (open) Sheet("Sync status", { open = false }) {
        Text(report.problem?.wording() ?: "Showing the last net worth saved on this device while Sure responds.")
        val sections = listOf("Accounts", "Net worth", "Recent activity", "Activity", "Budget", "Insights", "Month", "Spending")
        states.forEachIndexed { index, resource ->
            val read = resource.data
            if (read != null && (read.fallback != null || resource.failure != null || resource.preview))
                Fact(sections.getOrNull(index) ?: "Account activity", read.fetchedAt.shortTime())
        }
        if (status == Freshness.SignIn) {
            if (model.client?.server?.isDemo == true) MainButton("Try the demo again", !model.busy) {
                open = false
                model.demo()
            } else if (model.selfHosted) MainButton("Sign in") { open = false; model.go(Step.Address) }
        } else if (status.retry) MainButton("Try again") { open = false; model.refresh() }
        TextButton({ hidden = true; open = false }) { Text("Hide status") }
    }
}
