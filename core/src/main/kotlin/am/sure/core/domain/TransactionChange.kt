package am.sure.core.domain

/** Apply only server-confirmed changes. An older preview must keep its actual account and dates. */
sealed interface TransactionChange {
    class Saved(val record: Transaction) : TransactionChange
    class Deleted(val id: String) : TransactionChange
    class Tag(val id: String, val replacement: Label?) : TransactionChange

    fun detail(entry: Transaction): Transaction? = when (this) {
        is Saved -> if (record.id == entry.id) record else entry
        is Deleted -> entry.takeUnless { it.id == id }
        is Tag -> if (entry.tags.none { it.id == id }) entry else entry.copy(
            tags = entry.tags.mapNotNull { if (it.id == id) replacement else it }
        )
    }

    /** Rolling lists have no search or category predicate. UI filters are applied after this step. */
    fun apply(entries: List<Transaction>, coverage: History): List<Transaction> {
        if (this !is Saved) return entries.mapNotNull(::detail)
        val rest = entries.filterNot { it.id == record.id }
        if (coverage.start != null && record.date < coverage.start ||
            coverage.end != null && record.date > coverage.end ||
            coverage.accounts.isNotEmpty() && record.account.id !in coverage.accounts) return rest
        val index = rest.binarySearch(record, newestFirst)
        return rest.toMutableList().apply { add(if (index < 0) -index - 1 else index, record) }
    }

    companion object {
        val newestFirst = compareByDescending<Transaction> { it.date }.thenBy { it.id }
    }
}
