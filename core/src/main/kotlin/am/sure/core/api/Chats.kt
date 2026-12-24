package am.sure.core.api

import am.sure.core.domain.*
import am.sure.core.session.Authorized
import am.sure.core.session.Read
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

class Chats internal constructor(
    private val auth: Authorized,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val attempts: Int = 12,
) {
    suspend fun list(): Read<List<Conversation>> = auth.downloads.read("chats/index") {
        pages<Summary>(id = { it.id }, chat = true) { number ->
            val data = decode<ChatPage>(auth.request("chats", query = listOf("page" to number.toString())))
            data.chats to data.pagination
        }.map {
            requireData(it.message_count >= 0)
            Conversation(it.id.uuid(), it.title, (it.last_message_at ?: it.updated_at).instant(),
                it.message_count, Destination.Server)
        }.sortedByDescending { it.updated }
    }

    suspend fun open(id: String): Read<ThreadDetail> =
        auth.downloads.read("chats/${id.uuid()}") { live(id.uuid()) }

    private suspend fun live(id: String): ThreadDetail {
        var first: ChatDTO? = null
        val all = pages<MessageDTO>(id = { it.id }, chat = true) { number ->
            val query = listOf("page" to number.toString())
            val data = decode<ChatDTO>(auth.request("chats/$id", query = query))
            requireData(data.id.uuid() == id)
            if (!data.error.isNullOrBlank()) throw Failure(Problem.Server)
            if (first == null) first = data
            data.messages to (data.pagination ?: throw Failure(Problem.Malformed))
        }.map { it.record() }
        val chat = first ?: throw Failure(Problem.Malformed)
        return ThreadDetail(chat.summary(all.size), all)
    }

    suspend fun create(title: String): Conversation {
        validInput(title.isNotBlank())
        val body = wire.encodeToString(Title(title.trim()))
        val created = decode<ChatDTO>(auth.request("chats", Method.POST, body = body, expected = setOf(201)))
        auth.downloads.invalidate("chats")
        return created.summary(created.messages.size)
    }

    suspend fun rename(id: String, title: String) {
        validInput(title.isNotBlank())
        auth.request("chats/${id.uuid()}", Method.PATCH, body = wire.encodeToString(Title(title.trim())))
        auth.downloads.invalidate("chats")
    }

    suspend fun delete(id: String) {
        auth.request("chats/${id.uuid()}", Method.DELETE, expected = setOf(200, 204))
        auth.downloads.invalidate("chats")
    }

    suspend fun send(id: String, text: String, accepted: suspend (Message) -> Unit = {}): ThreadDetail {
        validInput(text.isNotBlank())
        val chatId = id.uuid()
        val prior = live(chatId).messages.mapTo(mutableSetOf()) { it.id }
        val body = wire.encodeToString(Submission(text.trim()))
        val answer = auth.request("chats/$chatId/messages", Method.POST, body = body, expected = setOf(201))
        val submitted = decode<MessageDTO>(answer)
        requireData(submitted.chat_id?.uuid() == chatId && submitted.role == "user" &&
            submitted.ai_response_status in listOf(null, "pending", "complete", "failed"))
        auth.downloads.invalidate("chats")
        accepted(submitted.record())
        if (submitted.ai_response_status == "failed") throw Failure(Problem.Server)
        var wait = 1000L
        repeat(attempts) { index ->
            if (index > 0) {
                pause(wait)
                wait = minOf(5000L, wait * 2)
            }
            val detail = auth.downloads.read("chats/$chatId") { live(chatId) }
            detail.fallback?.let { throw Failure(it) }
            val messages = detail.value.messages
            val sent = messages.indexOfFirst { it.id == submitted.id }
            if (sent >= 0 && messages.drop(sent + 1).any { !it.fromUser && it.id !in prior && it.text.isNotBlank() }) {
                return detail.value
            }
        }
        throw Failure(Problem.Pending)
    }
}

@Serializable private class Title(val title: String)
@Serializable private class Submission(val content: String)
@Serializable private class ChatPage(val chats: List<Summary>, val pagination: Page)
@Serializable private class Summary(
    val id: String, val title: String, val last_message_at: String? = null, val updated_at: String, val message_count: Int,
)
@Serializable private class ChatDTO(
    val id: String, val title: String, val error: String? = null, val updated_at: String,
    val messages: List<MessageDTO>, val pagination: Page? = null,
) {
    fun summary(count: Int) = Conversation(id.uuid(), title, updated_at.instant(), count, Destination.Server)
}
@Serializable private class MessageDTO(
    val id: String, val type: String, val role: String, val content: String, val created_at: String,
    val chat_id: String? = null, val ai_response_status: String? = null,
) {
    fun record(): Message {
        requireData(role in listOf("user", "assistant") && type == "${role}_message")
        return Message(id.uuid(), content, role == "user", created_at.instant())
    }
}
