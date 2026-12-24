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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

internal class RuleWording(private val names: Map<String, String>) {
    private val id = Regex("(?i)[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")

    private fun value(raw: String?, kind: String): String {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return ""
        if (id.containsMatchIn(text)) {
            val subject = listOf("category", "merchant", "tag", "account").firstOrNull { it in kind } ?: "item"
            return id.replace(text) { names[it.value.lowercase()] ?: "unknown $subject" }
        }
        return if (text.matches(Regex("""-?[0-9]+([.][0-9]+)?"""))) text else "“$text”"
    }

    private fun test(condition: Condition): String {
        if (condition.children.isNotEmpty()) {
            val join = condition.comparison.replace('_', ' ')
            return condition.children.joinToString(" $join ", "(", ")") { test(it) }
        }
        if (condition.kind == "compound") return "an empty group"
        val subject = when (condition.kind) {
            "transaction_details" -> "bank description"
            "transaction_notes" -> "note"
            else -> condition.kind.removePrefix("transaction_").replace('_', ' ')
        }
        val verb = when (condition.comparison) {
            "like" -> "contains"
            "=" -> "is"
            ">" -> "is more than"
            ">=" -> "is at least"
            "<" -> "is less than"
            "<=" -> "is at most"
            "is_null" -> return "the $subject is empty"
            else -> condition.comparison.replace('_', ' ')
        }
        return "the $subject $verb ${value(condition.value, condition.kind)}".trim()
    }

    fun describe(rule: Rule): String {
        val whenMatched = if (rule.conditions.isEmpty()) "For every transaction"
            else "If " + rule.conditions.joinToString(" and ") { test(it) }
        val effect = rule.actions.joinToString(" and ") { item ->
            val verb = when (item.kind) {
                "set_transaction_category" -> "set the category to"
                "set_transaction_tags" -> "add the tag"
                "set_transaction_merchant" -> "set the merchant to"
                "set_transaction_name" -> "rename it to"
                "set_investment_activity_label" -> "label the investment activity"
                "exclude_transaction" -> return@joinToString "leave it out of reports"
                "set_as_transfer_or_payment" -> return@joinToString "mark it as a transfer or payment"
                "auto_categorize" -> return@joinToString "let Sure’s AI pick the category"
                "auto_detect_merchants" -> return@joinToString "let Sure’s AI find the merchant"
                else -> item.kind.replace('_', ' ')
            }
            val result = value(item.value, item.kind)
            if (result.isBlank()) verb.removeSuffix(" to") else "$verb $result"
        }.ifBlank { "do nothing" }
        return "$whenMatched, $effect."
    }
}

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
            }
            Heading("Recent runs")
            RuleRuns(api, model.refreshId, null)
        }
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
            MenuRow(run.name ?: run.trigger.prose(), "${run.status.prose()} · ${run.time.shortTime()}") { selected = run }
        }
        selected?.let { run ->
            Sheet(run.name ?: "Rule run", { selected = null }) {
                Fact("Status", run.status.prose())
                Fact("Trigger", run.trigger.prose())
                Fact("Time", run.time.shortTime())
                Fact("Queued", run.queued.toString())
                Fact("Processed", run.processed.toString())
                Fact("Modified", run.modified.toString())
                Fact("Jobs pending", run.pending.toString())
            }
        }
    }
}
