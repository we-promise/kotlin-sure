package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*


class SessionPreferencesTest {
    private val assistant = DeviceAssistant { _, _, _ -> "On this device" }

    @Test fun restorationKeepsPreferencesAndPrivateChats() = runTest {
        val fake = Fake()
        val session = fake.signedIn()
        val local = LocalChats(fake.memory, assistant, today)
        val thread = local.forSession(session).send(null, "Question", "")
        assertFalse(session.preferences.current().opened)
        session.preferences.finishSetup()
        session.preferences.rememberTransactionAccount(id(789))
        val reopened = Fake(fake.memory).connection.restore()!!
        assertTrue(reopened.preferences.current().opened)
        assertEquals(id(789), reopened.preferences.current().transactionAccount)
        assertEquals(thread, local.forSession(reopened).open(thread.chat.id))
    }

    @Test fun aFailedAttemptKeepsHistoryAndSuccessChangesOwner() = runTest {
        val fake = Fake()
        val old = fake.signedIn()
        old.preferences.finishSetup()
        val local = LocalChats(fake.memory, assistant, today)
        val original = local.forSession(old)
        val thread = original.send(null, "Private thread", "")
        fake.reply(response("{}", 401))
        fails(Problem.SignIn) { fake.connection.apiKey(server, "rejected") }
        assertEquals(thread, original.open(thread.chat.id))
        assertTrue(old.preferences.current().opened)
        val saved = fake.memory.values.toMap()
        val other = fake.signedIn()
        fails(Problem.StaleSession) { old.preferences.finishSetup() }
        fails(Problem.StaleSession) { original.list() }
        // Even if an old file survives cleanup, its owner must match.
        for (key in listOf(LocalChats.key, SessionPreferences.key)) fake.memory.replace(key, saved.getValue(key))
        assertTrue(local.forSession(other).list().isEmpty())
        assertFalse(other.preferences.current().opened)
        assertNull(other.preferences.current().transactionAccount)
        fake.connection.logout()
        assertEquals(setOf("installation"), fake.memory.values.keys)
    }

    @Test fun aLateDeviceReplyCannotOverwriteNewSessionHistory() = runTest {
        val fake = Fake()
        val started = CompletableDeferred<Unit>()
        val late = CompletableDeferred<String>()
        val old = LocalChats(fake.memory, DeviceAssistant { _, _, _ ->
            started.complete(Unit)
            late.await()
        }, today).forSession(fake.signedIn())
        val pending = async { fails(Problem.StaleSession) { old.send(null, "Old question", "") } }
        started.await()
        val current = LocalChats(fake.memory, assistant, today).forSession(fake.signedIn())
        val saved = current.send(null, "Current question", "")
        late.complete("Old reply")
        pending.await()
        assertEquals(listOf(saved.chat), current.list())
    }

    @Test fun importUsesASeparateCountAndCategoryRequestsAreShared() = runTest {
        val fake = Fake()
        val transactions = fake.signedIn().transactions
        val source = Json.parseToJsonElement(fixture("transactions-page-1")).jsonObject["transactions"]!!.jsonArray.first()
        fake.reply(response("""{"transactions":[$source],"pagination":{"page":1,"per_page":1,"total_pages":121,"total_count":121}}"""))
        assertEquals(121, transactions.count())
        assertEquals("1", fake.calls.last().url.queryParameter("per_page"))
        assertNull(fake.calls.last().url.queryParameter("start_date"))
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val empty = response("""{"categories":[],"pagination":{"page":1,"per_page":100,"total_pages":0,"total_count":0}}""")
        fake.queue.add { entered.complete(Unit); resume.await(); empty }
        val first = async { transactions.categories() }
        entered.await()
        val second = async { transactions.categories() }
        resume.complete(Unit)
        assertEquals(first.await(), second.await())
        assertEquals(1, fake.calls.count { it.url.encodedPath.endsWith("/categories") })
        transactions.forgetCategories()
        fake.reply(empty)
        assertTrue(transactions.categories().isEmpty())
        assertEquals(2, fake.calls.count { it.url.encodedPath.endsWith("/categories") })
    }
}
