package am.sure.core.api

import kotlinx.serialization.Serializable
import java.time.Instant

data class Sync(
    val id: String, val status: State, val subject: String?, val parent: String?, val created: Instant,
    val started: Instant?, val finished: Instant?, val children: Int,
) {
    enum class State { Pending, Syncing, Completed, Failed, Stale }
}

data class SyncHistory(val latest: Sync?, val items: List<Sync>, val total: Int) {
    // Count the entire page for pagination, then group only the rows whose parent is present.
    // A page starting in the middle of an earlier job must still show its orphaned parts.
    val recent: List<Sync> get() {
        val present = items.mapTo(mutableSetOf()) { it.id }
        return items.filterNot { it.parent in present }.ifEmpty { items }
    }
}

suspend fun SureClient.syncHistory(): SyncHistory {
    val latest = decode<Latest>(auth.request("syncs/latest")).data?.record()
    // This history grows forever. Expose the server's total alongside the most recent page.
    val page = decode<SyncPage>(auth.request("syncs", query = pageQuery(1)))
    page.meta.check(1, page.data.size, null)
    val items = page.data.map { it.record() }.sortedByDescending { it.created }
    requireData(items.distinctBy { it.id }.size == items.size)
    return SyncHistory(latest, items, page.meta.total_count)
}

@Serializable private class Latest(val data: SyncDTO?)
@Serializable private class SyncPage(val data: List<SyncDTO>, val meta: Page)
@Serializable private class Subject(val id: String, val type: String, val name: String? = null)
@Serializable private class SyncDTO(
    val id: String, val status: String, val syncable: Subject, val children_count: Int,
    val created_at: String, val syncing_at: String? = null, val parent_id: String? = null,
    val completed_at: String? = null, val failed_at: String? = null,
) {
    fun record(): Sync {
        val state = Sync.State.entries.singleOrNull { it.name.lowercase() == status } ?: throw Failure(Problem.Malformed)
        requireData(children_count >= 0)
        syncable.id.uuid()
        val finished = if (state == Sync.State.Failed) failed_at ?: completed_at else completed_at ?: failed_at
        return Sync(id.uuid(), state, syncable.name?.takeIf { it.isNotBlank() }, parent_id?.uuid(), created_at.instant(), syncing_at?.instant(),
            finished?.instant(), children_count)
    }
}
