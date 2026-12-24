package am.sure.core.session

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.core.api.decode
import am.sure.core.api.wire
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
    fun clearDownloads(groups: Set<String> = emptySet())
}

data class Read<T>(val value: T, val fetchedAt: Instant, val fallback: Problem? = null)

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
    private val revisions = mutableMapOf<String, Long>()
    private fun revision(key: String) = generation to (revisions[key.substringBefore('/')] ?: 0L)
    private fun advance(group: String) { revisions[group] = (revisions[group] ?: 0L) + 1 }
    fun current() {
        if (!isCurrent()) throw Failure(Problem.StaleSession)
    }

    suspend fun invalidate(vararg groups: String) = lock.withLock {
        current()
        if (groups.isEmpty()) generation++ else groups.forEach(::advance)
        storage.clearDownloads(groups.toSet())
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
            storage.replace(file, null)
        }
    }

    suspend inline fun <reified T> read(key: String, crossinline load: suspend () -> T): Read<T> {
        val file = "cache/$sessionId/$key"
        val started = lock.withLock { current(); revision(key) }
        val live = try {
            load()
        } catch (failure: Failure) {
            if (!failure.problem.permitsOfflineRead) throw failure
            currentCoroutineContext().ensureActive()
            return lock.withLock {
                current()
                if (started != revision(key)) throw failure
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
                } catch (error: Failure) {
                    if (error.problem != Problem.Storage) throw error
                }
            }
        }
        return Read(live, now)
    }
}
