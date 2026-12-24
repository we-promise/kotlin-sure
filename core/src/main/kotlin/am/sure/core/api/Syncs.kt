package am.sure.core.api

import kotlinx.serialization.Serializable
import java.time.Instant

data class Sync(
    val id: String, val status: String, val subject: String?, val parent: String?, val created: Instant,
    val started: Instant?, val finished: Instant?, val children: Int,
)

data class SyncHistory(val latest: Sync?, val items: List<Sync>, val total: Int)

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
        requireData(status in listOf("pending", "syncing", "completed", "failed", "stale") && children_count >= 0)
        syncable.id.uuid()
        val finished = if (status == "failed") failed_at ?: completed_at else completed_at ?: failed_at
        return Sync(id.uuid(), status, syncable.name, parent_id?.uuid(), created_at.instant(), syncing_at?.instant(),
            finished?.instant(), children_count)
    }
}
