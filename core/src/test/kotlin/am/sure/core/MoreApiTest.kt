package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class MoreApiTest {
    @Test fun newCategoriesAndTagsKeepServerAssignedIdentity() = runTest {
        val fake = Fake()
        val service = fake.signedIn().transactions
        val tag = """{"id":"${id(6)}","name":"Essential","color":"#551216"}"""
        fake.reply(response(tag, 201))
        val created = service.saveTag("  Essential  ")
        assertEquals(id(6), created.id)
        fake.reply(response(tag.replace("Essential", "Core")))
        assertEquals("Core", service.saveTag("Core", created.id).name)
        fake.reply(response(tag))
        fails(Problem.Malformed) { service.saveTag("Other", id(7)) }
        fake.reply(response(status = 204))
        service.deleteTag(created.id)
        assertEquals(Method.DELETE, fake.calls.last().method)
        fake.reply(response(tag, 201))
        assertEquals(created.id, service.addCategory("Essential").id)
        fails(Problem.InvalidInput) { service.addCategory("   ") }
        fake.reply(response("[$tag,$tag]"))
        fails(Problem.Malformed) { service.tags() }
    }

    @Test fun nestedRulesAndRunsUseMetadataPaginationAndRuleFilter() = runTest {
        val fake = Fake()
        val api = fake.signedIn()
        val child = """{"id":"${id(5)}","condition_type":"transaction_name","operator":"like","value":"Market","sub_conditions":[]}"""
        val rule = """{"id":"${id(2)}","resource_type":"transaction","active":true,
            "conditions":[{"id":"${id(3)}","condition_type":"compound","operator":"or","sub_conditions":[$child]}],
            "actions":[{"id":"${id(4)}","action_type":"exclude_transaction"}]}"""
        fake.reply(response(collection("data", rule, meta = "meta", page = "current_page")))
        val entry = api.rules().single()
        assertEquals("Market", entry.conditions.single().children.single().value)
        fake.reply(response("""{"data":$rule}"""))
        assertEquals(entry, api.rule(entry.id))
        val run = """{"id":"${id(6)}","rule_id":"${id(2)}","execution_type":"manual","status":"success",
            "transactions_queued":9,"transactions_processed":8,"transactions_modified":3,"pending_jobs_count":1,
            "executed_at":"2026-08-27T08:04:03.123Z"}"""
        fake.reply(response(collection("data", run, meta = "meta", page = "current_page")))
        assertEquals(3, api.runs(entry.id).single().modified)
        assertEquals(entry.id, fake.calls.last().url.queryParameter("rule_id"))
        val failed = run.replace("success", "failed").dropLast(1) +
            ""","rule_name":"  ","error_message":" Check the category. "}"""
        fake.reply(response(collection("data", failed, meta = "meta", page = "current_page")))
        val result = api.runs().single()
        assertNull(result.name)
        assertEquals("Check the category.", result.errorMessage)
        fake.reply(response(collection("data", run, meta = "meta", page = "current_page")))
        fails(Problem.Malformed) { api.runs(id(9)) }
    }

    @Test fun syncHistoryReportsServerTotalAndLastCompletedRecord() = runTest {
        val fake = Fake()
        val api = fake.signedIn()
        val sync = """{"id":"${id(21)}","status":"completed","syncable":{"id":"${id(24)}","type":"Account","name":"Main"},
            "children_count":0,"created_at":"2026-08-27T02:00:00Z","completed_at":"2026-08-27T02:01:00Z"}"""
        fake.reply(response("""{"data":$sync}"""))
        fake.reply(response("""{"data":[$sync],"meta":{"page":1,"per_page":1,"total_pages":4,"total_count":4}}"""))
        val history = api.syncHistory()
        assertEquals(4, history.total)
        assertEquals(history.latest, history.items.single())
        assertEquals("Main", history.latest?.subject)
        assertEquals("/api/v1/syncs/latest", fake.calls[1].url.encodedPath)
    }

    @Test fun syncHistoryGroupsChildrenOnlyWhenTheirParentIsPresent() = runTest {
        val fake = Fake()
        val api = fake.signedIn()
        fun job(n: Int, status: String, parent: Int? = null): String {
            val owner = parent?.let { JsonPrimitive(id(it)) } ?: JsonNull
            return """{"id":"${id(n)}","status":"$status","syncable":{"id":"${id(80)}","type":"Family"},
                "parent_id":$owner,"children_count":0,"created_at":"2026-08-27T02:00:${n}Z"}"""
        }
        fun history(vararg items: String) {
            fake.reply(response("""{"data":null}"""))
            fake.reply(response("""{"data":[${items.joinToString()}],"meta":{"page":1,"per_page":100,
                "total_pages":1,"total_count":${items.size}}}"""))
        }
        history(job(20, "completed"), job(21, "syncing", 20), job(22, "stale", 19))
        val result = api.syncHistory()
        assertNull(result.latest)
        assertEquals(3, result.total)
        assertEquals(3, result.items.size)
        assertEquals(listOf(id(22), id(20)), result.recent.map { it.id })
        assertEquals(Sync.State.Stale, result.recent.first().status)
        history(job(23, "unknown"))
        fails(Problem.Malformed) { api.syncHistory() }
    }

    @Test fun transfersAndRejectedPairsKeepBothSidesReadOnly() = runTest {
        val fake = Fake()
        val api = fake.signedIn()
        fun side(n: Int, code: String) = """{"id":"${id(n)}","entry_id":"${id(n + 20)}","date":"2026-08-23",
            "account":{"id":"${id(n + 10)}","name":"Account $n"},"name":"Payment","kind":"funds_movement",
            "currency":"$code","amount_cents":1900}"""
        val pair = """"id":"${id(19)}","inflow_transaction":${side(1, "USD")},"outflow_transaction":${side(2, "CAD")}"""
        val item = """{$pair,"status":"confirmed","date":"2026-08-23","amount_cents":1900,"currency":"USD","transfer_type":"loan_payment"}"""
        fake.reply(response(collection("transfers", item)))
        assertEquals("loan_payment", api.transfers().single().kind)
        fake.reply(response(collection("rejected_transfers", "{$pair}")))
        val rejected = api.transfers(rejected = true).single()
        assertNull(rejected.amount)
        assertEquals("CAD", rejected.outflow.money.currency)
        assertEquals("USD", rejected.inflow.money.currency)
        assertTrue(fake.calls.all { it.method == Method.GET })
    }

    @Test fun demoCannotDeleteTheAccountAndAiNeedsAnExplicitServerAnswer() = runTest {
        val fake = Fake()
        fake.reply(response("""{"access_token":"sample"}"""))
        fake.give("accounts-empty")
        val demo = fake.connection.demo()
        fails(Problem.InvalidInput) { demo.deleteAccount() }
        fake.reply(response("""{"user":{"ai_enabled":false}}"""))
        assertFalse(demo.enableAi())
        assertEquals(Method.PATCH, fake.calls.last().method)
        val own = fake.signedIn()
        fake.reply(response("""{"message":"Deleted"}"""))
        own.deleteAccount()
        assertEquals("/api/v1/users/me", fake.calls.last().url.encodedPath)
        assertEquals(Method.DELETE, fake.calls.last().method)
    }
}
