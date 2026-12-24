package am.sure.insights

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.core.session.LOOPBACK_PATH
import am.sure.core.session.LOOPBACK_PORT
import am.sure.insights.platform.AndroidBrowser
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.Socket

/** Capture the browser launch in process. The only socket in this suite is the app’s local callback. */
@RunWith(AndroidJUnit4::class)
class AndroidBrowserTest {
    private val launches = Channel<Intent>(Channel.UNLIMITED)
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val destination = "https://sure.example/oauth/authorize"
    private val browser = AndroidBrowser(object : ContextWrapper(context) {
        override fun startActivity(intent: Intent) { launches.trySend(intent).getOrThrow() }
    })

    private suspend fun opened() {
        val launch = withTimeout(5_000) { launches.receive() }
        assertEquals(Intent.ACTION_VIEW, launch.action)
        assertTrue(launch.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertEquals(destination, launch.dataString)
    }

    @Test fun cancelledSsoDoesNotRetainAnEarlierReply() = runBlocking {
        withTimeout(10_000) {
            val previous = async { browser.authorize(destination, false) }
            opened()
            previous.cancelAndJoin()
            val callback = "sureapp://oauth/callback"
            browser.handle(Intent(Intent.ACTION_VIEW, Uri.parse("$callback?code=old")))
            val current = async { browser.authorize(destination, false) }
            opened()
            browser.handle(Intent(Intent.ACTION_VIEW, Uri.parse("https://sure.example/callback?code=other")))
            browser.handle(Intent(Intent.ACTION_SEND, Uri.parse("$callback?code=other")))
            assertFalse(current.isCompleted)
            val expected = "$callback?code=synthetic"
            browser.handle(Intent(Intent.ACTION_VIEW, Uri.parse(expected)))
            assertEquals(expected, current.await())
        }
    }

    @Test fun missingBrowserReleasesThePendingRequest() = runBlocking {
        val missing = AndroidBrowser(object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) { throw ActivityNotFoundException() }
        })
        repeat(2) {
            try {
                missing.authorize(destination, false)
                fail("An unavailable browser should produce a typed error")
            } catch (issue: Failure) {
                assertEquals(Problem.Browser, issue.problem)
            }
        }
    }

    @Test fun loopbackHandlesConsecutiveSignInsAndReturnsNoCallbackDataToTheBrowser() = runBlocking {
        withTimeout(15_000) {
            repeat(2) { index ->
                val response = async { browser.authorize(destination, true) }
                opened()
                val path = "$LOOPBACK_PATH?state=sample&code=synthetic-$index"
                val page = withContext(Dispatchers.IO) {
                    Socket(InetAddress.getByName("127.0.0.1"), LOOPBACK_PORT).use { socket ->
                        socket.soTimeout = 3_000
                        val request = "GET $path HTTP/1.1\r\nHost: 127.0.0.1:$LOOPBACK_PORT\r\n\r\n"
                        socket.getOutputStream().write(request.encodeToByteArray())
                        socket.getInputStream().bufferedReader().readText()
                    }
                }
                assertTrue(page.startsWith("HTTP/1.1 200"))
                assertTrue(page.contains("Cache-Control: no-store"))
                assertFalse("synthetic" in page)
                assertEquals("http://127.0.0.1:$LOOPBACK_PORT$path", response.await())
            }
        }
    }
}
