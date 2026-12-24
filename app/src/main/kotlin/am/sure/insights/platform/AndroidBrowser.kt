package am.sure.insights.platform

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.core.session.BrowserAuth
import am.sure.core.session.LOOPBACK_PATH
import am.sure.core.session.LOOPBACK_PORT
import android.content.Context
import android.content.Intent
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
import java.util.concurrent.atomic.AtomicReference

class AndroidBrowser(private val app: Context) : BrowserAuth {
    private val pending = AtomicReference<CompletableDeferred<String>?>()

    fun handle(intent: Intent) {
        val value = intent.data ?: return
        if (intent.action == Intent.ACTION_VIEW && value.scheme == "sureapp" &&
            value.authority == "oauth" && value.path == "/callback") pending.get()?.complete(value.toString())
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
            if (loopback) return@withTimeoutOrNull loopback(url)
            val waiting = CompletableDeferred<String>()
            if (!pending.compareAndSet(null, waiting)) throw Failure(Problem.Browser)
            try {
                open(url)
                waiting.await()
            } finally {
                pending.compareAndSet(waiting, null)
                waiting.cancel()
            }
        } ?: throw Failure(Problem.Timeout)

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
