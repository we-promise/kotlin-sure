package am.sure.core

import am.sure.core.api.*
import am.sure.core.domain.*
import am.sure.core.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*


class SignUpTest {
    @Test fun validationPrecedesDeviceRegistrationOrNetworkAccess() = runTest {
        val fake = Fake()
        for ((input, issue) in listOf(
            "too" to Problem.PasswordLength,
            "lowcase1!" to Problem.PasswordCase,
            "Highcase!" to Problem.PasswordNumber,
            "Highcase1 " to Problem.PasswordSymbol,
        )) {
            fails(issue) { fake.connection.signUp(server, "new@example.invalid", input, null, null, null) }
        }
        fails(Problem.InvalidEmail) { fake.connection.signUp(server, "not valid", "Placeholder1!", null, null, null) }
        assertTrue(fake.calls.isEmpty())
        assertTrue(fake.memory.values.isEmpty())
    }

    @Test fun validationIsBoundedAndNeverBecomesAConnectionReport() = runTest {
        val fake = Fake()
        val reports = mutableListOf<ConnectionReport>()
        val longLine = "🌲".repeat(190)
        fake.reply(response("""{"errors":["  ","Placeholder1!","echo INVITE-TEST","   First sentence.  ",
            "Second sentence.","$longLine","Fourth sentence."],"message":"Other response."}""", 422))
        val refusal = assertFailsWith<AccountValidation> {
            reportConnection(today, ConnectionAction.Signup, false, false, reports::add) {
                fake.connection.signUp(server, "new@example.invalid", "Placeholder1!", null, null, "invite-test")
            }
        }
        assertEquals(listOf("First sentence.", "Second sentence.", "🌲".repeat(160)), refusal.sentences)
        assertEquals("InvalidInput", refusal.message)
        assertFalse("First sentence" in refusal.toString())
        assertEquals(Problem.InvalidInput, reports.single().problem)
        assertEquals(422, reports.single().status)
        assertFalse("First sentence" in reports.single().description())
        assertNull(fake.connection.currentId)
        assertTrue(fake.memory.values.values.none { "sentence" in it.decodeToString() })
    }

    @Test fun accountCreationCanUseFlatDetailsButNeverAnArbitraryResponse() {
        val route = "auth/sso_create_account"
        val details = apiFailure(422, """{"details":["Check your name."]}""", route)
        assertEquals(listOf("Check your name."), assertIs<AccountValidation>(details).sentences)
        val message = apiFailure(422, """{"details":{"field":"hidden"},"message":"Try again."}""", route)
        assertEquals(listOf("Try again."), assertIs<AccountValidation>(message).sentences)
        for (bad in listOf("raw server message", """{"error":"code"}""", """{"errors":[{"text":"abc"}]}""",
            """{"errors":["first\nsecond"]}""", """{"message":"${"x".repeat(17000)}"}""")) {
            assertFalse(apiFailure(422, bad, route) is AccountValidation)
        }
        assertFalse(apiFailure(422, """{"errors":["hidden"]}""", "transactions") is AccountValidation)
    }

    @Test fun ssoFailuresRespectTheOperationAndAllowHandOffRetry() = runTest {
        val fake = Fake()
        val link = AccountLink(server, "sample-ticket", "a@example.invalid", null, null, true)
        for ((code, expected) in listOf(400 to Problem.LinkExpired, 401 to Problem.SignIn, 403 to Problem.LinkUnavailable)) {
            fake.reply(response("{}", code))
            fails(expected) { fake.connection.link(link, "a@example.invalid", "sample") }
        }
        fake.reply(response("""{"mfa_required":true}""", 401))
        fails(Problem.AccountLink) { fake.connection.link(link, "a@example.invalid", "sample") }
        for ((code, expected) in listOf(400 to Problem.LinkExpired, 401 to Problem.LinkExpired, 403 to Problem.CreationUnavailable)) {
            fake.reply(response("{}", code))
            fails(expected) { fake.connection.create(link, null, null) }
        }
        fake.reply(response("""{"errors":["echo sample-ticket","Use a first name."]}""", 422))
        val refusal = assertFailsWith<AccountValidation> { fake.connection.create(link, null, null) }
        assertEquals(listOf("Use a first name."), refusal.sentences)
        assertNull(fake.connection.currentId)
        fake.reply(response("""{"access_token":"sample"}""", 201))
        fake.give("accounts-empty")
        val created = fake.connection.create(link, "Taylor", null)
        assertTrue(created.isCurrent())
    }

    @Test fun inviteRejectionCanBeRetriedAndEmptyNamesAreOmitted() = runTest {
        val fake = Fake()
        fake.reply(response("{}", 403))
        fails(Problem.InviteRequired) {
            fake.connection.signUp(server, "new@example.invalid", "Placeholder1!", null, null, null)
        }
        assertNull(fake.connection.currentId)
        fake.reply(response("""{"access_token":"test-only"}""", 201))
        fake.give("accounts-empty")
        val client = fake.connection.signUp(server, " new@example.invalid ", "Placeholder1!", " New ", " ", " example ")
        assertEquals(client.connectionId, fake.connection.currentId)
        val request = fake.calls[1]
        assertEquals("/api/v1/auth/signup", request.url.encodedPath)
        val body = Json.parseToJsonElement(request.body!!).jsonObject
        val user = body.getValue("user").jsonObject
        assertEquals("new@example.invalid", user.getValue("email").jsonPrimitive.content)
        assertEquals("New", user.getValue("first_name").jsonPrimitive.content)
        assertFalse("last_name" in user)
        assertEquals("example", body.getValue("invite_code").jsonPrimitive.content)
        assertEquals("android", body.getValue("device").jsonObject.getValue("device_type").jsonPrimitive.content)
    }
}
