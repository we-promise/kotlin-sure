package am.sure.insights.platform

import am.sure.core.reporting.DiagnosticRecord
import am.sure.core.reporting.DiagnosticSink
import am.sure.insights.BuildConfig
import io.sentry.*
import io.sentry.protocol.Message
import io.sentry.protocol.SentryException
import io.sentry.protocol.SentryStackFrame
import io.sentry.protocol.SentryStackTrace

private const val RECORD = "am.sure.diagnostic"

internal class CrashReports(dsn: String) : DiagnosticSink {
    init { Sentry.init { options -> configureDiagnostics(options, dsn) } }

    override fun send(record: DiagnosticRecord) {
        if (record == DiagnosticRecord.launched || record == DiagnosticRecord.cleanupFailed) {
            Sentry.logger().info(record.name)
        } else {
            Sentry.captureEvent(SentryEvent(), Hint().apply { set(RECORD, record) })
        }
    }

    override fun close() = Sentry.close()
}

internal fun configureDiagnostics(options: SentryOptions, publicDsn: String) = with(options) {
    dsn = publicDsn
    setDebug(false)
    setEnableExternalConfiguration(false)
    dataCollection.apply {
        userInfo = false
        filePaths = false
        databaseQueryData = false
        cookies = KeyValueCollectionBehavior.off()
        urlQueryParams = KeyValueCollectionBehavior.off()
        httpBodies = emptySet()
    }
    setAttachThreads(false)
    setAttachServerName(false)
    setAttachStacktrace(false)
    setSendModules(false)
    setSendClientReports(false)
    setEnableShutdownHook(false)
    setEnableScopePersistence(false)
    setEnableBackpressureHandling(false)
    setEnableAutoSessionTracking(false)
    setEnableUserInteractionTracing(false)
    setEnableUserInteractionBreadcrumbs(false)
    setEnableScreenTracking(false)
    setPrintUncaughtStackTrace(false)
    setMaxBreadcrumbs(0)
    setTracePropagationTargets(emptyList())
    setBeforeBreadcrumb { _, _ -> null }
    setBeforeSendTransaction { _, _ -> null }
    setBeforeSend { incoming, hint ->
        try { cleanEvent(incoming, hint.get(RECORD) as? DiagnosticRecord) } catch (_: Exception) { null }
    }
    logs.isEnabled = true
    logs.setBeforeSend(::cleanLog)
    metrics.isEnabled = false
}

internal fun cleanLog(raw: SentryLogEvent): SentryLogEvent? {
    val record = when (raw.body) {
        "app.launched" -> DiagnosticRecord.launched
        "cleanup.failed" -> DiagnosticRecord.cleanupFailed
        else -> return null
    }
    return SentryLogEvent(raw.traceId, raw.timestamp, record.name, SentryLogLevel.INFO).apply {
        record.tags.forEach { (key, value) -> setAttribute(key, SentryLogEventAttributeValue("string", value)) }
    }
}

// Always construct a clean event. Never forward the supplied exception, request, user, contexts,
// breadcrumbs, arbitrary attributes, variables, paths or thread state.
internal fun cleanEvent(raw: SentryEvent, record: DiagnosticRecord?): SentryEvent? {
    val event = SentryEvent().apply {
        eventId = raw.eventId
        timestamp = raw.timestamp
        release = "sure-android@${BuildConfig.VERSION_NAME}+${BuildConfig.VERSION_CODE}"
        environment = "development"
        platform = "java"
    }
    if (record != null) {
        event.level = SentryLevel.ERROR
        event.message = Message().apply { formatted = record.name }
        record.tags.forEach { (key, value) -> event.setTag(key, value) }
        event.fingerprints = listOf(record.name) + listOfNotNull(
            record.tags["source"], record.tags["scope"], record.tags["method"], record.tags["failure"])
        return event
    }
    val crash = raw.unhandledException ?: return null
    val frames = crash.stacktrace?.frames.orEmpty().mapNotNull { frame ->
        val owner = frame.module?.takeIf { it.matches(Regex("am[.]sure[.][a-zA-Z0-9_.$]+")) } ?: return@mapNotNull null
        SentryStackFrame().apply {
            module = owner
            function = frame.function?.takeIf { it.matches(Regex("[a-zA-Z0-9_<>$-]{1,180}")) }
            lineno = frame.lineno?.takeIf { it > 0 }
            setInApp(true)
        }
    }.takeLast(40)
    event.level = SentryLevel.FATAL
    event.exceptions = listOf(SentryException().apply {
        type = "UncaughtException"
        if (frames.isNotEmpty()) stacktrace = SentryStackTrace(frames)
    })
    return event
}
