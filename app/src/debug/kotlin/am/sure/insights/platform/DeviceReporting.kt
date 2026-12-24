package am.sure.insights.platform

import am.sure.core.reporting.Reporting
import am.sure.core.reporting.UsageEvent
import am.sure.core.reporting.UsageSink
import am.sure.core.session.PrivateStorage
import am.sure.insights.BuildConfig
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal fun deviceReporting(storage: PrivateStorage) = Reporting(
    storage,
    worker = Executors.newSingleThreadExecutor(),
    startUsage = if (BuildConfig.USAGE_TOKEN.isBlank() || BuildConfig.USAGE_HOST.isBlank()) null
        else ({ ExplicitUsage(BuildConfig.USAGE_TOKEN, BuildConfig.USAGE_HOST) }),
    startDiagnostics = if (BuildConfig.PUBLIC_DSN.isBlank()) null else ({ CrashReports(BuildConfig.PUBLIC_DSN) }),
)

// The explicit PostHog capture API has no app lifecycle hooks, automatic screen data or disk queue.
internal class ExplicitUsage(
    private val token: String,
    host: String,
    builder: OkHttpClient.Builder = OkHttpClient.Builder(),
) : UsageSink {
    private val target = host.toHttpUrl().also {
        require(it.isHttps && it.username.isEmpty() && it.password.isEmpty() &&
            it.query == null && it.fragment == null && it.encodedPath == "/")
    }.newBuilder().addPathSegments("i/v0/e/").build()
    private val http = builder.followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(5, TimeUnit.SECONDS).build()

    init { require(token.matches(Regex("phc_[A-Za-z0-9_-]{8,160}"))) }

    override fun send(event: UsageEvent, anonymousId: UUID) {
        val payload = buildJsonObject {
            put("api_key", token)
            put("distinct_id", anonymousId.toString())
            put("event", event.name)
            putJsonObject("properties") {
                put("\$process_person_profile", false)
                put("\$geoip_disable", true)
                event.fields.forEach { (field, value) -> put(field, value) }
            }
        }
        val request = Request.Builder().url(target)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) = response.close()
        })
    }

    override fun close() {
        http.dispatcher.cancelAll()
        http.connectionPool.evictAll()
    }
}
