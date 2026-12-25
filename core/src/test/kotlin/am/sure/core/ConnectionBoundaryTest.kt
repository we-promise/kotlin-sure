package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import okhttp3.HttpUrl.Companion.toHttpUrl

class ConnectionBoundaryTest {
    @Test fun failedPersistenceKeepsDownloadsAndPriorCredentials() = runTest {
        val fake = Fake()
        val old = fake.signedIn()
        old.accounts()
        fake.memory.refuseSession = true
        fake.give("accounts-empty")
        fails(Problem.Storage) { fake.connection.apiKey(server, "candidate") }
        fake.offline()
        assertEquals(Problem.Offline, old.accounts().fallback)
        assertEquals(old.connectionId, fake.connection.restore()!!.connectionId)
    }

    @Test fun staleInFlightDataCannotUndoConfirmedInsightChange() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fake.give("insights-success")
        val entries = client.insights().value
        val start = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        fake.queue.add { start.complete(Unit); finish.await(); sample("insights-success") }
        val competing = async { client.insights() }
        start.await()
        fake.reply(response(status = 204))
        client.acknowledge(entries[0].id)
        finish.complete(Unit)
        competing.await()
        fake.offline()
        assertEquals(listOf(entries[1]), client.insights().value)
    }

    @Test fun storageVersionIsScopedToEachResource() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        val start = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        fake.queue.add { start.complete(Unit); finish.await(); sample("balance-sheet-success") }
        val sheet = async { client.balanceSheet() }
        start.await()
        fake.reply(response(status = 204))
        client.acknowledge(id(601))
        finish.complete(Unit)
        val live = sheet.await()
        fake.offline()
        assertEquals(live.value, client.balanceSheet().value)
    }

    @Test fun serverCheckRetriesOnlyTimeoutAndRefusalAndAcceptsAHomePageAfterServerErrors() = runTest {
        val fake = Fake()
        fake.queue.add { throw Failure(Problem.Timeout) }
        fake.reply(Answer(502, "<html>".encodeToByteArray(), "text/html"))
        fake.reply(Answer(200, "<html>".encodeToByteArray(), "text/html"))
        assertEquals(emptyList(), fake.connection.probe(server))
        assertEquals(listOf("/api/v1/auth/sso_providers", "/api/v1/auth/sso_providers", "/"),
            fake.calls.map { it.url.encodedPath })
        assertTrue(fake.calls.all { it.authorization == null && it.clientCategory == null })
        fake.reply(Answer(401, "<html>".encodeToByteArray(), "text/html"))
        fails(Problem.Gateway) { fake.connection.probe(server) }
        fake.reply(Answer(302, byteArrayOf(), location = "https://new.example/api/v1/auth/sso_providers"))
        fails(Problem.Moved) { fake.connection.probe(server) }
        fake.queue.add { throw Failure(Problem.Certificate) }
        fails(Problem.Certificate) { fake.connection.probe(server) }
        assertEquals(6, fake.calls.size)
    }

    @Test fun redirectLoopOnProviderListingGetsOneUnauthenticatedHomeCheck() = runTest {
        val fake = Fake()
        repeat(5) { fake.reply(Answer(302, byteArrayOf(), location = "/api/v1/auth/sso_providers")) }
        fake.reply(Answer(302, byteArrayOf(), location = "https://other.example/login"))
        fails(Problem.Gateway) { fake.connection.probe(server) }
        assertEquals(6, fake.calls.size)
        assertTrue(fake.calls.all { it.url.host == "sure.example" && it.authorization == null })
    }

    @Test fun malformedUtf8IsADecodingFailureAndServerErrorsStayServerErrors() = runTest {
        val fake = Fake()
        val api = fake.signedIn()
        fake.reply(Answer(200, byteArrayOf(0xC3.toByte())))
        fails(Problem.Malformed) { api.banks() }
        fake.reply(Answer(503, "<html>unavailable".encodeToByteArray(), "text/html"))
        fails(Problem.Server) { api.banks() }
        assertTrue(fake.calls.all { it.clientCategory == "kotlin_mobile" })
    }

    @Test fun redirectOnWriteNeverReplaysAndSameOriginGetStaysAuthenticated() = runTest {
        val fake = Fake()
        val api = fake.signedIn()
        fake.reply(Answer(307, byteArrayOf(), location = "/elsewhere"))
        fails(Problem.Gateway) { api.acknowledge(id(601)) }
        fake.reply(Answer(301, byteArrayOf(), location = "/elsewhere"))
        fake.give("provider-connections-empty")
        assertTrue(api.banks().isEmpty())
        assertEquals("/elsewhere", fake.calls.last().url.encodedPath)
        assertEquals(fake.calls.first().authorization, fake.calls.last().authorization)
        assertTrue(fake.calls.all { it.clientCategory == "kotlin_mobile" })
        assertEquals(4, fake.calls.size)
    }

    @Test fun onlyApiCallsCanRotateAndLaterArtworkUsesCurrentAuthorization() = runTest {
        val fake = Fake()
        fake.reply(response("""{"access_token":"a","refresh_token":"r"}"""))
        fake.give("accounts-empty")
        val api = fake.connection.password(server, "test@example.invalid", "sample")
        val logo = Label(id(401), "Sample", logo = "https://sure.example/api/v1/merchants/${id(401)}/logo")
        fake.reply(response(status = 401))
        assertNull(api.transactions.logo(logo))
        assertTrue(fake.calls.none { it.url.encodedPath.endsWith("/refresh") })
        fake.reply(response(status = 401))
        fake.reply(response("""{"access_token":"b","refresh_token":"s"}"""))
        fake.give("provider-connections-empty")
        api.banks()
        fake.reply(Answer(200, byteArrayOf(42), "image/png"))
        assertContentEquals(byteArrayOf(42), api.transactions.logo(logo))
        assertTrue(fake.calls.takeLast(2).all { it.authorization?.second == "Bearer b" })
        assertTrue(fake.calls.takeLast(2).all { it.clientCategory == "kotlin_mobile" })
        assertNull(fake.calls.single { it.url.encodedPath.endsWith("/refresh") }.clientCategory)
    }

    @Test fun rejectedRefreshIsNotResubmittedByEachWaitingRead() = runTest {
        val fake = Fake()
        fake.reply(response("""{"access_token":"a","refresh_token":"r"}"""))
        fake.give("accounts-empty")
        val api = fake.connection.password(server, "test@example.invalid", "sample")
        repeat(3) { fake.reply(response("{}", 401)) }
        fails(Problem.SignIn) { api.banks() }
        fails(Problem.SignIn) { api.banks() }
        assertEquals(1, fake.calls.count { it.url.encodedPath.endsWith("/refresh") })
    }

    @Test fun passkeyUsesRegistrationAndValidatesStateBeforeExchange() = runTest {
        val fake = Fake()
        fake.reply(response("""{"client_id":"sample-client"}""", 201))
        val redirect = "http://127.0.0.1:$LOOPBACK_PORT$LOOPBACK_PATH"
        fails(Problem.Browser) {
            fake.connection.passkey(server, BrowserAuth { _, _ -> "$redirect?code=sample&state=wrong" })
        }
        assertEquals(1, fake.calls.size)
        assertNull(fake.connection.restore())
        fake.reply(response("""{"client_id":"sample-client"}""", 201))
        fake.reply(response("""{"access_token":"a","refresh_token":"r"}"""))
        fake.give("accounts-empty")
        val api = fake.connection.passkey(server, BrowserAuth { value, loopback ->
            val url = value.toHttpUrl()
            assertTrue(loopback)
            assertEquals("S256", url.queryParameter("code_challenge_method"))
            assertEquals(redirect, url.queryParameter("redirect_uri"))
            assertEquals("read_write", url.queryParameter("scope"))
            assertNotNull(url.queryParameter("code_challenge"))
            "$redirect?code=sample&state=${url.queryParameter("state")}"
        })
        assertFalse(api.usesApiKey)
        assertEquals("/oauth/token", fake.calls[2].url.encodedPath)
        assertTrue(fake.calls[2].body!!.contains("code_verifier="))
        fake.reply(response(status = 204))
        fake.connection.logout()
        assertEquals("/oauth/revoke", fake.calls.last().url.encodedPath)
        assertNull(fake.connection.restore())
    }

    @Test fun providerCallbacksStayBoundToSelectedServerAndLinkingDecision() = runTest {
        val fake = Fake()
        val provider = Provider("oidc")
        val origin = Server.parse("sure.example:8443/shared")
        val callback = "sureapp://oauth/callback"
        for (url in listOf("$callback?code=a&code=b", "$callback?code=a&linking_code=b",
            "sureapp://other/callback?code=a", "$callback?code=a#fragment")) {
            fails(Problem.Browser) { fake.connection.provider(origin, provider, BrowserAuth { _, _ -> url }) }
        }
        val pending = fake.connection.provider(origin, provider, BrowserAuth { value, loopback ->
            assertFalse(loopback)
            assertEquals("/shared/auth/mobile/oidc", value.toHttpUrl().encodedPath)
            "$callback?status=account_not_linked&linking_code=sample&email=a%40example.invalid"
        }) as ProviderResult.Link
        assertEquals("a@example.invalid", pending.account.email)
        fails(Problem.InvalidInput) { fake.connection.create(pending.account, null, null) }
        assertTrue(fake.calls.isEmpty())
        fake.reply(response("""{"access_token":"sample"}"""))
        fake.give("accounts-empty")
        val client = fake.connection.link(pending.account, "a@example.invalid", "sample")
        assertEquals(origin, client.server)
        assertEquals("/shared/api/v1/auth/sso_link", fake.calls.first().url.encodedPath)
    }
}
