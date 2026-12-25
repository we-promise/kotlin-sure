package am.sure.insights.platform

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.core.session.BrowserAuth
import am.sure.core.session.LOOPBACK_PATH
import am.sure.core.session.LOOPBACK_PORT
import android.content.Context
import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.ActivityResultRegistry
import androidx.annotation.MainThread
import androidx.browser.auth.AuthTabIntent
import androidx.browser.customtabs.CustomTabsClient
import androidx.core.net.toUri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.UUID

class AndroidBrowser(
    private val app: Context,
    private val authTabPackage: () -> String? = {
        CustomTabsClient.getPackageName(app, null)?.takeIf { CustomTabsClient.isAuthTabSupported(app, it) }
    },
) : BrowserAuth {
    // SSO shares a redirect scheme with other Sure clients. Only the browser we launched
    // can answer this request. A new attempt never reuses a cancelled attempt's result key.
    private class SignIn {
        private val key = "sure-sso-${UUID.randomUUID()}"
        val result = CompletableDeferred<String>()
        var launcher: ActivityResultLauncher<Intent>? = null
            private set

        fun bind(registry: ActivityResultRegistry?) {
            launcher?.unregister()
            launcher = registry?.register(key, AuthTabIntent.AuthenticateUserResultContract()) { response ->
                val uri = response.resultUri
                if (response.resultCode == AuthTabIntent.RESULT_OK && uri != null) {
                    result.complete(uri.toString()) // Connection checks the exact callback URL before exchange.
                } else {
                    result.completeExceptionally(Failure(Problem.Browser))
                }
            }
        }
    }

    private var registry: ActivityResultRegistry? = null
    private var pending: SignIn? = null

    @MainThread
    fun attach(results: ActivityResultRegistry) {
        registry = results
        pending?.bind(results)
    }

    @MainThread
    fun detach(results: ActivityResultRegistry) {
        if (registry !== results) return
        pending?.bind(null)
        registry = null
    }

    private suspend fun open(url: String) = withContext(Dispatchers.Main) {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            app.startActivity(intent)
        } catch (_: RuntimeException) {
            throw Failure(Problem.Browser)
        }
    }

    override suspend fun authorize(url: String, loopback: Boolean): String =
        withTimeoutOrNull(180_000) {
            if (loopback) loopback(url) else provider(url)
        } ?: throw Failure(Problem.Timeout)

    private suspend fun provider(url: String): String = withContext(Dispatchers.Main.immediate) {
        val results = registry ?: throw Failure(Problem.Browser)
        if (pending != null) throw Failure(Problem.Browser)
        val request = SignIn()
        pending = request
        try {
            try {
                // A regular Custom Tab would send the shared scheme to a different installed app.
                val browser = authTabPackage() ?: throw Failure(Problem.Browser)
                request.bind(results)
                val tab = AuthTabIntent.Builder().build()
                tab.intent.setPackage(browser)
                tab.launch(checkNotNull(request.launcher), url.toUri(), "sureapp")
            } catch (_: RuntimeException) {
                throw Failure(Problem.Browser)
            }
            request.result.await()
        } finally {
            request.bind(null)
            request.result.cancel()
            pending = null
        }
    }

    private suspend fun loopback(url: String): String = withContext(Dispatchers.IO) {
        try {
            ServerSocket(LOOPBACK_PORT, 1, InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout = 400
                open(url)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val client = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                    client.use {
                        it.soTimeout = 1500
                        val input = it.getInputStream().buffered()
                        val line = StringBuilder()
                        while (line.length < 16_384) {
                            val byte = input.read()
                            if (byte < 0 || byte == 13 || byte == 10) break
                            line.append(byte.toChar())
                        }
                        val parts = line.split(' ')
                        if (parts.size == 3 && parts[0] == "GET" && parts[1].startsWith("$LOOPBACK_PATH?")) {
                            val message = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nCache-Control: no-store\r\n" +
                                "Connection: close\r\n\r\nReturn to Sure to finish signing in."
                            it.getOutputStream().write(message.toByteArray())
                            return@withContext "http://127.0.0.1:$LOOPBACK_PORT${parts[1]}"
                        }
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                throw Failure(Problem.Browser)
            }
        } catch (_: IOException) {
            throw Failure(Problem.Browser)
        }
    }
}
