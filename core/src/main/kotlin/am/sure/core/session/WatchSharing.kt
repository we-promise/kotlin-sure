package am.sure.core.session

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.core.api.decode
import am.sure.core.api.wire
import am.sure.core.domain.Insight
import am.sure.wearlink.FeedCodec
import am.sure.wearlink.WatchInsight
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.time.Clock
import java.util.UUID

fun interface WatchTransport {
    /** Returns true when the Data Layer accepts the item. Delivery to a particular watch is asynchronous. */
    suspend fun replace(payload: ByteArray): Boolean
}

data class WatchStatus(val enabled: Boolean = false, val failed: Boolean = false, val clearing: Boolean = false)

/** Serializes clears and publications. Consent is bound to a committed connection on this phone. */
class WatchSharing(
    private val storage: PrivateStorage,
    private val transport: WatchTransport,
    private val clock: Clock,
    private val active: () -> String?,
    private val newStream: () -> String = { UUID.randomUUID().toString() },
) {
    @Serializable
    private class Grant(val stream: String, val revision: Long, val owner: String?, val clearing: Boolean)
    private val key = "wearSharing"
    private val lock = Mutex()
    private val amount = Regex("""\S*\d\S*""")

    private fun grant() = storage.read(key)?.let { decode<Grant>(it.decodeToString()) }
    private fun save(value: Grant) = storage.replace(key, wire.encodeToString(value).encodeToByteArray())

    private suspend fun clear(current: Grant): WatchStatus {
        val removed = Grant(current.stream, current.revision + 1, null, true)
        save(removed)
        val accepted = transport.replace(FeedCodec.encode(removed.stream, removed.revision, clock.millis(), null))
        if (accepted) save(Grant(removed.stream, removed.revision, null, false))
        return WatchStatus(failed = !accepted, clearing = !accepted)
    }

    /** Called on restore, logout, and replacement, including after an interrupted clear. */
    suspend fun reconcile(): WatchStatus = lock.withLock {
        val saved = grant() ?: return WatchStatus()
        if (saved.clearing || saved.owner != null && saved.owner != active()) return clear(saved)
        WatchStatus(enabled = saved.owner != null)
    }

    suspend fun disable(owner: String): WatchStatus = lock.withLock {
        val saved = grant() ?: return WatchStatus()
        if (saved.owner == null && !saved.clearing) return WatchStatus()
        if (saved.owner != null && owner != saved.owner) throw Failure(Problem.StaleSession)
        clear(saved)
    }

    suspend fun send(
        owner: String, read: Read<List<Insight>>, private: Boolean, confirmed: Boolean = false,
    ): WatchStatus = lock.withLock {
        if (owner != active()) throw Failure(Problem.StaleSession)
        val saved = grant()
        if (saved?.owner != owner && !confirmed) {
            if (saved != null && (saved.clearing || saved.owner != null)) return clear(saved)
            return WatchStatus()
        }
        val stream = saved?.stream ?: newStream()
        val revision = (saved?.revision ?: 0L) + 1
        fun display(value: String) = if (private) amount.replace(value, "••••") else value
        val records = read.value.map { WatchInsight(it.type, display(it.title), display(it.body), it.priority) }
        val payload = FeedCodec.encode(stream, revision, read.fetchedAt.toEpochMilli(), records)
        val next = Grant(stream, revision, owner, false)
        save(next)
        if (owner != active()) return clear(next)
        val accepted = transport.replace(payload)
        if (owner != active()) return clear(next)
        WatchStatus(enabled = true, failed = !accepted)
    }
}
