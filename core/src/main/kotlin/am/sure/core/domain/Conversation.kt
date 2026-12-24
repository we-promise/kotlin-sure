@file:kotlinx.serialization.UseSerializers(TimeCodec::class)
package am.sure.core.domain

import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant

@Serializable enum class Destination { Server, Device }

@Serializable data class Conversation(
    val id: String, val title: String, val updated: Instant, val count: Int, val destination: Destination,
) {
    fun canResume(now: Instant) = updated <= now && Duration.between(updated, now) < Duration.ofMinutes(10)
}

@Serializable data class Message(val id: String, val text: String, val fromUser: Boolean, val sent: Instant)
@Serializable data class ThreadDetail(val chat: Conversation, val messages: List<Message>)

// Keep Android’s UTF-16 pairs and combining characters intact when starting a thread.
fun String.conversationTitle(): String {
    if (length <= 60) return this
    val iterator = java.text.BreakIterator.getCharacterInstance().apply { setText(this@conversationTitle) }
    val stop = iterator.next(60)
    return if (stop == java.text.BreakIterator.DONE) this else substring(0, stop)
}

enum class ModelAvailability { Available, Downloadable, Downloading, Unsupported }

fun interface DeviceAssistant {
    suspend fun availability(): ModelAvailability = ModelAvailability.Available
    suspend fun download(progress: suspend (received: Long, total: Long?) -> Unit): ModelAvailability =
        ModelAvailability.Unsupported
    suspend fun respond(question: String, previous: List<Message>, context: String): String
}
