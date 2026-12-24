package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*


class TransactionActionsTest {
    @Test fun inlineChangesOnlyTouchTheChosenProperty() = runTest {
        val fake = Fake()
        val transactions = fake.signedIn().transactions
        val row = Json.parseToJsonElement(fixture("transactions-page-1")).jsonObject["transactions"]!!.jsonArray.first()
        fun sent() = Json.parseToJsonElement(fake.calls.last().body!!).jsonObject["transaction"]!!.jsonObject
        fake.reply(response(row.toString()))
        transactions.assignMerchant(id(201), id(401))
        assertEquals(buildJsonObject { put("merchant_id", id(401)) }, sent())
        assertEquals(Method.PATCH, fake.calls.last().method)
        assertEquals("/api/v1/transactions/${id(201)}", fake.calls.last().url.encodedPath)
        fake.reply(response(row.toString()))
        transactions.assignTags(id(201), linkedSetOf(id(506), id(501)))
        assertEquals(buildJsonObject {
            putJsonArray("tag_ids") { add(id(501)); add(id(506)) }
        }, sent())
        fake.reply(response(row.toString()))
        transactions.assignTags(id(201), emptySet())
        assertEquals(buildJsonObject { putJsonArray("tag_ids") {} }, sent())
        fake.reply(response(row.toString()))
        transactions.move(id(201), null)
        assertEquals(buildJsonObject { put("category_id", JsonNull) }, sent())
    }

    @Test fun mismatchedTransactionCannotBeAccepted() = runTest {
        val fake = Fake()
        val transactions = fake.signedIn().transactions
        val row = Json.parseToJsonElement(fixture("transactions-page-1")).jsonObject["transactions"]!!.jsonArray.first()
        fake.reply(response(row.toString()))
        fails(Problem.Malformed) { transactions.assignMerchant(id(202), id(401)) }
        fake.reply(sample("error-validation", 422))
        fails(Problem.InvalidInput) { transactions.assignTags(id(201), emptySet()) }
        assertEquals(3, fake.calls.size)
    }
}
