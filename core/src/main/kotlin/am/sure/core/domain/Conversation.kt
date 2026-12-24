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

enum class ModelAvailability { Available, Downloadable, Downloading, Unsupported }

fun interface DeviceAssistant {
    suspend fun availability(): ModelAvailability = ModelAvailability.Available
    suspend fun download(progress: suspend (received: Long, total: Long?) -> Unit): ModelAvailability =
        ModelAvailability.Unsupported
    suspend fun respond(question: String, previous: List<Message>, context: String): String
}
