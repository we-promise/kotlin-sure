package am.sure.insights

import am.sure.core.api.*
import am.sure.core.session.Connection
import am.sure.core.session.PrivateStorage
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import kotlin.test.*

/** Runs against both Android variants with their real access policy and a local exchange. */
class AndroidBackendAccessTest {
    private val storage = object : PrivateStorage {
        private val values = mutableMapOf<String, ByteArray>()
        override fun read(key: String) = values[key]
        override fun replace(key: String, bytes: ByteArray?) {
            if (bytes == null) values.remove(key) else values[key] = bytes
        }
        override fun clearDownloads(groups: Set<String>, keeping: Set<String>) = Unit
    }
    private val clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)

    @Test fun selfHostedSetupVerifiesTheChosenServerAndRestoresIt() = runTest {
        val server = Server.parse("finance.example:9443/family")
        val calls = mutableListOf<CallSpec>()
        val exchange = Exchange { call ->
            calls.add(call)
            assertEquals("https", call.url.scheme)
            assertEquals("finance.example", call.url.host)
            assertEquals(9443, call.url.port)
            val json = when (call.url.encodedPath) {
                "/family/api/v1/auth/sso_providers" -> {
                    assertNull(call.authorization)
                    """{"providers":[]}"""
                }
                "/family/api/v1/accounts" -> {
                    assertEquals("X-Api-Key" to "synthetic", call.authorization)
                    """{"accounts":[],"pagination":{"page":1,"per_page":25,"total_count":0,"total_pages":1}}"""
                }
                else -> fail("Unexpected setup request")
            }
            Answer(200, json.encodeToByteArray())
        }
        fun connect() = Connection(storage, AndroidBackendAccess(), "test", BuildConfig.VERSION_NAME, clock,
            { "00000000-0000-4000-8000-000000000001" }, exchange)
        val connection = connect()
        assertTrue(connection.selfHostedAvailable)
        assertTrue(connection.probe(server).isEmpty())
        val client = connection.apiKey(server, "synthetic")
        val restored = assertNotNull(connect().restore())
        assertEquals(server, restored.server)
        assertEquals(client.connectionId, restored.connectionId)
        restored.accounts()
        assertEquals(3, calls.size)
    }
}
