package am.sure.insights.ui

import am.sure.core.api.Action
import am.sure.core.api.Condition
import am.sure.core.api.Rule
import am.sure.core.api.RuleRun
import java.time.Instant
import kotlin.test.*

class RuleWordingTest {
    private val store = "00000000-0000-4000-8000-00000000040a"
    private val tag = "00000000-0000-4000-8000-00000000040b"
    private val wording = RuleWording(mapOf(store to "Baker Street"))
    private val rule = Rule("a", null, true, null, emptyList(), emptyList())

    @Test fun groupOnlyNeedsParenthesesIfAnotherTestAppearsBesideIt() {
        val names = Condition("compound", "OR", null, listOf(
            Condition("transaction_name", "like", "Market", emptyList()),
            Condition("transaction_merchant", "=", store.uppercase(), emptyList()),
        ))
        val condition = Condition("transaction_amount", "<=", "50.00", emptyList())
        assertEquals("If the name contains “Market” or the merchant is Baker Street, do nothing.",
            wording.describe(rule.copy(conditions = listOf(names))))
        assertEquals("If (the name contains “Market” or the merchant is Baker Street) and the amount is at most 50.00, " +
            "set the merchant to Baker Street, add a tag and leave it out of reports.", wording.describe(rule.copy(
            conditions = listOf(names, condition), actions = listOf(Action("set_transaction_merchant", store),
                Action("set_transaction_tags", null), Action("exclude_transaction", null)))))
    }

    @Test fun blankAndUnrecognizedDataDoesNotExposeLookupIds() {
        assertEquals("For every transaction, do nothing.", wording.describe(rule))
        val line = wording.describe(rule.copy(
            conditions = listOf(Condition("transaction_notes", "is_null", null, emptyList())),
            actions = listOf(Action("set_transaction_tags", tag), Action("new_action", null))))
        assertEquals("If the note is empty, add a tag the app can’t name and new action.", line)
        assertFalse(line.contains(tag))
    }

    @Test fun runOutcomesRetainTriggerAndActualCounts() {
        val run = RuleRun("r", "a", "Example", "manual", "success", 40, 40, 3, 0, Instant.EPOCH)
        assertEquals("Run by hand", run.triggerWords())
        assertEquals("Run on schedule", run.copy(trigger = "scheduled").triggerWords())
        assertEquals("Changed 3 of 40 transactions", run.summary())
        assertEquals("Still running · 9 of 40 checked", run.copy(status = "pending", processed = 9).summary())
        assertEquals("No transactions to check", run.copy(processed = 0, modified = 0).summary())
        assertEquals("Checked 1 transaction, changed none", run.copy(processed = 1, modified = 0).summary())
        assertEquals("Failed · Check the category.", run.copy(status = "failed", errorMessage = "Check the category.").summary())
        assertEquals("Old state", run.copy(status = "old_state").summary())
    }
}
