package am.sure.insights.platform

import am.sure.core.api.Problem
import am.sure.core.reporting.*
import io.sentry.*
import io.sentry.protocol.*
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.*

class ReportingAdapterTest {
    @Test fun captureOnlyContainsTheApprovedAnonymousScreenFields() {
        val sent = CountDownLatch(1)
        val requests = mutableListOf<okhttp3.Request>()
        // Terminate at the application interceptor. No DNS resolution or network requests.
        val mock = OkHttpClient.Builder().addInterceptor { chain ->
            requests.add(chain.request())
            sent.countDown()
            Response.Builder().request(chain.request()).code(200).protocol(Protocol.HTTP_1_1)
                .message("OK").body("{}".toResponseBody()).build()
        }
        val anonymous = UUID(1, 2)
        val example = "phc_" + "0".repeat(16)
        ExplicitUsage(example, "https://ingest.example.invalid", mock).use { sink ->
            sink.send(UsageEvent.screen(UsageScreen.Home), anonymous)
            assertTrue(sent.await(2, TimeUnit.SECONDS))
            val request = requests.single()
            assertEquals("https://ingest.example.invalid/i/v0/e/", request.url.toString())
            assertNull(request.header("Authorization"))
            assertNull(request.header("X-Api-Key"))
            val body = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            val payload = Json.parseToJsonElement(body).jsonObject
            assertEquals(setOf("api_key", "distinct_id", "event", "properties"), payload.keys)
            assertEquals(anonymous.toString(), payload.getValue("distinct_id").jsonPrimitive.content)
            assertEquals("\$screen", payload.getValue("event").jsonPrimitive.content)
            assertEquals(buildJsonObject {
                put("\$geoip_disable", true)
                put("\$process_person_profile", false)
                put("\$screen_name", "overview")
            }, payload["properties"])
        }
    }

    @Test fun invalidHostsAndNonProjectTokensCannotStartCapture() {
        val sample = "phc_" + "0".repeat(16)
        for (host in listOf("http://host", "https://user@host", "https://host/path", "https://host/?q=1"))
            assertFailsWith<IllegalArgumentException> { ExplicitUsage(sample, host) }
        assertFailsWith<IllegalArgumentException> { ExplicitUsage("unrecognized", "https://example.invalid") }
    }

    private fun sensitive(): SentryEvent = SentryEvent().apply {
        user = User().apply { email = "private@example.invalid" }
        request = Request().apply { url = "https://personal.example.invalid" }
        addBreadcrumb(Breadcrumb("private navigation"))
        setTag("merchant", "private merchant")
        setExtra("note", "private notes")
        serverName = "private server"
        message = Message().apply { formatted = "private text" }
    }

    @Test fun arbitraryReportsAreDroppedAndClassifiedOnesAreRebuilt() {
        val raw = sensitive()
        assertNull(cleanEvent(raw, null))
        val record = DiagnosticRecord.transactions(HistoryScope.Account, Problem.Scope, false)!!
        val filtered = assertNotNull(cleanEvent(raw, record))
        assertNull(filtered.request)
        assertNull(filtered.user)
        assertNull(filtered.serverName)
        assertTrue(filtered.breadcrumbs.isNullOrEmpty())
        assertTrue(filtered.extras.isNullOrEmpty())
        assertEquals(record.tags, filtered.tags)
        assertEquals("transactions.load_failed", filtered.message?.formatted)
        assertEquals(listOf("transactions.load_failed", "sure", "account", "permission"), filtered.fingerprints)
    }

    @Test fun fatalErrorsRetainOnlyAppFrameLocations() {
        val raw = sensitive()
        raw.exceptions = listOf(SentryException().apply {
            value = "sensitive account"
            type = "PrivateFailure"
            mechanism = Mechanism().also { it.setHandled(false); it.type = "test" }
            stacktrace = SentryStackTrace(listOf(
                SentryStackFrame().apply { module = "other.vendor"; function = "ignored" },
                SentryStackFrame().apply {
                    module = "am.sure.insights.ui.HomeKt"
                    function = "Home"
                    lineno = 42
                    filename = "/private/filename.kt"
                    vars = mapOf("source" to "sensitive data")
                }
            ))
        })
        val filtered = assertNotNull(cleanEvent(raw, null))
        assertNull(filtered.request)
        assertNull(filtered.user)
        assertNull(filtered.message)
        assertEquals(SentryLevel.FATAL, filtered.level)
        val crash = filtered.exceptions!!.single()
        assertNull(crash.value)
        assertEquals("UncaughtException", crash.type)
        val frame = crash.stacktrace!!.frames!!.single()
        assertEquals("Home", frame.function)
        assertEquals(42, frame.lineno)
        assertNull(frame.filename)
        assertNull(frame.vars)
    }

    @Test fun logFilteringDropsFreeTextAndDiscardsArbitraryAttributes() {
        val raw = SentryLogEvent(SentryId(), 12.0, "personal", SentryLogLevel.INFO)
        raw.setAttribute("arbitrary", SentryLogEventAttributeValue("string", "not allowed"))
        assertNull(cleanLog(raw))
        raw.body = "app.launched"
        assertTrue(cleanLog(raw)?.attributes.isNullOrEmpty())
        raw.body = "cleanup.failed"
        val fixed = assertNotNull(cleanLog(raw))
        assertEquals("operation", fixed.attributes?.keys?.single())
        assertEquals("app_data_reset", fixed.attributes?.get("operation")?.value)
    }
}
