package am.sure.core

import am.sure.core.api.*
import am.sure.core.session.*
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

internal val today: Clock = Clock.fixed(Instant.parse("2026-08-27T12:00:00Z"), ZoneOffset.UTC)
internal val server = Server.parse("sure.example")
internal fun fixture(name: String) = checkNotNull(Fake::class.java.getResource("/fixtures/$name.json")).readText()
internal fun response(body: String = "", status: Int = 200) = Answer(status, body.toByteArray())
internal fun sample(name: String, status: Int = 200) = response(fixture(name), status)
internal fun id(number: Int) = "00000000-0000-4000-8000-" + number.toString().padStart(12, '0')

internal class Memory : PrivateStorage {
    val values = mutableMapOf<String, ByteArray>()
    var refuseSession = false
    override fun read(key: String) = values[key]
    override fun replace(key: String, bytes: ByteArray?) {
        if (key == "session" && refuseSession) throw Failure(Problem.Storage)
        if (bytes == null) values.remove(key) else values[key] = bytes
    }
    override fun clearDownloads(groups: Set<String>, keeping: Set<String>) {
        values.keys.removeAll { it !in keeping && it.startsWith("cache/") && (groups.isEmpty() || it.split('/')[2] in groups) }
    }
}

internal class Fake(val memory: Memory = Memory()) : Exchange {
    var entitled = true
    var sequence = 0
    val calls = mutableListOf<CallSpec>()
    val queue = ArrayDeque<suspend (CallSpec) -> Answer>()
    val connection = Connection(memory, BackendAccess { entitled }, "test", "test", today, { id(++sequence) }, this)
    fun give(vararg names: String) = names.forEach { name -> queue.add { sample(name) } }
    fun reply(answer: Answer) { queue.add { answer } }
    fun offline() { queue.add { throw Failure(Problem.Offline) } }
    override suspend fun execute(spec: CallSpec): Answer {
        calls.add(spec)
        return queue.removeFirstOrNull()?.invoke(spec) ?: error("Unexpected request")
    }
    suspend fun signedIn(): SureClient {
        give("accounts-empty")
        return connection.apiKey(server, "test-only")
    }
}

internal inline fun fails(problem: Problem, block: () -> Unit) {
    assertEquals(problem, assertFailsWith<Failure> { block() }.problem)
}
