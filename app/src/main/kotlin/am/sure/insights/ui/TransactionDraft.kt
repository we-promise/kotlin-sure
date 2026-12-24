package am.sure.insights.ui

import am.sure.core.api.TransactionEdit
import am.sure.core.api.Transactions
import am.sure.core.domain.*
import am.sure.insights.design.ActionState
import androidx.compose.runtime.*
import kotlinx.coroutines.CoroutineScope
import java.time.LocalDate

/** One editor entry in the connected view model. Nothing here is written to saved instance state. */
class TransactionDraft(
    initial: Transaction?,
    defaultAccount: String?,
    today: LocalDate,
    private val service: Transactions,
    scope: CoroutineScope,
    private val committed: (TransactionDraft, String, Transaction?) -> Unit,
) {
    var original by mutableStateOf(initial)
        private set
    var accountId by mutableStateOf(initial?.account?.id ?: defaultAccount)
    var name by mutableStateOf(initial?.name.orEmpty())
    var amount by mutableStateOf(initial?.editableAmount().orEmpty())
    var date by mutableStateOf(initial?.date ?: today)
    var income by mutableStateOf(initial?.nature == Nature.Income)
    var category by mutableStateOf(initial?.category)
    var merchant by mutableStateOf(initial?.merchant)
    var tags by mutableStateOf(initial?.tags.orEmpty())
    var notes by mutableStateOf(initial?.notes.orEmpty())
    val action = ActionState(scope)

    fun save(currency: String) {
        val account = accountId ?: return
        val previous = original
        val title = name.trim()
        val raw = amount
        val day = date
        val nature = if (income) Nature.Income else Nature.Expense
        val memo = notes.trim()
        val categoryId = category?.id
        val merchantId = merchant?.id?.takeIf { it != previous?.merchant?.id }
        val ids = tags.map { it.id }.toSet()
        val prior = previous?.tags.orEmpty().map { it.id }.toSet()
        action.submit({
            val edit = TransactionEdit(title, day, Money.entered(raw, currency), nature, memo,
                categoryId, merchantId, ids.takeIf { it != prior })
            if (previous == null) service.create(account, edit) else service.edit(previous.id, edit)
        }) { committed(this, it.id, it) }
    }

    fun delete() {
        val entry = original ?: return
        action.submit({ service.delete(entry.id) }) { committed(this, entry.id, null) }
    }

    /** Follow a confirmed change from a different tab without overwriting unrelated edits. */
    fun applyChange(change: TransactionChange): Boolean {
        if (change is TransactionChange.Tag) {
            tags = tags.mapNotNull { if (it.id == change.id) change.replacement else it }
        }
        val previous = original ?: return true
        val next = change.detail(previous) ?: return false
        if (next == previous) return true
        if (name == previous.name) name = next.name
        if (amount == previous.editableAmount()) amount = next.editableAmount()
        if (date == previous.date) date = next.date
        if (income == (previous.nature == Nature.Income)) income = next.nature == Nature.Income
        if (category == previous.category) category = next.category
        if (merchant == previous.merchant) merchant = next.merchant
        if (tags == previous.tags) tags = next.tags
        if (notes == previous.notes.orEmpty()) notes = next.notes.orEmpty()
        original = next
        return true
    }

    private fun Transaction.editableAmount() = money.amount.abs().toPlainString()
}
