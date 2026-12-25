package am.sure.core

import am.sure.core.api.*
import am.sure.core.session.Connection
import kotlinx.coroutines.*
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlin.test.*

/** Only this loopback client trusts the ephemeral test certificate. No upstream network access. */
class HttpExchangeTest {
    private val peer = MockWebServer()
    private lateinit var endpoint: Server
    private lateinit var http: HttpExchange
    private lateinit var transport: Transport

    @BeforeTest fun start() {
        val identity = HeldCertificate.Builder().addSubjectAlternativeName("127.0.0.1").build()
        val certificates = HandshakeCertificates.Builder().heldCertificate(identity).build()
        val client = HandshakeCertificates.Builder().addTrustedCertificate(identity.certificate).build()
        // chunkedBody builds HTTP/1.1 framing, which does not exist on an HTTP/2 stream.
        peer.protocols = listOf(okhttp3.Protocol.HTTP_1_1)
        peer.useHttps(certificates.sslSocketFactory())
        peer.start(InetAddress.getByName("127.0.0.1"), 0)
        endpoint = Server.parse("https://127.0.0.1:${peer.port}/one%20house")
        http = HttpExchange(OkHttpClient.Builder().sslSocketFactory(client.sslSocketFactory(), client.trustManager))
        transport = Transport(BackendAccess { true }, http)
    }

    @AfterTest fun finish() = peer.close()

    private fun request() = assertNotNull(peer.takeRequest(4, TimeUnit.SECONDS))

    @Test fun providerAndAuthenticatedReadsUseSeparateHeadersAndDoNotAcceptCookies() = runBlocking {
        peer.enqueue(MockResponse.Builder()
            .addHeader("Set-Cookie", "mock=ignored; Secure; Path=/")
            .body("""{"providers":[]}""").build())
        peer.enqueue(MockResponse.Builder().body(fixture("accounts-empty")).build())
        val connection = Connection(Memory(), BackendAccess { true }, "test", "test", today, { id(1) }, http)
        assertTrue(connection.probe(endpoint).isEmpty())
        connection.apiKey(endpoint, "fake-value")
        val probe = request()
        assertEquals("/one%20house/api/v1/auth/sso_providers", probe.target)
        assertNull(probe.headers["X-Sure-Client"])
        assertNull(probe.headers["X-Api-Key"])
        assertNull(probe.headers["Authorization"])
        val read = request()
        assertEquals("/one%20house/api/v1/accounts?page=1&per_page=100", read.target)
        assertEquals("GET", read.method)
        assertEquals("fake-value", read.headers["X-Api-Key"])
        assertEquals("kotlin_mobile", read.headers["X-Sure-Client"])
        assertEquals("no-store", read.headers["Cache-Control"])
        assertNull(read.headers["Cookie"])
        assertNull(read.headers["Authorization"])
    }

    @Test fun oauthIdentifiesTheNativeClientOnlyAfterLogin() = runBlocking {
        peer.enqueue(MockResponse.Builder().body("""{"access_token":"sample","refresh_token":"refresh"}""").build())
        peer.enqueue(MockResponse.Builder().body(fixture("accounts-empty")).build())
        val connection = Connection(Memory(), BackendAccess { true }, "test", "test", today, { id(1) }, http)
        connection.password(endpoint, "test@example.invalid", "sample")
        assertNull(request().headers["X-Sure-Client"])
        val read = request()
        assertEquals("Bearer sample", read.headers["Authorization"])
        assertEquals(listOf("kotlin_mobile"), read.headers.values("X-Sure-Client"))
    }

    @Test fun serverRetryHeaderCannotRepeatAWriteInsideTheHttpClient() = runBlocking {
        for (method in listOf(Method.POST, Method.PATCH, Method.DELETE)) {
            peer.enqueue(MockResponse.Builder().code(503).addHeader("Retry-After", "0").body("{}").build())
            peer.enqueue(MockResponse.Builder().body("{}").build())
            fails(Problem.Server) { transport.send(endpoint, "transactions", method, body = "{}") }
            assertEquals(method.name, request().method)
            transport.send(endpoint, "accounts")
            assertEquals("GET", request().method)
        }
    }

    @Test fun onlyTypedTransportMayFollowRedirects() = runBlocking {
        peer.enqueue(MockResponse.Builder().code(307).addHeader("Location", "/redirect").build())
        peer.enqueue(MockResponse.Builder().body("{}").build())
        fails(Problem.Gateway) {
            transport.send(endpoint, "auth/login", Method.POST, body = """{"example":1}""")
        }
        assertEquals("""{"example":1}""", request().body?.utf8())
        assertEquals(1, peer.requestCount)
    }

    @Test fun fixedLengthAndStreamingBodiesHonorTheSameByteLimit() = runBlocking {
        val spec = CallSpec(endpoint.base, limit = 4)
        peer.enqueue(MockResponse.Builder().body("12345").build())
        peer.enqueue(MockResponse.Builder().chunkedBody("12345", 2).build())
        peer.enqueue(MockResponse.Builder().chunkedBody("1234", 2).build())
        repeat(2) { fails(Problem.TooLarge) { http.execute(spec) } }
        assertEquals("1234", http.execute(spec).text())
    }

    @Test fun proxyAuthenticationIsNeverAnOfflineReadOrBearerRefresh() = runBlocking {
        peer.enqueue(MockResponse.Builder().code(407).body("Gateway").build())
        fails(Problem.Gateway) { transport.send(endpoint, "accounts") }
        assertEquals(1, peer.requestCount)
    }

    @Test fun untrustedCertificateNeverReachesTheApplication() = runBlocking {
        peer.enqueue(MockResponse.Builder().body("{}").build())
        fails(Problem.Certificate) { HttpExchange().execute(CallSpec(endpoint.base)) }
        assertEquals(0, peer.requestCount)
    }

    @Test fun cancellationStopsAWaitingRead() = runBlocking {
        peer.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build())
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) { http.execute(CallSpec(endpoint.base)) }
        assertEquals("GET", request().method)
        withTimeout(2000) { waiting.cancelAndJoin() }
        assertTrue(waiting.isCancelled)
    }
}
