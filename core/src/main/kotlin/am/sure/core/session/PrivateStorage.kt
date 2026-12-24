package am.sure.core.session

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.core.api.decode
import am.sure.core.api.wire
import am.sure.core.domain.History
import am.sure.core.domain.Transaction
import am.sure.core.domain.TransactionChange
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.time.Clock
import java.time.Instant

/** Atomic, private storage. Implementations throw Failure(Storage) on persistence failures. */
interface PrivateStorage {
    fun read(key: String): ByteArray?
    fun replace(key: String, bytes: ByteArray?)
    fun clearDownloads(groups: Set<String> = emptySet(), keeping: Set<String> = emptySet())
}

data class Read<T>(
    val value: T, val fetchedAt: Instant, val fallback: Problem? = null,
    /** Actual transaction dates, including an older display-only preview when the window has rolled. */
    val coverage: History? = null,
)

@Serializable
internal class Download<T>(val revision: Int, val time: Long, val value: T)

internal class Downloads(
    val storage: PrivateStorage,
    val clock: Clock,
    val sessionId: String,
    val isCurrent: () -> Boolean,
    val lock: Mutex,
) {
    // Writes that finish while an older read is in flight must win over that read.
    private var generation = 0L
    // A disk cleanup error must not turn a confirmed write into a request to resubmit it.
    private val unavailable = mutableSetOf<String>()
    private fun blocked(key: String) = "*" in unavailable || key.substringBefore('/') in unavailable
    private val revisions = mutableMapOf<String, Long>()
    private fun revision(key: String) = generation to (revisions[key.substringBefore('/')] ?: 0L)
    private fun advance(group: String) { revisions[group] = (revisions[group] ?: 0L) + 1 }
    fun current() {
        if (!isCurrent()) throw Failure(Problem.StaleSession)
    }

    suspend fun invalidate(vararg groups: String) = lock.withLock {
        current()
        if (groups.isEmpty()) generation++ else groups.forEach(::advance)
        try {
            storage.clearDownloads(groups.toSet())
            if (groups.isEmpty()) unavailable.clear() else unavailable.removeAll(groups.toSet())
        } catch (error: Failure) {
            if (error.problem != Problem.Storage) throw error
            if (groups.isEmpty()) unavailable.add("*") else unavailable.addAll(groups)
        }
    }

    // Only the most recent complete 7/31-day download per scope can be edited in place.
    // Arbitrary filtered reads and previous windows are invalidated on a financial change.
    private val windows = linkedMapOf<String, Pair<String, History>>()

    suspend fun registerWindow(marker: String, key: String, coverage: History) = lock.withLock {
        current()
        windows.remove(marker)
        windows[marker] = key to coverage
        if (windows.size > 256) windows.remove(windows.keys.first())
    }

    suspend fun changed(change: TransactionChange) = lock.withLock {
        current()
        advance("transactions")
        val keep = mutableSetOf<String>()
        for ((marker, window) in windows) {
            val (key, coverage) = window
            if (blocked(key)) continue
            val file = "cache/$sessionId/$key"
            try {
                val data = storage.read(file) ?: continue
                val prior = decode<Download<List<Transaction>>>(data.decodeToString())
                if (prior.revision != 1) continue
                val revised = change.apply(prior.value, coverage)
                if (revised != prior.value) {
                    val update = Download(1, prior.time, revised)
                    storage.replace(file, wire.encodeToString(update).encodeToByteArray())
                }
                keep.add(file)
                keep.add("cache/$sessionId/$marker")
            } catch (_: Failure) {
                // A broken or unwritable window is excluded from the retained files below.
            }
        }
        try {
            storage.clearDownloads(setOf("transactions"), keeping = keep)
            unavailable.remove("transactions")
        } catch (_: Failure) {
            unavailable.add("transactions")
        }
    }

    /** Keep the download's age. A confirmed change does not refresh unrelated records. */
    suspend inline fun <reified T> revise(key: String, change: (T) -> T) = lock.withLock {
        current()
        advance(key.substringBefore('/'))
        val file = "cache/$sessionId/$key"
        try {
            val bytes = storage.read(file) ?: return@withLock
            val prior = decode<Download<T>>(bytes.decodeToString())
            if (prior.revision != 1) return@withLock
            val update = Download(1, prior.time, change(prior.value))
            storage.replace(file, wire.encodeToString(update).encodeToByteArray())
        } catch (_: Failure) {
            try { storage.replace(file, null) } catch (_: Failure) { unavailable.add(key.substringBefore('/')) }
        }
    }

    suspend inline fun <reified T> preview(key: String): Read<T>? = lock.withLock {
        current()
        if (blocked(key)) return@withLock null
        val data = storage.read("cache/$sessionId/$key") ?: return@withLock null
        val saved = decode<Download<T>>(data.decodeToString())
        if (saved.revision == 1) Read(saved.value, Instant.ofEpochMilli(saved.time)) else null
    }

    suspend inline fun <reified T> read(
        key: String, reference: Pair<String, String>? = null, crossinline load: suspend () -> T,
    ): Read<T> {
        val file = "cache/$sessionId/$key"
        val started = lock.withLock { current(); revision(key) }
        val live = try {
            load()
        } catch (failure: Failure) {
            if (!failure.problem.permitsOfflineRead) throw failure
            currentCoroutineContext().ensureActive()
            return lock.withLock {
                current()
                if (started != revision(key) || blocked(key)) throw failure
                val data = storage.read(file) ?: throw failure
                val saved = decode<Download<T>>(data.decodeToString())
                if (saved.revision != 1) throw failure
                Read(saved.value, Instant.ofEpochMilli(saved.time), failure.problem)
            }
        }
        currentCoroutineContext().ensureActive()
        val now = clock.instant()
        lock.withLock {
            current()
            if (started == revision(key)) {
                val data = wire.encodeToString(Download(1, now.toEpochMilli(), live))
                try {
                    storage.replace(file, data.encodeToByteArray())
                    if (reference != null) {
                        val marker = Download(1, now.toEpochMilli(), reference.second)
                        storage.replace("cache/$sessionId/${reference.first}", wire.encodeToString(marker).encodeToByteArray())
                    }
                } catch (error: Failure) {
                    if (error.problem != Problem.Storage) throw error
                }
            }
        }
        return Read(live, now)
    }
}
