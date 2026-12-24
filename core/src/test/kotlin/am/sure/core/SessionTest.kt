package am.sure.core

import am.sure.core.api.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.*

class SessionTest {
    @Test fun submittedServerKeepsPortBasePathAndUtf8Identity() {
        val value = Server.parse("  EXAMPLE.org:8443/household/  ")
        assertEquals("https://example.org:8443/household", value.address)
        assertEquals("/household/api/v1/accounts", value.url("api/v1/accounts").encodedPath)
        assertNotEquals(Server.parse("example.org/é"), Server.parse("example.org/e\u0301"))
        assertEquals("https://example.org:8443/tenant%20A/a.b/%E2%82%AC",
            Server.parse("example.org:8443/tenant%20A/a.b/%E2%82%AC/").address)
        for (invalid in listOf("host/./", "host/..", "host/a/../b", "host/a/%2E./b",
            "host/a/.%2e/b", "host/%2e%2E/b", "host/%2e", "host/%ff", "http://host", "https://a@host", "https://host/p?q", "h/#", "h/a%2Fb",
            "https://@host", "https://", "h/path%0a", "bad name", "host:65536", " ")) {
            fails(Problem.Address) { Server.parse(invalid) }
        }
    }

    @Test fun demoIsFreeAndOtherRequestsAreGatedEvenAfterLogin() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fake.entitled = false
        fake.calls.clear()
        for (host in listOf("demo.sure.am:8443", "demo.sure.am.example", "x.demo.sure.am", "demo.sure.am.")) {
            fails(Problem.Paused) { fake.connection.probe(Server.parse(host)) }
        }
        fails(Problem.Paused) { client.balanceSheet() }
        assertTrue(fake.calls.isEmpty())
        fake.reply(response("""{"access_token":"sample"}"""))
        fake.give("accounts-empty")
        val demo = fake.connection.demo()
        assertTrue(demo.server.isDemo)
        assertTrue(fake.calls.all { it.url.host == "demo.sure.am" && it.url.port == 443 })
    }

    @Test fun invalidKeyFormatFailsBeforeAnyRequestOrConnectionChange() = runTest {
        val fake = Fake()
        val prior = fake.signedIn()
        val requests = fake.calls.size
        for (key in listOf(" ", "sample key", "sample\nvalue", "sample\tvalue")) {
            fails(Problem.InvalidInput) { fake.connection.apiKey(server, key) }
        }
        assertEquals(requests, fake.calls.size)
        assertEquals(prior.connectionId, fake.connection.currentId)
    }

    @Test fun verificationNeverReusesDownloadedDataAndFailedReplacementKeepsSession() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        client.accounts()
        fake.offline()
        fails(Problem.Offline) { fake.connection.apiKey(server, "replacement") }
        fake.give("accounts-malformed")
        fails(Problem.Malformed) { fake.connection.apiKey(server, "replacement") }
        fake.offline()
        assertEquals(Problem.Offline, client.accounts().fallback)
        val next = fake.signedIn()
        assertNotEquals(client.connectionId, next.connectionId)
        fails(Problem.StaleSession) { client.accounts() }
        assertTrue(fake.memory.values.keys.none { it.startsWith("cache/") })
    }

    @Test fun cachedWindowsAreExactAndOnlyNetworkFailureOrSuspensionPermitsFallback() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fake.give("transactions-page-1", "transactions-page-2")
        val recent = am.sure.core.domain.History.recent(today)
        val live = client.transactions.history(recent)
        fake.offline()
        val restored = client.transactions.history(recent)
        assertEquals(live.value, restored.value)
        assertEquals(live.fetchedAt, restored.fetchedAt)
        fake.offline()
        fails(Problem.Offline) { client.transactions.history(recent.copy(start = recent.start!!.minusDays(1))) }
        fake.entitled = false
        assertEquals(Problem.Paused, client.transactions.history(recent).fallback)
        fake.entitled = true
        for ((code, problem) in listOf(401 to Problem.SignIn, 403 to Problem.Scope, 500 to Problem.Server, 422 to Problem.InvalidInput)) {
            fake.reply(response("{}", code))
            fails(problem) { client.transactions.history(recent) }
        }
        fake.give("transactions-empty")
        assertTrue(client.transactions.history(recent).value.isEmpty())
        fake.offline()
        assertTrue(client.transactions.history(recent).value.isEmpty())
    }

    @Test fun partialPagesAndDuplicateIdsAreNeverCached() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fake.give("transactions-page-1")
        fake.offline()
        fails(Problem.Offline) { client.transactions.history() }
        fake.give("transactions-page-1")
        fake.reply(response(fixture("transactions-page-2").replace(id(203), id(201))))
        fails(Problem.Malformed) { client.transactions.history() }
        fake.offline()
        fails(Problem.Offline) { client.transactions.history() }
    }

    @Test fun secondFactorIsInMemoryAndSavedOnlyAfterVerification() = runTest {
        val fake = Fake()
        fake.reply(response("""{"mfa_required":true}""", 401))
        fails(Problem.CodeRequired) { fake.connection.password(server, "test@example.invalid", "test-password") }
        assertNull(fake.connection.restore())
        fake.reply(response("""{"access_token":"sample","refresh_token":"refresh"}"""))
        fake.give("accounts-empty")
        val client = fake.connection.password(server, "test@example.invalid", "test-password", "001234")
        val login = Json.parseToJsonElement(fake.calls[1].body!!).jsonObject
        assertEquals("001234", login["otp_code"]!!.jsonPrimitive.content)
        assertEquals("android", login["device"]!!.jsonObject["device_type"]!!.jsonPrimitive.content)
        val stored = fake.memory.values.getValue("session").decodeToString()
        assertFalse(stored.contains("001234") || stored.contains("test-password"))
        assertEquals(client.connectionId, Fake(fake.memory).connection.restore()?.connectionId)
    }

    @Test fun concurrentRejectionRotatesOnceAndUsesStableConnection() = runTest {
        val fake = Fake()
        fake.reply(response("""{"access_token":"first","refresh_token":"before"}"""))
        fake.give("accounts-empty")
        val client = fake.connection.password(server, "test@example.invalid", "test")
        val rejected = CompletableDeferred<Unit>()
        fake.queue.add { rejected.await(); response(status = 401) }
        fake.queue.add { rejected.complete(Unit); response(status = 401) }
        fake.reply(response("""{"access_token":"second","refresh_token":"after"}"""))
        fake.give("balance-sheet-success", "balance-sheet-success")
        val first = async { client.balanceSheet() }
        val second = async { client.balanceSheet() }
        assertEquals(first.await(), second.await())
        assertEquals(1, fake.calls.count { it.url.encodedPath.endsWith("/refresh") })
        assertEquals("Bearer second", fake.calls.last().authorization?.second)
        val saved = fake.memory.read("session")!!.decodeToString()
        assertTrue("after" in saved && "before" !in saved)
        assertEquals(client.connectionId, fake.connection.restore()?.connectionId)
    }

    @Test fun lateReadCannotRecreateDownloadsAndCancellationCannotCommit() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        fake.queue.add { started.complete(Unit); finish.await(); sample("balance-sheet-success") }
        val task = async { fails(Problem.StaleSession) { client.balanceSheet() } }
        started.await()
        fake.connection.logout()
        finish.complete(Unit)
        task.await()
        assertNull(fake.connection.restore())
        assertTrue(fake.memory.values.keys.all { it == "installation" })
        val inFlight = CompletableDeferred<Unit>()
        fake.queue.add { inFlight.complete(Unit); kotlinx.coroutines.awaitCancellation() }
        val candidate = async { fake.connection.apiKey(server, "test") }
        inFlight.await()
        candidate.cancelAndJoin()
        assertNull(fake.connection.restore())
    }

    @Test fun gatewayRedirectAndHtml401NeverRefreshCredentials() = runTest {
        val fake = Fake()
        fake.reply(response("""{"access_token":"test","refresh_token":"before"}"""))
        fake.give("accounts-empty")
        val client = fake.connection.password(server, "test@example.invalid", "test")
        fake.calls.clear()
        fake.reply(Answer(302, byteArrayOf(), location = "https://login.example/auth"))
        fake.reply(Answer(401, "<html>login".toByteArray(), type = "text/html"))
        fake.reply(response(status = 407))
        repeat(3) { fails(Problem.Gateway) { client.balanceSheet() } }
        assertEquals(3, fake.calls.size)
        assertTrue(fake.calls.all { it.url.host == "sure.example" })
    }

    @Test fun externalHostsNeverReceiveMerchantArtworkRequests() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fake.calls.clear()
        val path = "/api/v1/merchants/${id(401)}/logo?v=sample"
        for (url in listOf("https://cdn.example$path", "https://sure.example:8443$path", "https://sure.example/x$path")) {
            assertNull(client.transactions.logo(am.sure.core.domain.Label(id(401), "Store", logo = url)))
        }
        assertTrue(fake.calls.isEmpty())
        val local = am.sure.core.domain.Label(id(401), "Store", logo = "https://sure.example$path")
        fake.reply(Answer(302, byteArrayOf(), location = "https://sure.example/redirect"))
        assertNull(client.transactions.logo(local))
        fake.reply(Answer(200, byteArrayOf(1, 2), "image/webp"))
        assertContentEquals(byteArrayOf(1, 2), client.transactions.logo(local))
        assertEquals("X-Api-Key", fake.calls.last().authorization?.first)
        assertTrue(client.isCurrent())
        fake.connection.logout()
        assertFalse(client.isCurrent())
        val count = fake.calls.size
        fails(Problem.StaleSession) { client.transactions.logo(local) }
        assertEquals(count, fake.calls.size)
    }
}
