package am.sure.wearlink

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The only app data crossing the phone/watch boundary. Never add a session or server identifier. */
@Serializable
data class WatchInsight(val type: String, val title: String, val body: String, val priority: String)

@Serializable
data class InsightFeed(
    val version: Int,
    val stream: String,
    val revision: Long,
    val updatedAt: Long,
    val sharing: Boolean,
    val records: List<WatchInsight>,
    val moreOnPhone: Boolean,
)

object FeedCodec {
    const val path = "/sure/insights/v1"
    private const val limit = 90 * 1024
    private const val recordLimit = 64
    private val identifier = Regex("[a-zA-Z0-9-]{1,64}")
    private val json = Json

    private fun InsightFeed.valid() = version == 1 && revision > 0 && identifier.matches(stream) &&
        updatedAt in 0L..253_402_300_799_999L && (sharing || records.isEmpty() && !moreOnPhone) &&
        records.size <= recordLimit && records.all {
            it.title.length <= 1024 && it.body.length <= 16_384 && it.type.length <= 128 && it.priority.length <= 64
        }

    /** Keep complete records within the Data Layer limit. Never cut a sentence or a monetary figure. */
    fun encode(stream: String, revision: Long, time: Long, records: List<WatchInsight>?): ByteArray {
        val available = records.orEmpty()
        val rows = available.take(recordLimit).filter {
            it.title.length <= 1024 && it.body.length <= 16_384 && it.type.length <= 128 && it.priority.length <= 64
        }
        fun packet(size: Int): ByteArray {
            val value = InsightFeed(1, stream, revision, time, records != null, rows.take(size), size < available.size)
            require(value.valid())
            return json.encodeToString(value).encodeToByteArray()
        }
        var low = 0
        var high = rows.size
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (packet(middle).size <= limit) low = middle else high = middle - 1
        }
        return packet(low)
    }

    fun decode(bytes: ByteArray): InsightFeed? {
        if (bytes.size !in 1..limit) return null
        return try {
            json.decodeFromString<InsightFeed>(bytes.decodeToString(throwOnInvalidSequence = true)).takeIf { it.valid() }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: java.nio.charset.CharacterCodingException) {
            null
        }
    }
}

/** A delayed message must never make an old insight reappear after a clear. */
class FeedReceiver {
    private val retired = mutableSetOf<String>()
    private var last: InsightFeed? = null

    @Synchronized
    fun accept(bytes: ByteArray): InsightFeed? {
        val next = FeedCodec.decode(bytes) ?: return last
        val previous = last
        if (next.stream in retired) return previous
        if (previous != null) {
            if (previous.stream == next.stream && next.revision <= previous.revision) return previous
            if (previous.stream != next.stream) retired.add(previous.stream)
        }
        last = next
        return next
    }
}
