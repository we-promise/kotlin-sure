package am.sure.insights.ui

import am.sure.core.api.Condition
import am.sure.core.api.Rule
import am.sure.core.api.RuleRun

internal class RuleWording(private val names: Map<String, String>) {
    private val id = Regex("(?i)[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")

    private fun value(raw: String?, kind: String): String {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return ""
        if (id.containsMatchIn(text)) {
            val subject = listOf("category", "merchant", "tag", "account").firstOrNull { it in kind } ?: "item"
            val missing = when (subject) {
                "item" -> "something the app can’t name"
                "account" -> "an account the app can’t name"
                else -> "a $subject the app can’t name"
            }
            return id.replace(text) { names[it.value.lowercase()] ?: missing }
        }
        return if (text.matches(Regex("""-?[0-9]+([.][0-9]+)?"""))) text else "“$text”"
    }

    private fun join(parts: List<String>, comparison: String = "and"): String {
        if (parts.size <= 1) return parts.firstOrNull().orEmpty()
        val word = when (comparison.lowercase()) {
            "and", "or" -> comparison.lowercase()
            else -> comparison.replace('_', ' ')
        }
        return parts.dropLast(1).joinToString(", ") + " $word " + parts.last()
    }

    private fun conditions(tests: List<Condition>, comparison: String = "and") =
        join(tests.map { test(it, tests.size > 1) }, comparison)

    private fun test(condition: Condition, nested: Boolean): String {
        if (condition.children.isNotEmpty()) {
            val group = conditions(condition.children, condition.comparison)
            return if (nested && condition.children.size > 1) "($group)" else group
        }
        if (condition.kind == "compound") return "an empty group"
        val subject = when (condition.kind) {
            "transaction_details" -> "bank’s description"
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
            else "If " + conditions(rule.conditions)
        val effect = join(rule.actions.map { item ->
            val verb = when (item.kind) {
                "set_transaction_category" -> "set the category to"
                "set_transaction_tags" -> "add the tag"
                "set_transaction_merchant" -> "set the merchant to"
                "set_transaction_name" -> "rename it to"
                "set_investment_activity_label" -> "label the investment activity"
                "exclude_transaction" -> return@map "leave it out of reports"
                "set_as_transfer_or_payment" -> return@map "mark it as a transfer or payment"
                "auto_categorize" -> return@map "let Sure’s AI pick the category"
                "auto_detect_merchants" -> return@map "let Sure’s AI find the merchant"
                else -> item.kind.replace('_', ' ')
            }
            val result = value(item.value, item.kind)
            when {
                item.kind == "set_transaction_tags" && item.value?.trim()?.let {
                    id.matches(it) && it.lowercase() !in names
                } == true -> "add $result"
                result.isNotEmpty() -> "$verb $result"
                item.kind == "set_transaction_tags" -> "add a tag"
                else -> verb.removeSuffix(" to")
            }
        }).ifBlank { "do nothing" }
        return "$whenMatched, $effect."
    }
}

internal fun RuleRun.summary() = when (status) {
    "pending" -> "Still running · $processed of $queued checked"
    "success" -> when {
        processed == 0 -> "No transactions to check"
        modified == 0 && processed == 1 -> "Checked 1 transaction, changed none"
        modified == 0 -> "Checked $processed transactions, changed none"
        processed == 1 && modified == 1 -> "Changed 1 of 1 transaction"
        else -> "Changed $modified of $processed transactions"
    }
    "failed" -> errorMessage?.let { "Failed · $it" } ?: "Failed"
    else -> status.replace('_', ' ').replaceFirstChar { it.titlecase() }
}

internal fun RuleRun.triggerWords() = when (trigger) {
    "manual" -> "Run by hand"
    "scheduled" -> "Run on schedule"
    "immediate" -> "Run immediately"
    else -> trigger.replace('_', ' ').replaceFirstChar { it.titlecase() }
}
