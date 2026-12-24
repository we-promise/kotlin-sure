package am.sure.core.api

import am.sure.core.domain.*
import am.sure.core.session.Authorized
import kotlinx.serialization.Serializable
import kotlin.math.abs

internal suspend fun Authorized.budget(): Budget? {
    val current = pages<BudgetDTO>(id = { it.id }) {
        val data = decode<Budgets>(request("budgets", query = pageQuery(it)))
        data.budgets to data.pagination
    }.filter { it.current }
    requireData(current.size <= 1)
    val budget = current.singleOrNull() ?: return null
    val id = budget.id.uuid()
    Money.minor(0, budget.currency)
    val summaries = pages<CategorySummary>(id = { it.id }) {
        val query = pageQuery(it) + ("budget_id" to id)
        val data = decode<BudgetSummaries>(request("budget_categories", query = query))
        data.budget_categories to data.pagination
    }
    // The index omits actual spending. Hydrate serially to bound load on self-hosted instances.
    val categories = summaries.map { summary ->
        requireData(summary.budget_id.uuid() == id && summary.currency == budget.currency)
        val line = decode<Line>(request("budget_categories/${summary.id.uuid()}"))
        requireData(line.id.uuid() == summary.id.uuid() && line.budget_id.uuid() == id &&
            line.category.id.uuid() == summary.category.id.uuid() && line.currency == budget.currency)
        BudgetLine(line.category.record(), Money.minor(abs(line.actual_spending_cents), line.currency),
            Money.minor(abs(line.display_budgeted_spending_cents), line.currency))
    }
    val start = budget.start_date.date()
    val end = budget.end_date.date()
    requireData(end >= start)
    return Budget(id, budget.name, start, end, budget.currency, categories)
}

suspend fun SureClient.budgetOverview(budget: Budget): BudgetOverview {
    val detail = decode<BudgetDetail>(auth.request("budgets/${budget.id.uuid()}"))
    requireData(detail.id.uuid() == budget.id && detail.currency == budget.currency)
    fun money(units: Long?) = units?.let { Money.minor(it, budget.currency) }
    return BudgetOverview(budget.id, money(detail.expected_income_cents), money(detail.actual_income_cents),
        money(detail.budgeted_spending_cents), money(detail.actual_spending_cents),
        money(detail.available_to_allocate_cents))
}

@Serializable private class Budgets(val budgets: List<BudgetDTO>, val pagination: Page)
@Serializable private class BudgetDTO(
    val id: String, val name: String, val current: Boolean, val currency: String, val start_date: String,
    val end_date: String, val initialized: Boolean, val allocated_spending_cents: Long,
)
@Serializable private class BudgetDetail(
    val id: String, val currency: String, val budgeted_spending_cents: Long? = null,
    val expected_income_cents: Long? = null, val actual_spending_cents: Long? = null,
    val actual_income_cents: Long? = null, val available_to_allocate_cents: Long? = null,
)
@Serializable private class BudgetSummaries(val budget_categories: List<CategorySummary>, val pagination: Page)
@Serializable private class CategorySummary(val id: String, val budget_id: String, val currency: String, val category: LabelDTO)
@Serializable private class Line(
    val id: String, val budget_id: String, val currency: String, val category: LabelDTO,
    val actual_spending_cents: Long, val display_budgeted_spending_cents: Long,
)
