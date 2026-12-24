package am.sure.insights.ui

import am.sure.core.api.*
import am.sure.core.domain.Label
import am.sure.insights.R
import am.sure.insights.design.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.async

@Composable
private fun rememberRuleWording(model: SureModel, api: SureClient): RuleWording {
    val accounts = model.accounts.value.orEmpty()
    val wording by produceState(RuleWording(emptyMap()), api, model.refreshId, accounts) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            suspend fun optional(read: suspend () -> List<Label>) = try { read() } catch (_: Failure) { emptyList() }
            val labels = listOf(
                async { optional { api.transactions.categories() } },
                async { optional { api.transactions.tags() } },
                async { optional { api.transactions.merchants() } },
            ).flatMap { it.await() }
            RuleWording(accounts.associate { it.id to it.name } + labels.associate { it.id to it.name })
        }
    }
    return wording
}

@Composable
fun RulesPage(model: SureModel, api: SureClient) {
    val wording = rememberRuleWording(model, api)
    Column {
        SectionHeader(model, "Rules")
        Page {
            Remote(api, model.refreshId, fetch = { api.rules() }) { rules ->
                Records(rules, "No rules set up on Sure.") { rule ->
                    Column(Modifier.fillMaxWidth().clickable { model.push(Screen.RuleInfo(rule)) }.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Fact(rule.name ?: "Rule", if (rule.active) "Active" else "Off")
                        PrivateText(wording.describe(rule))
                    }
                }
                if (rules.isNotEmpty()) Caption("Create or change these rules in Sure on the web.")
            }
            Group { MenuRow("Run history") { model.push(Screen.RunHistory) } }
        }
    }
}

@Composable
fun RunHistory(model: SureModel, client: SureClient) {
    var revision by remember { mutableIntStateOf(0) }
    Column {
        Header("Run history", model::pop) {
            Symbol("Refresh", R.drawable.icon_sync) { revision++ }
        }
        Page { RuleRuns(client, revision, null) }
    }
}

@Composable
fun RuleInfo(model: SureModel, client: SureClient, rule: Rule) {
    val wording = rememberRuleWording(model, client)
    Column {
        Header(rule.name ?: "Rule", model::pop)
        Page {
            Remote(client, rule.id, model.refreshId, fetch = { client.rule(rule.id) }) { current ->
                Panel {
                    PrivateText(wording.describe(current))
                    Fact("Status", if (current.active) "Active" else "Off")
                    current.effective?.let { Fact("Effective", it.shortDate()) }
                }
            }
            Heading("Runs")
            RuleRuns(client, model.refreshId, rule.id)
        }
    }
}

@Composable
private fun RuleRuns(api: SureClient, refreshId: Int, ruleId: String?) {
    Remote(api, refreshId, ruleId, fetch = { api.runs(ruleId).sortedByDescending { it.time } }) { results ->
        var selected by remember { mutableStateOf<RuleRun?>(null) }
        Records(results, "No runs yet.") { run ->
            Column(Modifier.fillMaxWidth().clickable { selected = run }.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (ruleId == null) run.name?.let { Heading(it) }
                PrivateText(run.summary())
                Caption("${run.time.shortTime()} · ${run.triggerWords()}")
            }
        }
        selected?.let { run ->
            Sheet(run.name ?: "Rule run", { selected = null }) {
                Fact("Status", run.status.prose())
                Fact("Trigger", run.triggerWords())
                if (run.status == "failed") run.errorMessage?.let { PrivateText(it) }
                Fact("Time", run.time.shortTime())
                Fact("Queued", run.queued.toString())
                Fact("Processed", run.processed.toString())
                Fact("Modified", run.modified.toString())
                Fact("Jobs pending", run.pending.toString())
            }
        }
    }
}
