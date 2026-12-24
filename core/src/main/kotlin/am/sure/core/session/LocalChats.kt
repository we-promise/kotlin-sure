package am.sure.core.session

import am.sure.core.api.*
import am.sure.core.domain.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.time.Clock
import java.util.UUID

/** Local transcripts have no server destination or automatic fallback. */
class LocalChats private constructor(
    private val storage: PrivateStorage,
    private val assistant: DeviceAssistant,
    private val clock: Clock,
    private val id: () -> String,
    private val owner: Downloads?,
) {
    constructor(storage: PrivateStorage, assistant: DeviceAssistant, clock: Clock,
                id: () -> String = { UUID.randomUUID().toString() }) : this(storage, assistant, clock, id, null)

    fun forSession(client: SureClient) = LocalChats(storage, assistant, clock, id, client.auth.downloads)

    @Serializable private class History(val connection: String?, val items: List<ThreadDetail>)
    internal companion object { const val key = "localChats" }
    private val lock = owner?.lock ?: Mutex()
    private var version = 0L
    private fun load(): List<ThreadDetail> {
        owner?.current()
        val data = storage.read(key) ?: return emptyList()
        val saved = decode<History>(data.decodeToString())
        return if (saved.connection == owner?.sessionId) saved.items else emptyList()
    }
    private fun save(items: List<ThreadDetail>) {
        owner?.current()
        val contents = History(owner?.sessionId, items)
        storage.replace(key, if (items.isEmpty()) null else wire.encodeToString(contents).encodeToByteArray())
        version++
    }

    suspend fun availability(): ModelAvailability {
        owner?.current()
        return assistant.availability().also { owner?.current() }
    }

    /** This operation has no question, conversation or financial context. */
    suspend fun download(progress: suspend (Long, Long?) -> Unit): ModelAvailability {
        owner?.current()
        return assistant.download(progress).also { owner?.current() }
    }

    suspend fun list() = lock.withLock { load().map { it.chat } }

    suspend fun open(id: String) = lock.withLock {
        load().singleOrNull { it.chat.id == id } ?: throw Failure(Problem.Unavailable)
    }

    suspend fun send(chatId: String?, text: String, context: String): ThreadDetail {
        validInput(text.isNotBlank())
        val (previous, ticket) = lock.withLock {
            val old = if (chatId == null) null else load().singleOrNull { it.chat.id == chatId }
                ?: throw Failure(Problem.Unavailable)
            old to version
        }
        val sent = Message(id(), text.trim(), true, clock.instant())
        val history = previous?.messages.orEmpty()
        val result = assistant.respond(sent.text, history, context)
        currentCoroutineContext().ensureActive()
        if (result.isBlank()) throw Failure(Problem.Unavailable)
        val reply = Message(id(), result, false, clock.instant())
        val messages = history + sent + reply
        val chat = Conversation(chatId ?: id(), previous?.chat?.title ?: sent.text.conversationTitle(),
            reply.sent, messages.size, Destination.Device)
        val detail = ThreadDetail(chat, messages)
        return lock.withLock {
            if (ticket != version) throw Failure(Problem.StaleSession)
            save(listOf(detail) + load().filterNot { it.chat.id == chat.id })
            detail
        }
    }

    suspend fun rename(id: String, name: String) = lock.withLock {
        validInput(name.isNotBlank())
        save(load().map { if (it.chat.id == id) it.copy(chat = it.chat.copy(title = name.trim())) else it })
    }

    suspend fun delete(id: String) = lock.withLock { save(load().filterNot { it.chat.id == id }) }
    suspend fun clear() = lock.withLock { save(emptyList()) }
}
