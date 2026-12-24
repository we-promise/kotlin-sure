package am.sure.core.reporting

import am.sure.core.session.ConnectionAction
import am.sure.core.session.ConnectionReport
import am.sure.core.session.PrivateStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.Executor

interface UsageSink : AutoCloseable {
    fun send(event: UsageEvent, anonymousId: UUID)
}

interface DiagnosticSink : AutoCloseable {
    fun send(record: DiagnosticRecord)
}

data class ReportingState(val usage: Boolean = false, val diagnostics: Boolean = false, val failed: Boolean = false)

/** Process-scoped. A serial executor orders opt-out, capture and identity changes off the UI thread. */
class Reporting(
    private val storage: PrivateStorage,
    private val worker: Executor = Executor { it.run() },
    private val startUsage: (() -> UsageSink)? = null,
    private val startDiagnostics: (() -> DiagnosticSink)? = null,
    private val newIdentity: () -> UUID = UUID::randomUUID,
) {
    val usageAvailable get() = startUsage != null
    val diagnosticsAvailable get() = startDiagnostics != null
    private val current = MutableStateFlow(ReportingState())
    val state = current.asStateFlow()
    private var identity: UUID? = null
    private var usage: UsageSink? = null
    private var diagnostic: DiagnosticSink? = null
    private var started = false
    private var lastScreen: UsageScreen? = null

    private fun enqueue(action: () -> Unit) {
        if (!usageAvailable && !diagnosticsAvailable) return
        worker.execute {
            try { action() } catch (_: Exception) {
                // Reporting must never interrupt setup, financial operations or logout.
                current.value = ReportingState(usage != null, diagnostic != null, failed = true)
            }
        }
    }

    private fun permitted(key: String): Boolean {
        val value = storage.read(key) ?: return true
        return value.contentEquals(byteArrayOf(1))
    }

    fun start() = enqueue {
        if (started) return@enqueue
        started = true
        var failed = false
        try {
            if (usageAvailable && permitted("reporting/usage")) {
                openUsage()
                capture(UsageEvent.opened)
            }
        } catch (_: Exception) { failed = true }
        try {
            if (diagnosticsAvailable && permitted("reporting/diagnostics")) {
                diagnostic = startDiagnostics?.invoke()
                diagnostic?.send(DiagnosticRecord.launched)
            }
        } catch (_: Exception) { failed = true }
        current.value = ReportingState(usage != null, diagnostic != null, failed)
    }

    private fun openUsage() {
        val saved = storage.read("reporting/anonymous")
        if (saved == null) rotate() else identity = UUID.fromString(saved.decodeToString())
        usage = startUsage?.invoke()
    }

    private fun rotate() {
        identity = null
        lastScreen = null
        val next = newIdentity()
        storage.replace("reporting/anonymous", next.toString().encodeToByteArray())
        identity = next
    }

    fun enableUsage(enabled: Boolean) = enqueue {
        if (!usageAvailable) return@enqueue
        if (!enabled) {
            val previous = usage
            usage = null
            identity = null
            lastScreen = null
            try {
                storage.replace("reporting/usage", byteArrayOf(0))
                storage.replace("reporting/anonymous", null)
            } finally { previous?.close() }
        } else if (usage == null) {
            storage.replace("reporting/usage", byteArrayOf(1))
            openUsage()
        }
        current.value = ReportingState(usage != null, diagnostic != null)
    }

    fun enableDiagnostics(enabled: Boolean) = enqueue {
        if (!diagnosticsAvailable) return@enqueue
        if (!enabled) {
            val previous = diagnostic
            diagnostic = null
            try { storage.replace("reporting/diagnostics", byteArrayOf(0)) } finally { previous?.close() }
        } else if (diagnostic == null) {
            storage.replace("reporting/diagnostics", byteArrayOf(1))
            diagnostic = startDiagnostics?.invoke()
        }
        current.value = ReportingState(usage != null, diagnostic != null)
    }

    private fun capture(event: UsageEvent?) {
        if (event != null) identity?.let { usage?.send(event, it) }
    }

    fun screen(screen: UsageScreen) = enqueue {
        if (screen != lastScreen && usage != null) {
            capture(UsageEvent.screen(screen))
            lastScreen = screen
        }
    }

    fun connection(report: ConnectionReport) {
        // Discard the local timing and address description before queuing either event.
        val event = UsageEvent.connection(report)
        val issue = DiagnosticRecord.connection(report)
        val committed = report.action != ConnectionAction.Check && report.problem == null
        enqueue {
            try { capture(event) } finally { if (committed && usage != null) rotate() }
        }
        record(issue)
    }

    fun loggedOut() = enqueue { if (usage != null) rotate() }
    fun record(issue: DiagnosticRecord?) {
        if (issue != null) enqueue { diagnostic?.send(issue) }
    }
}
