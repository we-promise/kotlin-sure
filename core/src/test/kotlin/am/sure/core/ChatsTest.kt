package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class ChatsTest {
    @Test fun titleDoesNotSplitEmojiOrCombiningCharacters() {
        val prefix = "a".repeat(59)
        assertEquals(prefix + "🌲", (prefix + "🌲more").conversationTitle())
        assertEquals(prefix + "e\u0301", (prefix + "e\u0301x").conversationTitle())
        assertEquals("Short", "Short".conversationTitle())
    }

    @Test fun readsEveryPageAndOnlyAcceptsANewReplyAfterTheSubmittedMessage() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        val pauses = mutableListOf<Long>()
        val chats = Chats(client.auth, { pauses.add(it) }, 3)
        fake.give("chats-page-1", "chats-page-2")
        assertEquals(listOf(id(701), id(702), id(703)), chats.list().value.map { it.id })
        fake.give("chat-page-1", "chat-page-2-stale")
        fake.reply(sample("chat-message-submission", 201))
        fake.give("chat-page-1", "chat-page-2-stale")
        fake.give("chat-page-1", "chat-page-2-new-reply")
        fake.reply(response(fixture("chat-page-1").replace("\"total_count\":21", "\"total_count\":23")))
        fake.give("chat-page-2-new-reply")
        var confirmed: Message? = null
        val result = chats.send(id(701), "How am I doing?") { confirmed = it }
        assertEquals(id(702), confirmed?.id)
        assertEquals(23, result.messages.size)
        assertEquals(id(703), result.messages.last().id)
        assertEquals(listOf(1000L), pauses)
        assertEquals(1, fake.calls.count { it.method == Method.POST })
        fake.offline()
        assertEquals(result, chats.open(id(701)).value)
    }

    @Test fun aSinglePageIncludesBothSidesAndIsPrivateToTheRequestedChat() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        fake.give("chat-with-reply", "chat-with-reply")
        val detail = client.chats.open(id(701)).value
        assertEquals(listOf(true, false), detail.messages.map { it.fromUser })
        assertEquals("Your typed Sure response.", detail.messages.last().text)
        fails(Problem.Malformed) { client.chats.open(id(702)) }
        fake.offline()
        fails(Problem.Offline) { client.chats.open(id(702)) }
        fake.offline()
        assertEquals(detail, client.chats.open(id(701)).value)
    }

    @Test fun staleAnswerIsNeverResentAndPollingIsBounded() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        val waits = mutableListOf<Long>()
        val chats = Chats(client.auth, { waits.add(it) }, 6)
        fake.give("chat-stale-reply")
        fake.reply(sample("chat-message-submission", 201))
        repeat(6) { fake.give("chat-stale-reply") }
        fails(Problem.Pending) { chats.send(id(701), "How am I doing?") }
        assertEquals(listOf(1000L, 2000L, 4000L, 5000L, 5000L), waits)
        assertEquals(1, fake.calls.count { it.method == Method.POST })
    }

    @Test fun cancellationStopsPollingAndFailedSubmissionIsDistinct() = runTest {
        val fake = Fake()
        val client = fake.signedIn()
        val waiting = CompletableDeferred<Unit>()
        val chats = Chats(client.auth, { waiting.complete(Unit); awaitCancellation() })
        fake.give("chat-empty")
        fake.reply(sample("chat-message-submission", 201))
        fake.give("chat-stale-reply")
        val task = async { chats.send(id(701), "test") }
        waiting.await()
        task.cancelAndJoin()
        fake.give("chat-empty")
        fake.reply(sample("chat-message-failed", 201))
        fails(Problem.Server) { chats.send(id(701), "test") }
        assertTrue(fake.queue.isEmpty())
    }

    @Test fun chatWriteRoutesAndAccessFailures() = runTest {
        val fake = Fake()
        val chats = fake.signedIn().chats
        fake.reply(sample("chat-empty", 201))
        val created = chats.create("Questions")
        assertEquals(Destination.Server, created.destination)
        fake.reply(response("{}"))
        chats.rename(created.id, "Updated")
        assertEquals(Method.PATCH, fake.calls.last().method)
        fake.reply(response(status = 204))
        chats.delete(created.id)
        assertEquals(Method.DELETE, fake.calls.last().method)
        fake.reply(response("{}", 403))
        fails(Problem.Unavailable) { chats.list() }
        fake.reply(sample("error-insufficient-scope", 403))
        fails(Problem.Scope) { chats.list() }
    }

    @Test fun deviceHistoryCanBeRenamedAndDeletedIndependently() = runTest {
        val memory = Memory()
        var next = 0
        val local = LocalChats(memory, DeviceAssistant { prompt, history, context ->
            assertEquals("local", context)
            "${history.size}: $prompt"
        }, today) { id(++next) }
        val first = local.send(null, "Hello", "local")
        assertEquals(Destination.Device, first.chat.destination)
        val second = local.send(first.chat.id, "Again", "local")
        assertEquals("2: Again", second.messages.last().text)
        local.rename(second.chat.id, "Updated")
        assertEquals("Updated", local.list().single().title)
        assertEquals(4, local.open(first.chat.id).messages.size)
        local.delete(first.chat.id)
        assertTrue(memory.values.isEmpty())
        fails(Problem.Unavailable) { local.open(first.chat.id) }
    }

    @Test fun deviceModelFailureAndLogoutCannotCreateHistory() = runTest {
        val memory = Memory()
        val local = LocalChats(memory, DeviceAssistant { _, _, _ -> throw Failure(Problem.Unavailable) }, today)
        fails(Problem.Unavailable) { local.send(null, "test", "") }
        assertTrue(memory.values.isEmpty())
        val started = CompletableDeferred<Unit>()
        val late = CompletableDeferred<String>()
        val background = LocalChats(memory, DeviceAssistant { _, _, _ -> started.complete(Unit); late.await() }, today)
        val task = async { fails(Problem.StaleSession) { background.send(null, "test", "") } }
        started.await()
        background.clear()
        late.complete("reply")
        task.await()
        assertTrue(memory.values.isEmpty())
    }
}
