package am.sure.core.api

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class Server private constructor(internal val base: HttpUrl) {
    val address: String get() = base.toString().removeSuffix("/")
    val label: String get() = address.removePrefix("https://")
    val isDemo: Boolean get() = base == demo.base

    internal fun url(route: String, query: Query = emptyList()): HttpUrl {
        val builder = base.newBuilder()
        for (segment in route.split('/')) {
            require(segment.isNotBlank() && segment != "." && segment != "..")
            builder.addPathSegment(segment)
        }
        query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build()
    }

    internal fun owns(url: HttpUrl) = url.isHttps && url.host == base.host && url.port == base.port &&
        url.username.isEmpty() && url.password.isEmpty() && url.fragment == null

    override fun equals(other: Any?) = other is Server && other.base == base
    override fun hashCode() = base.hashCode()
    override fun toString() = "Server(redacted)"

    companion object {
        val demo = parse("https://demo.sure.am")
        fun parse(input: String): Server {
            val raw = input.trim()
            val value = if ("://" in raw) raw else "https://$raw"
            val authority = value.substringAfter("://").substringBefore("/")
            if (authority.isBlank() || authority.endsWith(':') || '@' in authority || '%' in authority ||
                raw.any { it.isWhitespace() || it.isISOControl() || it == '\\' } ||
                Regex("%(?![0-9a-fA-F]{2})").containsMatchIn(value)) throw Failure(Problem.Address)
            // OkHttp resolves dot segments while parsing. Reject them before a typed base path
            // could silently change into a different deployment on the same host.
            val pathText = value.substringAfter("://").substringAfter('/', "")
            if (pathText.splitToSequence('/').any {
                    val segment = it.replace("%2e", ".", ignoreCase = true)
                    segment == "." || segment == ".."
                }) throw Failure(Problem.Address)
            val url = value.toHttpUrlOrNull() ?: throw Failure(Problem.Address)
            if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() ||
                url.query != null || url.fragment != null || url.pathSegments.any { part ->
                    part.contains('/') || part.contains('\\') || part.contains('\uFFFD') || part.any(Char::isISOControl)
                }) throw Failure(Problem.Address)
            val path = url.encodedPath.trimEnd('/') + "/"
            return Server(url.newBuilder().encodedPath(path).build())
        }
    }
}

fun interface BackendAccess {
    fun hasDevelopmentEntitlement(): Boolean
}

internal fun BackendAccess.check(url: HttpUrl) {
    if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null ||
        (!Server.demo.owns(url) && !hasDevelopmentEntitlement())) throw Failure(Problem.Paused)
}

internal typealias Query = List<Pair<String, String>>
enum class Method { GET, POST, PATCH, DELETE }
