package am.sure.core.api

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.UUID

internal fun String.uuid(): String = decoded {
    val normalized = UUID.fromString(this).toString()
    requireData(equals(normalized, true))
    normalized
}

internal fun String.date(): LocalDate = decoded { LocalDate.parse(this) }
internal fun String.instant(): Instant = decoded { OffsetDateTime.parse(this).toInstant() }

@Serializable
internal class Page(val page: Int, val per_page: Int, val total_count: Int, val total_pages: Int) {
    fun check(requested: Int, count: Int, first: Page?, chat: Boolean = false) {
        requireData(page == requested && per_page in 1..100 && count <= per_page && total_count >= 0 &&
            total_pages >= 0 && (first == null || total_count == first.total_count && total_pages == first.total_pages))
        if (total_count == 0) {
            requireData(page == 1 && count == 0 && total_pages <= 1)
        } else {
            requireData(count > 0 && page <= total_pages && total_pages <= total_count)
            // Chat messages expose Pagy’s legacy page size. Follow the returned page count.
            if (!chat) requireData(total_pages == 1 + (total_count - 1) / per_page)
        }
    }
}

internal fun pageQuery(number: Int): Query = listOf("page" to number.toString(), "per_page" to "100")

internal suspend fun <T> pages(
    id: (T) -> String,
    chat: Boolean = false,
    load: suspend (Int) -> Pair<List<T>, Page>,
): List<T> {
    val result = mutableListOf<T>()
    val seen = mutableSetOf<String>()
    var first: Page? = null
    var next = 1
    while (true) {
        currentCoroutineContext().ensureActive()
        val (items, info) = load(next)
        info.check(next, items.size, first, chat)
        if (first == null) first = info
        for (item in items) {
            requireData(seen.add(id(item).uuid()))
            result.add(item)
        }
        requireData(result.size <= info.total_count)
        if (next >= info.total_pages) {
            requireData(result.size == info.total_count)
            return result
        }
        next++
    }
}
