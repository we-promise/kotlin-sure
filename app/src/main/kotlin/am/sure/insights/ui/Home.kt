package am.sure.insights.ui

import am.sure.core.api.Problem
import am.sure.core.api.SureClient
import am.sure.core.domain.*
import am.sure.insights.R
import am.sure.insights.design.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
fun Home(model: SureModel, client: SureClient) {
    val split = LocalWide.current
    Column {
        Header("Home") {
            Symbol(if (model.privacy) "Show amounts" else "Hide amounts",
                if (model.privacy) R.drawable.eye_off else R.drawable.eye) { model.hideAmounts(!model.privacy) }
            Action("Refresh", Icons.Default.Refresh, click = model::refresh)
        }
        Page {
            if (split) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(.95f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Balances(model)
                        Spending(model)
                    }
                    Column(Modifier.weight(1.05f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Latest(model, client)
                        Summary(model)
                        Insights(model)
                    }
                }
                FlowCard(model)
            } else {
                Balances(model)
                Spending(model)
                Summary(model)
                FlowCard(model)
                Latest(model, client)
                Insights(model)
            }
        }
    }
}

@Composable
private fun Balances(model: SureModel) {
    model.balances.Show(model::refresh) { sheet ->
        Panel(gap = 13) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Caption("Net worth")
                Figure(sheet.netWorth)
            }
            val assets = sheet.assets.amount.max(BigDecimal.ZERO)
            val debt = sheet.liabilities.amount.max(BigDecimal.ZERO)
            if ((assets + debt).signum() > 0) Pace(assets, assets + debt)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Dot(Ink.accent)
                Fact("Assets", sheet.assets.show(), amount = true)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Dot(Ink.track)
                Fact("Debts", sheet.liabilities.show(), amount = true)
            }
        }
    }
}

@Composable
private fun Spending(model: SureModel) {
    val month = model.comparisonMonth
    val formatter = DateTimeFormatter.ofPattern("MMM yyyy", locale())
    val dates = DateTimeFormatter.ofPattern("MMM d", locale())
    var open by remember { mutableStateOf(false) }
    Panel {
        TitledActions(title = { Heading("Spending") }) {
            TextButton(onClick = { open = true }) {
                Text(formatter.format(month), style = MaterialTheme.typography.labelMedium)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
            }
        }
        model.comparison.Show({ model.chooseMonth(month, true) }) { flow ->
            Caption("Spent " + dates.format(flow.month) + " – " + dates.format(flow.current.last().date))
            Figure(flow.currentTotal)
            val delta = flow.delta.amount.signum()
            val previousDates = dates.format(flow.previous.first().date) + " – " + dates.format(flow.previous[flow.comparisonDay - 1].date)
            val text = when (delta) {
                0 -> "Same spending as " + previousDates
                else -> flow.delta.copy(amount = flow.delta.amount.abs()).show() +
                    (if (delta > 0) " more than " else " less than ") + previousDates
            }
            Caption(text, Modifier.amountPrivacy(), when {
                delta > 0 -> Ink.negative
                delta < 0 -> Ink.positive
                else -> Ink.muted
            })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Dot(if (LocalDark.current) Ink.accent else Ink.positive)
                Caption(formatter.format(month))
                Dot(Ink.comparison)
                Caption(formatter.format(month.minusMonths(1)))
            }
            if (flow.currentTotal.amount.signum() != 0 || flow.previous.last().amount.amount.signum() != 0) {
                TrendPlot(flow.current.map { PlotPoint(it.date, it.amount) },
                    flow.previousPlot.map { PlotPoint(it.date, it.amount) }, month.lengthOfMonth())
            } else Caption("No spending in either month.")
            RuleLine(0)
            Fact(previousDates, flow.previousTotal.show(), amount = true)
        }
    }
    if (open) Sheet("Spending month", { open = false }) {
        repeat(12) { offset ->
            val period = YearMonth.from(model.today).minusMonths(offset.toLong())
            MenuRow(formatter.format(period), selected = period == month) {
                open = false
                model.chooseMonth(period, true)
            }
        }
    }
}

@Composable
private fun Summary(model: SureModel) {
    val month = model.month
    val current = YearMonth.from(model.today)
    val formatter = DateTimeFormatter.ofPattern("MMMM yyyy", locale())
    Panel {
        TitledActions(title = { Heading(formatter.format(month)) }) {
            Action("Previous month", Icons.AutoMirrored.Filled.KeyboardArrowLeft, month > YearMonth.of(1, 1) && !model.summary.loading) {
                model.chooseMonth(month.minusMonths(1), false)
            }
            Action("Next month", Icons.AutoMirrored.Filled.KeyboardArrowRight, month < current && !model.summary.loading) {
                model.chooseMonth(month.plusMonths(1), false)
            }
        }
        model.summary.Show({ model.chooseMonth(month, false) }) {
            Fact("Income", it.income.show(true), amount = true, color = Ink.positive)
            Fact("Spent", it.spending.show(), amount = true)
            RuleLine(0)
            val overspent = it.net.amount.signum() < 0
            Fact(if (overspent) "Overspent by" else "Left over", it.net.copy(amount = it.net.amount.abs()).show(),
                amount = true, color = if (overspent) Ink.negative else Ink.text)
            it.savingsRate?.let { rate -> Fact("Savings rate", rate.setScale(1, RoundingMode.HALF_UP).toPlainString() + "%") }
        }
    }
}

@Composable
fun FlowCard(model: SureModel) {
    val flow = model.summary.value ?: return
    Panel {
        TitledActions(title = {
            Heading("Cash flow")
        }) {
            if (flow.graph != null) TextButton(onClick = { model.push(Screen.Flow(model.month)) }) {
                Text("Explore", style = MaterialTheme.typography.labelMedium)
            }
        }
        val graph = flow.graph
        if (graph == null) Caption("Cash flow isn’t available for this month.")
        else FlowDiagram(graph)
    }
}

@Composable
private fun Latest(model: SureModel, client: SureClient) {
    ReportHistoryFailure(model, model.recent, am.sure.core.reporting.HistoryScope.Recent)
    model.recent.Show(model::refresh) { records ->
        Group {
            TitledActions(Modifier.padding(start = 18.dp, end = 8.dp, top = 8.dp), title = { Heading("Latest transactions") }) {
                TextButton(onClick = { model.showHistory(null) }) { Text("See all", style = MaterialTheme.typography.labelMedium) }
            }
            val coverage = model.recent.data?.coverage
            val previous = coverage?.end != null && coverage.end != model.today
            if (previous) Caption(coverage?.start?.shortDate().orEmpty() + " – " + coverage?.end?.shortDate().orEmpty(),
                Modifier.padding(horizontal = 18.dp))
            if (records.isEmpty()) Caption(if (previous) "No transactions in this period." else "No transactions in the last 7 days.",
                Modifier.padding(18.dp))
            records.take(if (LocalWide.current) 10 else 5).forEachIndexed { i, entry ->
                if (i > 0) RuleLine(68)
                EntryRow(model, client, entry, showDate = true) { model.push(Screen.Detail(entry)) }
            }
        }
    }
}

@Composable
fun PrivateText(value: String, modifier: Modifier = Modifier) {
    val privacy = LocalPrivate.current
    val text = remember(value, privacy) {
        if (privacy) androidx.compose.ui.text.AnnotatedString(value).hiddenAmounts().text else value
    }
    Text(text, modifier.clearAndSetSemantics { contentDescription = value })
}

@Composable
private fun Insights(model: SureModel) {
    if (model.insights.failure == Problem.Preview && model.insights.data == null) {
        Panel { Heading("Insights"); Caption(Problem.Preview.wording()) }
        return
    }
    model.insights.Show(model::refresh) { feed ->
        val insights = feed.filterNot { model.acknowledging[it.id] == true }
        var page by remember { mutableIntStateOf(0) }
        LaunchedEffect(insights) { page = page.coerceAtMost(insights.lastIndex.coerceAtLeast(0)) }
        val visible = if (LocalWide.current) insights.drop(page.coerceAtMost((insights.size - 1).coerceAtLeast(0))).take(1)
            else insights
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Heading("Insights", Modifier.weight(1f))
                if (LocalWide.current && insights.size > 1) {
                    Action("Previous insight", Icons.AutoMirrored.Filled.KeyboardArrowLeft, page > 0) { page-- }
                    Caption("${minOf(page + 1, insights.size)} of ${insights.size}")
                    Action("Next insight", Icons.AutoMirrored.Filled.KeyboardArrowRight, page < insights.lastIndex) { page++ }
                }
            }
            if (insights.isEmpty() && model.acknowledging.isEmpty()) Caption("No insights right now.")
            if (model.acknowledging.isNotEmpty()) Loading(1, "Dismissing insight")
            visible.forEachIndexed { index, insight ->
                key(insight.id) {
                    if (index > 0) RuleLine(0)
                    InsightRow(insight, model.acknowledgmentErrors[insight.id]) { model.acknowledge(insight) }
                }
            }
        }
    }
}
