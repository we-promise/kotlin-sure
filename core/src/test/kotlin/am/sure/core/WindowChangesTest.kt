package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import java.time.LocalDate
import kotlin.test.*

class WindowChangesTest {
    private val recent = History.recent(today)
    private val end = LocalDate.now(today)
    private val activity = History(end.minusDays(30), end)
    private val account = activity.copy(accounts = setOf(id(101)))
    private val accountPage = Json.parseToJsonElement(fixture("transactions-page-1")).jsonObject
    private val first = accountPage.getValue("transactions").jsonArray.first().jsonObject
    private fun edited(date: LocalDate): String = JsonObject(first + mapOf("date" to JsonPrimitive(date.toString()),
        "name" to JsonPrimitive("Changed on Sure"))).toString()

    private suspend fun Fake.populate(): Transactions {
        val transactions = signedIn().transactions
        repeat(2) { give("transactions-page-1", "transactions-page-2") }
        reply(response(JsonObject(accountPage + ("pagination" to buildJsonObject {
            put("page", 1); put("per_page", 100); put("total_count", 2); put("total_pages", 1)
        })).toString()))
        for (window in listOf(recent, activity, account)) transactions.window(window)
        return transactions
    }

    @Test fun restoredListsRespectActualMembershipAndKeepDownloadAge() = runTest {
        val fake = Fake()
        val service = fake.populate()
        val filtered = recent.copy(search = "groceries")
        fake.give("transactions-empty")
        service.history(filtered)
        fake.reply(response(edited(end.minusDays(10))))
        service.move(id(201), null)

        val restored = Fake(fake.memory)
        val client = restored.connection.restore()!!
        restored.entitled = false
        assertEquals(listOf(id(202), id(203)), client.transactions.window(recent).value.map { it.id })
        val all = client.transactions.window(activity)
        assertEquals(listOf(id(202), id(203), id(201)), all.value.map { it.id })
        assertEquals("Changed on Sure", all.value.last().name)
        assertEquals(today.instant(), all.fetchedAt)
        assertEquals(listOf(id(202), id(201)), client.transactions.window(account).value.map { it.id })
        fails(Problem.Paused) { client.transactions.history(filtered) }
        assertTrue(restored.calls.isEmpty())
    }

    @Test fun aSavedItemNeverLeaksIntoAnotherAccountOrACompleteOlderWindow() = runTest {
        val fake = Fake()
        val service = fake.populate()
        val older = recent.copy(start = end.minusDays(7), end = end.minusDays(1))
        val elsewhere = account.copy(accounts = setOf(id(103)))
        repeat(2) { fake.give("transactions-empty") }
        service.window(older)
        service.window(elsewhere)
        fake.reply(response(edited(end)))
        service.assignTags(id(201), emptySet())
        fake.entitled = false
        assertTrue(service.window(older).value.isEmpty())
        assertTrue(service.window(elsewhere).value.isEmpty())
        val fallback = service.window(recent)
        assertEquals(older, fallback.coverage)
        assertTrue(fallback.value.isEmpty())
    }

    @Test fun tagsAndDeletionAreRevisedOnlyAfterServerSuccess() = runTest {
        val fake = Fake()
        val service = fake.populate()
        fake.reply(response("{}", 422))
        fails(Problem.InvalidInput) { service.delete(id(201)) }
        fake.offline()
        assertEquals("Essential", service.window(recent).value.first().tags.single().name)
        fake.reply(response("""{"id":"${id(501)}","name":"Renamed by Sure"}"""))
        service.saveTag("New name", id(501))
        fake.offline()
        assertEquals("Renamed by Sure", service.window(account).value.first().tags.single().name)
        fake.reply(response(status = 204))
        service.deleteTag(id(501))
        fake.offline()
        assertTrue(service.window(recent).value.first().tags.isEmpty())
        fake.reply(response(status = 204))
        service.delete(id(201))
        fake.entitled = false
        for (range in listOf(activity, account, recent)) {
            assertTrue(service.window(range).value.none { it.id == id(201) })
        }
    }

    @Test fun aLateReadCannotRecreateADeletedTransactionInStorage() = runTest {
        val fake = Fake()
        val service = fake.populate()
        val pending = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        fake.queue.add { pending.complete(Unit); finish.await(); sample("transactions-page-1") }
        val read = async { service.window(recent) }
        pending.await()
        fake.reply(response(status = 204))
        service.delete(id(201))
        fake.give("transactions-page-2")
        finish.complete(Unit)
        read.await()
        fake.offline()
        assertEquals(listOf(id(202), id(203)), service.window(recent).value.map { it.id })
    }
}
