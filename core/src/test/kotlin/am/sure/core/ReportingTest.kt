package am.sure.core

import am.sure.core.api.*
import am.sure.core.reporting.*
import am.sure.core.session.*
import java.time.Duration
import java.util.UUID
import kotlin.test.*

class ReportingTest {
    private val storage = Memory()
    private val usage = mutableListOf<Pair<UsageEvent, UUID>>()
    private val issues = mutableListOf<DiagnosticRecord>()
    private var identities = 0
    private var usageCloses = 0
    private var diagnosticCloses = 0

    private fun configured() = Reporting(
        storage,
        startUsage = { object : UsageSink {
            override fun send(event: UsageEvent, anonymousId: UUID) { usage.add(event to anonymousId) }
            override fun close() { usageCloses++ }
        } },
        startDiagnostics = { object : DiagnosticSink {
            override fun send(record: DiagnosticRecord) { issues.add(record) }
            override fun close() { diagnosticCloses++ }
        } },
        newIdentity = { UUID.fromString(id(++identities)) },
    )

    private fun report(problem: Problem? = null, action: ConnectionAction = ConnectionAction.Password) =
        ConnectionReport(action, false, problem, AddressKind(HostKind.Tailscale, true, true),
            401, 2, today.instant(), Duration.ofSeconds(177))

    @Test fun anUnconfiguredBuildNeverCreatesAnAnonymousIdentityOrPreferences() {
        val reporting = Reporting(storage)
        reporting.start()
        reporting.screen(UsageScreen.Setup)
        reporting.connection(report())
        reporting.enableUsage(true)
        reporting.enableDiagnostics(true)
        assertEquals(ReportingState(), reporting.state.value)
        assertTrue(storage.values.isEmpty())
    }

    @Test fun appLaunchIsOnceAndConnectionsRotateOnlyAfterASuccessfulSignIn() {
        val reporting = configured()
        reporting.start()
        reporting.start()
        reporting.screen(UsageScreen.Setup)
        reporting.screen(UsageScreen.Setup)
        reporting.connection(report(null, ConnectionAction.Check))
        reporting.connection(report(Problem.InvalidCode))
        reporting.connection(report())
        reporting.screen(UsageScreen.Home)
        reporting.loggedOut()
        reporting.screen(UsageScreen.Setup)
        assertEquals(listOf("app_opened", "\$screen", "server_check_succeeded", "sign_in_failed",
            "sign_in_succeeded", "\$screen", "\$screen"), usage.map { it.first.name })
        assertEquals(listOf("app.launched", "sign_in.failed"), issues.map { it.name })
        assertEquals((List(5) { 1 } + listOf(2, 3)).map(::id), usage.map { it.second.toString() })
        assertEquals(mapOf("method" to "password", "failure" to "second_factor_rejected",
            "server" to "own"), usage[3].first.fields)
        val restored = configured()
        restored.start()
        assertEquals(id(3), usage.last().second.toString())
    }

    @Test fun optOutPersistsAcrossLaunchAndLogoutAndRemovesTheIdentifier() {
        val reporting = configured()
        reporting.start()
        reporting.enableUsage(false)
        reporting.connection(report(Problem.Scope))
        assertEquals(1, usage.size)
        assertEquals("permission", issues.last().tags["failure"])
        reporting.enableDiagnostics(false)
        reporting.loggedOut()
        reporting.connection(report(Problem.Dns, ConnectionAction.Check))
        assertEquals(2, issues.size)
        assertEquals(1, usageCloses)
        assertEquals(1, diagnosticCloses)
        assertNull(storage.read("reporting/anonymous"))
        val restored = configured()
        restored.start()
        assertEquals(ReportingState(), restored.state.value)
        restored.enableUsage(true)
        restored.screen(UsageScreen.Activity)
        assertNotEquals(usage.first().second, usage.last().second)
        assertEquals(ReportingState(usage = true), restored.state.value)
    }

    @Test fun connectionFiltersOmitLocalDetailsAndIntermediateSteps() {
        for (problem in listOf(Problem.CodeRequired, Problem.StaleSession)) {
            assertNull(UsageEvent.connection(report(problem)))
            assertNull(DiagnosticRecord.connection(report(problem)))
        }
        val error = report(Problem.Gateway, ConnectionAction.Check)
        assertEquals(mapOf("failure" to "sign_in_gateway"), UsageEvent.connection(error)?.fields)
        assertEquals(mapOf("failure" to "sign_in_gateway", "attempts" to "2", "http_status" to "401"),
            DiagnosticRecord.connection(error)?.tags)
        assertNull(DiagnosticRecord.connection(report()))
        assertEquals(listOf("overview", "activity", "budget", "assistant", "more", "connection_settings", "sign_in", "onboarding"),
            UsageScreen.entries.map { UsageEvent.screen(it).fields.getValue("\$screen_name") })
    }

    @Test fun cachedTransactionsAreSilentAndBudgetReportsIncludeDownloadAvailability() {
        assertNull(DiagnosticRecord.transactions(HistoryScope.Account, Problem.Timeout, true))
        assertNull(DiagnosticRecord.transactions(HistoryScope.Account, Problem.StaleSession, false))
        assertEquals(mapOf("scope" to "recent_activity", "source" to "sure", "failure" to "offline"),
            DiagnosticRecord.transactions(HistoryScope.Recent, Problem.Offline, false)?.tags)
        assertEquals(mapOf("failure" to "offline", "downloaded_data" to "available"),
            DiagnosticRecord.budget(Problem.Offline, true)?.tags)
        assertEquals("none", DiagnosticRecord.budget(Problem.Server, false)?.tags?.get("downloaded_data"))
    }

    @Test fun unreadablePreferencesNeverInitializeAnSdk() {
        var starts = 0
        val broken = object : PrivateStorage by storage {
            override fun read(key: String): ByteArray = throw Failure(Problem.Storage)
        }
        val app = Reporting(broken,
            startUsage = { starts++; error("unexpected usage setup") },
            startDiagnostics = { starts++; error("unexpected diagnostic setup") })
        app.start()
        assertEquals(0, starts)
        assertEquals(ReportingState(failed = true), app.state.value)
    }
}
