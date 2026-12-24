package am.sure.core.session

import am.sure.core.api.decode
import am.sure.core.api.uuid
import am.sure.core.api.wire
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/** Belongs to one committed connection, including across access token rotation. */
class SessionPreferences internal constructor(private val owner: Downloads) {
    @Serializable
    @ConsistentCopyVisibility
    data class Values internal constructor(
        internal val connection: String,
        val opened: Boolean = false,
        val transactionAccount: String? = null,
    )

    private fun load(): Values {
        owner.current()
        val saved = owner.storage.read(key)
        if (saved != null) {
            val decoded = decode<Values>(saved.decodeToString())
            if (decoded.connection == owner.sessionId) return decoded
        }
        return Values(owner.sessionId)
    }

    suspend fun current() = owner.lock.withLock { load() }
    suspend fun finishSetup() = update { it.copy(opened = true) }
    suspend fun rememberTransactionAccount(id: String) = update { it.copy(transactionAccount = id.uuid()) }

    private suspend fun update(change: (Values) -> Values) = owner.lock.withLock {
        val updated = change(load())
        owner.storage.replace(key, wire.encodeToString(updated).encodeToByteArray())
    }

    internal companion object { const val key = "sessionPreferences" }
}
