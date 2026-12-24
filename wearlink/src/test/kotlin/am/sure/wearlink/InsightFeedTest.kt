package am.sure.wearlink

import kotlin.test.*

class InsightFeedTest {
    private val row = WatchInsight("spending_change", "Test", "On your phone", "high")

    @Test fun clockChangesAndLateMessagesCannotUndoLogout() {
        val watch = FeedReceiver()
        val original = FeedCodec.encode("stable", 1, 1000, listOf(row))
        assertEquals(listOf(row), watch.accept(original)?.records)
        val clear = watch.accept(FeedCodec.encode("stable", 2, 0, null))
        assertEquals(false, clear?.sharing)
        assertEquals(emptyList(), clear?.records)
        assertEquals(clear, watch.accept(original))
        assertEquals(clear, watch.accept(FeedCodec.encode("stable", 2, 2000, listOf(row))))
        val new = watch.accept(FeedCodec.encode("reinstall", 1, 0, emptyList()))
        assertEquals(true, new?.sharing)
        assertEquals(new, watch.accept(FeedCodec.encode("stable", 3, 2000, listOf(row))))
    }

    @Test fun sizeBoundLeavesOnlyCompleteInsights() {
        val long = row.copy(body = "é".repeat(12000))
        val snapshot = FeedCodec.encode("stable", 4, 0, List(100) { long })
        assertTrue(snapshot.size <= 90 * 1024)
        val decoded = assertNotNull(FeedCodec.decode(snapshot))
        assertTrue(decoded.moreOnPhone)
        assertTrue(decoded.records.isNotEmpty() && decoded.records.all { it == long })
        assertTrue(FeedCodec.decode(FeedCodec.encode("stream", 5, 1, listOf(row.copy(body = "x".repeat(20000)))))!!.moreOnPhone)
    }

    @Test fun malformedDataNeverBecomesAnInsight() {
        for (raw in listOf("{}", "null", "[]", "wrong")) assertNull(FeedCodec.decode(raw.encodeToByteArray()))
        assertNull(FeedCodec.decode(byteArrayOf(0xff.toByte())))
        assertNull(FeedCodec.decode(ByteArray(92_161)))
        assertFailsWith<IllegalArgumentException> { FeedCodec.encode("bad stream", 1, 0, listOf(row)) }
        assertFailsWith<IllegalArgumentException> { FeedCodec.encode("stream", 0, 0, listOf(row)) }
        val valid = FeedCodec.encode("stream", 1, 0, listOf(row))
        val receiver = FeedReceiver()
        val saved = receiver.accept(valid)
        assertEquals(saved, receiver.accept(byteArrayOf(1, 2)))
    }
}
