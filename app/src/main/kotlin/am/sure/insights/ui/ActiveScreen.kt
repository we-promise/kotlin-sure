package am.sure.insights.ui

import am.sure.core.api.SureClient
import am.sure.insights.design.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ActiveScreen(model: SureModel, client: SureClient, screen: Screen?) {
    val wide = LocalWide.current
    val root = model.stack.firstOrNull()
    if (model.tab == Tab.More) {
        val section = (root as? Screen.More)?.section ?: if (wide) Section.Accounts else null
        LaunchedEffect(wide) {
            if (wide && model.stack.isEmpty()) model.select(Section.Accounts)
        }
        Row(Modifier.fillMaxSize()) {
            if (wide || section == null) {
                Column(Modifier.weight(if (wide) .83f else 1f)) { MoreMenu(model, section) }
            }
            if (section != null) {
                Column(Modifier.weight(1.35f)) {
                    if (screen == null || screen is Screen.More) {
                        SectionScreen(model, client, section)
                    } else PushedScreen(model, client, screen)
                }
            }
        }
        return
    }
    if (screen != null) {
        PushedScreen(model, client, screen)
    } else when (model.tab) {
        Tab.Home -> Home(model, client)
        Tab.Activity -> ActivityList(model, client)
        Tab.Plan -> Plan(model)
        Tab.Chat -> Chat(model, client)
        Tab.More -> Unit
    }
}

@Composable
private fun PushedScreen(model: SureModel, client: SureClient, screen: Screen) {
    val wide = LocalWide.current && model.tab != Tab.More
    CompositionLocalProvider(LocalWide provides wide) {
        when (screen) {
            is Screen.Detail -> {
                val history = model.stack.filterIsInstance<Screen.HistoryList>().lastOrNull()
                if (wide && (model.tab == Tab.Activity || history != null)) {
                    ActivityList(model, client, history, screen.transaction)
                } else {
                    val related = when {
                        history != null -> model.history(history.account)
                        model.tab == Tab.Activity -> model.activity
                        else -> model.recent
                    }
                    TransactionDetail(model, client, screen.transaction, related.value.orEmpty())
                }
            }
            is Screen.HistoryList -> ActivityList(model, client, screen)
            is Screen.Editor -> TransactionEditor(model, client, screen)
            is Screen.AccountValues -> AccountValues(model, client, screen.account)
            is Screen.Flow -> Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp)) {
                Header("Cash flow", model::pop)
                model.summary.Show(model::refresh) { flow ->
                    val graph = flow.graph
                    if (graph == null) Caption("Cash flow isn’t available for this month.")
                    else FlowDiagram(graph, expanded = true)
                }
            }
            is Screen.Settings -> SettingsDetail(model, client, screen.page)
            is Screen.HoldingInfo -> HoldingInfo(model, client, screen.holding)
            is Screen.InvestmentAccount -> InvestmentsPage(model, client, screen.account)
            is Screen.ImportInfo -> ImportInfo(model, client, screen.job)
            is Screen.RuleInfo -> RuleInfo(model, client, screen.rule)
            Screen.RunHistory -> RunHistory(model, client)
            is Screen.More -> SectionScreen(model, client, screen.section)
        }
    }
}
