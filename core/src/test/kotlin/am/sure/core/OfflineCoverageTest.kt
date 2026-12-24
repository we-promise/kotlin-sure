package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

import java.time.LocalDate

class OfflineCoverageTest {
    private val todayWindow = History.recent(today)
    private val tomorrow = LocalDate.now(today).plusDays(1)
    private val shifted = History(tomorrow.minusDays(6), tomorrow)

    @Test fun olderWindowIsOnlyAVisiblePreviewWithTheActualDates() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fake.give("transactions-page-1", "transactions-page-2")
        val current = client.transactions.window(todayWindow)
        fake.offline()
        val preview = client.transactions.window(shifted)
        assertEquals(current.value, preview.value)
        assertEquals(Problem.Offline, preview.fallback)
        assertEquals(todayWindow, preview.coverage)
        assertEquals(current.fetchedAt, preview.fetchedAt)
        fake.offline()
        fails(Problem.Offline) { client.transactions.history(shifted) }
        fake.give("transactions-empty")
        val empty = client.transactions.window(shifted)
        assertTrue(empty.value.isEmpty())
        assertEquals(shifted, empty.coverage)
        fake.entitled = false
        val paused = client.transactions.window(shifted)
        assertTrue(paused.value.isEmpty())
        assertEquals(Problem.Paused, paused.fallback)
    }

    @Test fun scopeAndAccountAndWindowLengthMustMatch() = runTest {
        val fake = Fake()
        val transactions = fake.signedIn().transactions
        fake.give("transactions-empty")
        transactions.window(todayWindow)
        fake.offline()
        fails(Problem.Offline) { transactions.window(shifted.copy(accounts = setOf(id(101)))) }
        fake.offline()
        fails(Problem.Offline) { transactions.window(shifted.copy(start = tomorrow.minusDays(30))) }
        fake.reply(response("{}", 401))
        fails(Problem.SignIn) { transactions.window(shifted) }
        fake.reply(response("{}", 403))
        fails(Problem.Scope) { transactions.window(shifted) }
        fake.reply(response("{}", 200))
        fails(Problem.Malformed) { transactions.window(shifted) }
        fails(Problem.InvalidInput) { transactions.window(shifted.copy(search = "market")) }
    }

    @Test fun aPartialDownloadCannotReplaceACompletePointer() = runTest {
        val fake = Fake()
        val api = fake.signedIn()
        fake.give("transactions-empty", "transactions-page-1")
        fake.offline()
        api.transactions.window(todayWindow)
        val result = api.transactions.window(shifted)
        assertEquals(todayWindow, result.coverage)
        assertTrue(result.value.isEmpty())
        val restored = Fake(fake.memory)
        val client = restored.connection.restore()!!
        restored.offline()
        assertEquals(todayWindow, client.transactions.window(shifted).coverage)
    }

    @Test fun twoOverlappingSuccessfulReadsKeepTheLaterRequest() = runTest {
        val fake = Fake()
        val api = fake.signedIn()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        fake.queue.add { started.complete(Unit); finish.await(); sample("balance-sheet-success") }
        val first = async { api.balanceSheet() }
        started.await()
        fake.give("balance-sheet-fx-precision")
        val latest = api.balanceSheet()
        finish.complete(Unit)
        assertNotEquals(first.await().value.netWorth, latest.value.netWorth)
        assertEquals(latest, api.downloadedBalance())
    }

    @Test fun laterFailureDoesNotBlockTheEarlierCompleteAnswer() = runTest {
        val fake = Fake()
        val api = fake.signedIn()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        fake.queue.add { started.complete(Unit); finish.await(); sample("balance-sheet-success") }
        val first = async { api.balanceSheet() }
        started.await()
        fake.offline()
        fails(Problem.Offline) { api.balanceSheet() }
        finish.complete(Unit)
        assertEquals(first.await(), api.downloadedBalance())
    }

    @Test fun lateHistoryCannotMoveTheMarkerOrEditRegistrationBackwards() = runTest {
        val fake = Fake()
        val service = fake.signedIn().transactions
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        fake.queue.add { started.complete(Unit); finish.await(); sample("transactions-empty") }
        val first = async { service.window(todayWindow) }
        started.await()
        fake.give("transactions-page-1", "transactions-page-2")
        assertEquals(3, service.window(shifted).value.size)
        finish.complete(Unit)
        first.await()
        fake.reply(response(status = 204))
        service.delete(id(201))
        fake.offline()
        val next = History(tomorrow.minusDays(5), tomorrow.plusDays(1))
        val preview = service.window(next)
        assertEquals(shifted, preview.coverage)
        assertEquals(listOf(id(202), id(203)), preview.value.map { it.id })
    }

    @Test fun previewNeedsNoNetworkAndIsScopedToCommittedIdentity() = runTest {
        val fake = Fake()
        val api = fake.signedIn()
        assertNull(api.downloadedBalance())
        fake.give("balance-sheet-success")
        val saved = api.balanceSheet()
        assertEquals(saved, api.downloadedBalance())
        assertEquals(2, fake.calls.size)
        val next = fake.signedIn()
        assertNull(next.downloadedBalance())
        fails(Problem.StaleSession) { api.downloadedBalance() }
    }
}
