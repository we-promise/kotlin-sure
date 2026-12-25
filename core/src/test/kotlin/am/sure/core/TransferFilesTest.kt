package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class TransferFilesTest {
    private fun session(status: String = "pending", received: Boolean = false, identity: String = id(11)): String {
        val chunks = if (received) """[{"sequence":1}]""" else "[]"
        return """{"data":{"id":"${id(12)}","type":"SureImport","status":"$status",
            "client_session_id":"$identity","expected_chunks":1,"chunks_count":${if (received) 1 else 0},"chunks":$chunks}}"""
    }

    private fun Fake.submitted() = Json.parseToJsonElement(calls.last().body!!).jsonObject
    private val csv = "Transaction Date,Description,Value,Account\n2026-08-27,Example,-1.00,Checking"
    private val check = """{"data":{"valid":true,"stats":{"rows_count":1},
        "headers":["Transaction Date","Description","Value","Account"],"warnings":[],"errors":[]}}"""
    private val job = """{"data":{"id":"${id(15)}","type":"TransactionImport","status":"complete",
        "created_at":"2026-08-27T00:00:00Z","status_detail":{"terminal":true},
        "stats":{"rows_count":1,"valid_rows_count":1,"invalid_rows_count":0}}}"""

    @Test fun csvOnlyPublishesWhenAskedAndGuessingDoesNotOverwriteUserChoices() = runTest {
        val fake = Fake()
        val api = fake.signedIn().imports
        val options = CsvOptions(account = id(101), number = "1,234.56")
        fake.reply(response(check))
        val result = api.check(options.file(csv))
        assertTrue(result.valid)
        assertFalse("publish" in fake.submitted())
        val mapping = options.guess(result.headers)
        assertEquals("Transaction Date", mapping.columns.date)
        assertEquals("Description", mapping.columns.name)
        assertEquals("Value", mapping.columns.amount)
        assertEquals(mapping, mapping.guess(listOf("Name")))
        fake.reply(response(job, 201))
        val imported = api.publish(mapping.file(csv))
        assertTrue(imported.terminal)
        assertEquals("true", fake.submitted().getValue("publish").jsonPrimitive.content)
        assertEquals("TransactionImport", fake.submitted().getValue("type").jsonPrimitive.content)
        assertEquals("Value", fake.submitted().getValue("amount_col_label").jsonPrimitive.content)
        assertEquals("1,234.56", fake.submitted().getValue("number_format").jsonPrimitive.content)
        fake.reply(response(job))
        assertEquals(imported, api.fetch(id(15)))
        fails(Problem.InvalidInput) { api.publish(options.file("   ")) }
        fails(Problem.InvalidInput) { api.check(options.file("a\u0000b")) }
    }

    @Test fun statsAndRowsUseTheRequestedPageAndRejectMalformedRecords() = runTest {
        val fake = Fake()
        val api = fake.signedIn().imports
        val row = """{"data":[{"id":"${id(80)}","row_number":3,"valid":false,"errors":["Select a date."],
            "fields":{"name":"Sample","amount":"1.00"}}],"meta":{"current_page":2,"per_page":1,"total_count":2,"total_pages":2}}"""
        fake.reply(response(row))
        val result = api.rows(id(15), 2)
        assertEquals(2, result.pages)
        assertEquals("Select a date.", result.rows.single().errors.single())
        assertEquals("2", fake.calls.last().url.queryParameter("page"))
        fake.reply(response(row))
        fails(Problem.Malformed) { api.rows(id(15), 1) }
        fake.reply(response(job.replace("\"rows_count\":1", "\"rows_count\":-1")))
        fails(Problem.Malformed) { api.fetch(id(15)) }
    }

    @Test fun ndjsonChunkingRespectsUtf8BoundariesAndCompleteLines() {
        val parts = Imports.chunks("é\r\na\n\nβ\nx\n", limit = 5)
        assertEquals(listOf("é\na\n", "β\nx\n"), parts)
        fails(Problem.TooLarge) { Imports.chunks("ééé", limit = 6) }
        fails(Problem.InvalidInput) { Imports.chunks(" \n\t\n") }
    }

    @Test fun archiveChecksAndManualRetryReuseSessionAndNeverDuplicateChunks() = runTest {
        val fake = Fake()
        val imports = fake.signedIn().imports
        fake.reply(response(check))
        assertTrue(imports.checkArchive("{}").valid)
        assertEquals("SureImport", fake.submitted().getValue("type").jsonPrimitive.content)
        fake.reply(response(session(), 201))
        fake.offline()
        fails(Problem.Offline) { imports.restore("{}", id(11)) }
        assertEquals("${id(11)}-1", fake.submitted().getValue("client_chunk_id").jsonPrimitive.content)
        fake.reply(response(session(received = true), 201))
        fake.reply(response(session("importing", true), 202))
        fake.reply(response(session("complete", true)))
        val results = mutableListOf<Pair<Int, Int>>()
        val state = imports.restore("{}", id(11), { seq, max -> results.add(seq to max) }, {})
        assertEquals("complete", state)
        assertEquals(listOf(1 to 1), results)
        assertEquals(1, fake.calls.count { it.url.encodedPath.endsWith("/chunks") })
        assertEquals(1, fake.calls.count { it.url.encodedPath.endsWith("/publish") })
    }

    @Test fun malformedImportSessionNeverPublishes() = runTest {
        val fake = Fake()
        val api = fake.signedIn().imports
        fake.reply(response(session(identity = id(99)), 201))
        fails(Problem.Malformed) { api.restore("{}", id(11)) }
        fake.reply(response(session(), 201))
        fake.reply(response(session(), 201))
        fails(Problem.Malformed) { api.restore("{}", id(11)) }
        assertTrue(fake.calls.none { it.url.encodedPath.endsWith("/publish") })
    }

    @Test fun signedExportDoesNotForwardCredentialsOrServerMetadata() = runTest {
        val fake = Fake()
        val api = fake.signedIn().exports
        fake.reply(Answer(302, byteArrayOf(), location = "https://files.example/sample.ndjson"))
        fake.reply(Answer(200, "{}".encodeToByteArray(), "application/octet-stream"))
        assertContentEquals("{}".encodeToByteArray(), api.download(id(4)))
        assertEquals("X-Api-Key", fake.calls[1].authorization?.first)
        assertEquals("kotlin_mobile", fake.calls[1].clientCategory)
        val file = fake.calls.last()
        assertEquals("files.example", file.url.host)
        assertNull(file.authorization)
        assertNull(file.clientCategory)
        assertEquals(64L * 1024 * 1024, file.limit)
        for (bad in listOf("http://files.example/x", "https://name@files.example/x", "https://files.example/x#x")) {
            fake.reply(Answer(302, byteArrayOf(), location = bad))
            fails(Problem.Gateway) { api.download(id(4)) }
        }
        fake.reply(Answer(302, byteArrayOf(), location = "/same-host"))
        fake.reply(Answer(302, byteArrayOf(), location = "/extra"))
        fails(Problem.Gateway) { api.download(id(4)) }
        assertEquals("/same-host", fake.calls.last().url.encodedPath)
        assertNull(fake.calls.last().authorization)
    }

    @Test fun theFreeDemoCannotExtendItsGrantToAnExternalExportHost() = runTest {
        val fake = Fake()
        fake.entitled = false
        fake.reply(response("""{"access_token":"sample"}"""))
        fake.give("accounts-empty")
        val service = fake.connection.demo().exports
        fake.reply(Answer(302, byteArrayOf(), location = "https://files.example/export"))
        fails(Problem.Paused) { service.download(id(4)) }
        assertEquals(3, fake.calls.size)
        assertTrue(fake.calls.all { it.url.host == "demo.sure.am" })
        fake.reply(Answer(302, byteArrayOf(), location = "/export"))
        fake.reply(Answer(200, "{}".encodeToByteArray(), "application/octet-stream"))
        assertContentEquals("{}".encodeToByteArray(), service.download(id(4)))
        assertNull(fake.calls.last().authorization)
    }

    @Test fun exportRechecksEntitlementBeforeFileTransfer() = runTest {
        val fake = Fake()
        val api = fake.signedIn().exports
        fake.queue.add {
            fake.entitled = false
            Answer(302, byteArrayOf(), location = "https://files.example/file.ndjson")
        }
        fails(Problem.Paused) { api.download(id(4)) }
        assertEquals(2, fake.calls.size)
    }

    @Test fun exportStopsPollingWhenReadyAndSurfacesFailedJobs() = runTest {
        val fake = Fake()
        val api = fake.signedIn().exports
        fun export(status: String, code: Int = 200) = response("""{"data":{"id":"${id(25)}","status":"$status",
            "filename":"sure.ndjson","created_at":"2026-08-27T00:00:00Z","downloadable":true,
            "file":{"attached":${status == "completed"},"byte_size":103}}}""", code)
        fake.reply(export("pending", 202))
        val job = api.request()
        assertFalse(job.downloadable)
        fake.reply(export("processing"))
        fake.reply(export("completed"))
        val waits = mutableListOf<Long>()
        assertTrue(api.await(job) { waits.add(it) }.downloadable)
        assertEquals(listOf(2000L, 2000L), waits)
        fake.reply(export("failed"))
        assertEquals("failed", api.await(job) {}.status)
        repeat(30) { fake.reply(export("processing")) }
        waits.clear()
        assertEquals("processing", api.await(job) { waits.add(it) }.status)
        assertEquals(List(30) { 2_000L }, waits)
        assertEquals(1, fake.calls.count { it.method == Method.POST })
    }
}
