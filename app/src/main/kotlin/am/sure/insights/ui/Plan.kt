package am.sure.insights.ui

import am.sure.core.domain.Budget
import am.sure.core.domain.BudgetLine
import am.sure.core.domain.BudgetOverview
import am.sure.core.domain.Money
import am.sure.insights.design.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun Plan(model: SureModel) {
    Column {
        Header("Plan") { Action("Refresh", Icons.Default.Refresh, click = model::refresh) }
        Page {
            model.budget.Show(model::refresh) { budget ->
                if (budget == null) Caption("No budget for this month.")
                else if (LocalWide.current) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.weight(.93f), verticalArrangement = Arrangement.spacedBy(16.dp)) { Overview(budget, model.budgetOverview) }
                        Column(Modifier.weight(1.07f)) { Categories(budget.categories) }
                    }
                } else {
                    Overview(budget, model.budgetOverview)
                    Categories(budget.categories)
                }
            }
        }
    }
}

@Composable
private fun Overview(budget: Budget, whole: BudgetOverview?) {
    val lines = budget.categories
    val unit = lines.firstOrNull()?.spent?.currency
    if (unit != null && lines.all { it.spent.currency == unit && it.limit.currency == unit }) {
        val spent = Money(lines.sumOf { it.spent.amount }, unit)
        val limit = Money(lines.sumOf { it.limit.amount }, unit)
        val left = limit - spent
        Panel {
            Caption(if (left.amount.signum() < 0) "Over budget" else "Left to spend")
            Figure(left.copy(amount = left.amount.abs()), color = if (left.amount.signum() < 0) Ink.negative else Ink.text)
            Caption(spent.show() + " spent of " + limit.show(), Modifier.amountPrivacy())
            Pace(spent.amount, limit.amount)
        }
    }
    if (whole == null || whole.budgetId != budget.id) return
    val facts = listOf("Expected income" to whole.expected, "Actual income" to whole.income,
        "Budgeted spending" to whole.limit, "Actual spending" to whole.spent, "Left to allocate" to whole.available)
    if (facts.any { it.second != null }) Panel {
        Heading(budget.name)
        facts.forEach { (label, amount) -> amount?.let { Fact(label, it.show(), amount = true, color =
            if (it.amount.signum() < 0) Ink.negative else Ink.text) } }
    }
}

@Composable
private fun Categories(categories: List<BudgetLine>) {
    Panel(gap = 18) {
        Heading("By category")
        if (categories.isEmpty()) Caption("No categories in this budget.")
        categories.sortedByDescending { it.spent.amount }.forEach { item ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CategoryTile(item.category)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TitledActions(title = { Text(item.category.name) }) {
                        Text(item.spent.show(), Modifier.amountPrivacy(), style = MaterialTheme.typography.titleMedium)
                    }
                    Pace(item.spent.amount, item.limit.amount)
                    val remaining = item.limit - item.spent
                    val over = remaining.amount.signum() < 0
                    val amount = remaining.copy(amount = remaining.amount.abs()).show()
                    Caption(amount + (if (over) " over " else " left of ") + item.limit.show(),
                        Modifier.amountPrivacy(), if (over) Ink.negative else Ink.muted)
                }
            }
        }
    }
}
