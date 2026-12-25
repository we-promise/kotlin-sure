package am.sure.insights

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.core.session.LOOPBACK_PATH
import am.sure.core.session.LOOPBACK_PORT
import am.sure.insights.platform.AndroidBrowser
import android.app.Activity
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContract
import androidx.browser.auth.AuthTabIntent
import androidx.core.app.ActivityOptionsCompat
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
    }) { "example.browser" }
    private val requests = Channel<Pair<Int, Intent>>(Channel.UNLIMITED)
    private val results = resultRegistry()
    private fun resultRegistry() = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(
            requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
        ) {
            requests.trySend(requestCode to contract.createIntent(context, input)).getOrThrow()
        }
    }

    private suspend fun opened() {
        val launch = withTimeout(5_000) { launches.receive() }
        assertEquals(Intent.ACTION_VIEW, launch.action)
        assertTrue(launch.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertEquals(destination, launch.dataString)
    }

    @Test fun cancelledSsoDoesNotRetainAnEarlierReply() = runBlocking {
        withTimeout(10_000) {
            withContext(Dispatchers.Main) { browser.attach(results) }
            val previous = async { browser.authorize(destination, false) }
            val (oldRequest, intent) = requests.receive()
            assertEquals("example.browser", intent.`package`)
            assertTrue(intent.getBooleanExtra(AuthTabIntent.EXTRA_LAUNCH_AUTH_TAB, false))
            assertEquals("sureapp", intent.getStringExtra(AuthTabIntent.EXTRA_REDIRECT_SCHEME))
            assertEquals(destination, intent.dataString)
            previous.cancelAndJoin()
            val callback = "sureapp://oauth/callback"
            val current = async { browser.authorize(destination, false) }
            val (newRequest, _) = requests.receive()
            assertNotEquals(oldRequest, newRequest)
            withContext(Dispatchers.Main) {
                results.dispatchResult(oldRequest, Activity.RESULT_OK, Intent().setData(Uri.parse("$callback?code=old")))
            }
            assertFalse(current.isCompleted)
            val expected = "$callback?code=synthetic"
            withContext(Dispatchers.Main) {
                results.dispatchResult(newRequest, Activity.RESULT_OK, Intent().setData(Uri.parse(expected)))
            }
            assertEquals(expected, current.await())
        }
    }

    @Test fun ssoSurvivesActivityRecreationWithoutRelaunching() = runBlocking {
        withTimeout(10_000) {
            withContext(Dispatchers.Main) { browser.attach(results) }
            val attempt = async { browser.authorize(destination, false) }
            val (request, _) = requests.receive()
            val expected = "sureapp://oauth/callback?code=synthetic"
            withContext(Dispatchers.Main) {
                val state = Bundle()
                results.onSaveInstanceState(state)
                browser.detach(results)
                val replacement = resultRegistry()
                replacement.onRestoreInstanceState(state)
                browser.attach(replacement)
                replacement.dispatchResult(request, Activity.RESULT_OK, Intent().setData(Uri.parse(expected)))
            }
            assertEquals(expected, attempt.await())
            assertTrue(requests.tryReceive().isFailure)
        }
    }

    @Test fun cancellingTheAuthTabAllowsAnotherAttempt() = runBlocking {
        withTimeout(10_000) {
            withContext(Dispatchers.Main) { browser.attach(results) }
            repeat(2) {
                val attempt = async {
                    try { browser.authorize(destination, false); null } catch (error: Failure) { error.problem }
                }
                val (request, _) = requests.receive()
                withContext(Dispatchers.Main) { results.dispatchResult(request, Activity.RESULT_CANCELED, null) }
                assertEquals(Problem.Browser, attempt.await())
            }
        }
    }

    @Test fun missingBrowserReleasesThePendingRequest() = runBlocking {
        val missing = AndroidBrowser(context) { null }
        withContext(Dispatchers.Main) { missing.attach(results) }
        repeat(2) {
            try {
                missing.authorize(destination, false)
                fail("An unavailable browser should produce a typed error")
            } catch (issue: Failure) {
                assertEquals(Problem.Browser, issue.problem)
            }
        }
        assertTrue(requests.tryReceive().isFailure)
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
