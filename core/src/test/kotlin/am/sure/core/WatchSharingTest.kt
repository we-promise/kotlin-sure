package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

import am.sure.wearlink.FeedCodec

class WatchSharingTest {
    private val memory = Memory()
    private var identity: String? = "household-one"
    private val output = mutableListOf<ByteArray>()
    private val records = Read(listOf(
        Insight(id(123), "Amount €8.50", "Your 2 payments are lower.", "medium", "active", null, "spending"),
    ), today.instant())
    private var connected = true
    private fun make() = WatchSharing(memory, WatchTransport {
        output.add(it)
        connected
    }, today, { identity }, { "personal-watch-stream" })

    @Test fun noDataLayerOperationBeforeExplicitConsent() = runTest {
        val sharing = make()
        assertFalse(sharing.reconcile().enabled)
        assertFalse(sharing.send(identity!!, records, false).enabled)
        assertTrue(output.isEmpty())
        assertTrue(memory.values.isEmpty())
        assertTrue(sharing.send(identity!!, records, private = true, confirmed = true).enabled)
        val published = output.single().decodeToString()
        for (secret in listOf(identity!!, id(123), "€8.50", "2 payments")) assertFalse(secret in published)
        val row = FeedCodec.decode(output.single())!!.records.single()
        assertEquals("spending", row.type)
        assertEquals("Amount ••••", row.title)
        assertEquals("Your •••• payments are lower.", row.body)
        assertTrue(make().reconcile().enabled)
    }

    @Test fun replacementAndLateResultsCannotReuseConsent() = runTest {
        val sharing = make()
        val owner = identity!!
        sharing.send(owner, records, false, confirmed = true)
        identity = "household-two"
        assertFalse(sharing.reconcile().enabled)
        assertFalse(FeedCodec.decode(output.last())!!.sharing)
        assertTrue(FeedCodec.decode(output.last())!!.records.isEmpty())
        fails(Problem.StaleSession) { sharing.send(owner, records, false, confirmed = true) }
        assertFalse(sharing.send(identity!!, records, false).enabled)
        assertEquals(2, output.size)
    }

    @Test fun failedClearResumesAfterRestartWithoutResendingFinancialData() = runTest {
        val sharing = make()
        sharing.send(identity!!, records, false, confirmed = true)
        connected = false
        val status = sharing.disable(identity!!)
        assertTrue(status.failed && status.clearing && !status.enabled)
        connected = true
        identity = null
        assertEquals(WatchStatus(), make().reconcile())
        val packets = output.map { FeedCodec.decode(it)!! }
        assertEquals(listOf(true, false, false), packets.map { it.sharing })
        assertEquals(listOf(1L, 2L, 3L), packets.map { it.revision })
        assertEquals(1, packets.map { it.stream }.distinct().size)
        assertTrue(packets.drop(1).all { it.records.isEmpty() })
        make().reconcile()
        assertEquals(3, output.size)
    }

    @Test fun aChangeDuringPublicationIsImmediatelyFollowedByAClear() = runTest {
        val sharing = WatchSharing(memory, WatchTransport {
            output.add(it)
            identity = null
            true
        }, today, { identity }, { "stream" })
        assertFalse(sharing.send(identity!!, records, false, confirmed = true).enabled)
        assertEquals(listOf(true, false), output.map { FeedCodec.decode(it)!!.sharing })
    }
}
