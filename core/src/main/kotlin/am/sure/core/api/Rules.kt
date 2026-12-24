package am.sure.core.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate

data class Rule(
    val id: String, val name: String?, val active: Boolean, val effective: LocalDate?,
    val conditions: List<Condition>, val actions: List<Action>,
)
data class Condition(val kind: String, val comparison: String, val value: String?, val children: List<Condition>)
data class Action(val kind: String, val value: String?)
data class RuleRun(
    val id: String, val ruleId: String, val name: String?, val trigger: String, val status: String,
    val queued: Int, val processed: Int, val modified: Int, val pending: Int, val time: Instant,
    val errorMessage: String? = null,
)

suspend fun SureClient.rules() = pages<RuleDTO>(id = { it.id }) {
    val data = decode<RulePage>(auth.request("rules", query = pageQuery(it)))
    data.data to data.meta.page()
}.map { it.record() }

suspend fun SureClient.rule(id: String): Rule {
    val result = decode<RuleResult>(auth.request("rules/${id.uuid()}")).data.record()
    requireData(result.id == id)
    return result
}

suspend fun SureClient.runs(ruleId: String? = null): List<RuleRun> = pages<RunDTO>(id = { it.id }) {
    val query = pageQuery(it) + listOfNotNull(ruleId?.let { key -> "rule_id" to key.uuid() })
    val data = decode<RunPage>(auth.request("rule_runs", query = query))
    data.data to data.meta.page()
}.map {
    requireData(ruleId == null || it.rule_id.uuid() == ruleId)
    requireData(minOf(it.transactions_queued, it.transactions_modified, it.transactions_processed, it.pending_jobs_count) >= 0)
    RuleRun(it.id.uuid(), it.rule_id.uuid(), it.rule_name?.trim()?.ifEmpty { null }, it.execution_type, it.status, it.transactions_queued,
        it.transactions_processed, it.transactions_modified, it.pending_jobs_count, it.executed_at.instant(), it.error_message?.trim()?.ifEmpty { null })
}

@Serializable internal class Meta(val current_page: Int, val per_page: Int, val total_count: Int, val total_pages: Int) {
    fun page() = Page(current_page, per_page, total_count, total_pages)
}

@Serializable private class RulePage(val data: List<RuleDTO>, val meta: Meta)
@Serializable private class RuleResult(val data: RuleDTO)
@Serializable private class RuleDTO(
    val id: String, val name: String? = null, val resource_type: String, val active: Boolean,
    val effective_date: String? = null, val conditions: List<ConditionDTO>, val actions: List<ActionDTO>,
) {
    fun record() = Rule(id.uuid(), name?.ifBlank { null }, active, effective_date?.date(),
        conditions.map { it.record() }, actions.map { it.id.uuid(); Action(it.action_type, it.value) })
}
@Serializable private class ConditionDTO(
    val id: String, val condition_type: String, @SerialName("operator") val comparison: String,
    val value: String? = null, val sub_conditions: List<ConditionDTO>,
) {
    fun record(depth: Int = 0): Condition {
        requireData(depth <= 24)
        id.uuid()
        return Condition(condition_type, comparison, value, sub_conditions.map { it.record(depth + 1) })
    }
}
@Serializable private class ActionDTO(val id: String, val action_type: String, val value: String? = null)
@Serializable private class RunPage(val data: List<RunDTO>, val meta: Meta)
@Serializable private class RunDTO(
    val id: String, val rule_id: String, val rule_name: String? = null, val execution_type: String,
    val status: String, val transactions_queued: Int, val transactions_processed: Int, val transactions_modified: Int,
    val pending_jobs_count: Int, val executed_at: String,
    val error_message: String? = null,
)
