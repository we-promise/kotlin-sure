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
