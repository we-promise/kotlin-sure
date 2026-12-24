package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*


class ConnectionReportTest {
    private val reports = mutableListOf<ConnectionReport>()

    @Test fun shapeReportsAreFixedAndDoNotRetainHostOrPath() = runTest {
        val fake = Fake()
        for ((raw, kind) in mapOf("private.ts.net:9443/private" to HostKind.Tailscale,
            "192.0.2.1:9443/private" to HostKind.IP, "[2001:db8::1]:9443/private" to HostKind.IP,
            "kitchen.home.arpa:9443/private" to HostKind.Local, "private.example:9443/private" to HostKind.Domain)) {
            fake.reply(response("""{"providers":[]}"""))
            reportConnection(today, ConnectionAction.Check, false, false, reports::add) {
                withContext(Dispatchers.Default) { fake.connection.probe(Server.parse(raw)) }
            }
            val report = reports.last()
            assertEquals(AddressKind(kind, true, true), report.kind)
            assertEquals(200, report.status)
            assertEquals(1, report.attempts)
            for (privateValue in listOf(raw, "kitchen", "private", "9443", "192.0.2", "db8", "ts.net")) {
                assertFalse(privateValue in report.description())
                assertFalse(privateValue in report.toString())
            }
        }
    }

    @Test fun listingStatusSurvivesFallbackAndTransportRetry() = runTest {
        val fake = Fake()
        fake.reply(response("untrusted message", 503))
        fake.queue.add { throw Failure(Problem.Timeout) }
        fake.queue.add { throw Failure(Problem.Refused) }
        fails(Problem.Refused) {
            reportConnection(today, ConnectionAction.Check, false, false, reports::add) { fake.connection.probe(server) }
        }
        val report = reports.single()
        assertEquals(503, report.status)
        assertEquals(2, report.attempts)
        assertEquals(Problem.Refused, report.problem)
        assertFalse("untrusted" in report.description())
    }

    @Test fun requestingACodeIsNotAFailedSignInButARejectedCodeIs() = runTest {
        val fake = Fake()
        repeat(2) { fake.reply(response("""{"mfa_required":true}""", 401)) }
        fails(Problem.CodeRequired) {
            reportConnection(today, ConnectionAction.Password, false, false, reports::add) {
                fake.connection.password(server, "private@example.invalid", "private")
            }
        }
        assertTrue(reports.isEmpty())
        fails(Problem.InvalidCode) {
            reportConnection(today, ConnectionAction.Password, false, true, reports::add) {
                fake.connection.password(server, "private@example.invalid", "private", "123456")
            }
        }
        val report = reports.single()
        assertEquals(401, report.status)
        assertEquals(Problem.InvalidCode, report.problem)
        assertTrue(listOf("private", "example", "123456").none { it in report.description() })
    }

    @Test fun cancellationCreatesNoRecord() = runTest {
        val started = CompletableDeferred<Unit>()
        val pending = launch {
            reportConnection(today, ConnectionAction.Check, false, false, reports::add) {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        pending.cancelAndJoin()
        assertTrue(reports.isEmpty())
    }
}
