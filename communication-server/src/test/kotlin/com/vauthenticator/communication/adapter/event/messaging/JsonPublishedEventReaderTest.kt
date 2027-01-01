package com.vauthenticator.communication.adapter.event.messaging

import com.vauthenticator.communication.adapter.event.messaging.JsonPublishedEventReader
import com.vauthenticator.communication.domain.event.EventMessages
import com.vauthenticator.communication.domain.event.PublishedEvent
import com.vauthenticator.communication.domain.event.InvalidEventException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/**
 * The authorization server and the identity server each keep the contract of their events Channel; the examples are
 * read from those projects, the same ones their own contract tests publish, so the servers cannot drift apart.
 */
class JsonPublishedEventReaderTest {

    private val uut = JsonPublishedEventReader()

    private val account = mapOf(
        "username" to "jane.doe@example.com",
        "email" to "jane.doe@example.com",
        "firstName" to "Jane",
        "lastName" to "Doe",
        "birthDate" to "1990-01-01",
        "phone" to "+39 333 1234567",
        "enabled" to true,
        "authorities" to listOf("ROLE_USER")
    )

    @Test
    fun `an event is read from the contract example, its account apart from the rest of the fact`() {
        val event = uut.read(authorizationServerExample("mfa-challenge-issued-sms.json"))

        assertThat(event).isEqualTo(
            PublishedEvent(
                id = "5d0f7a44-2f1b-4c8e-8a0e-1b9d3c7e2a61",
                type = "MfaChallengeIssued",
                account = account,
                data = mapOf(
                    "mfaMethod" to "SMS_MFA_METHOD",
                    "mfaChannel" to "+39 333 1234567",
                    "validUntil" to "2026-12-05T10:15:30Z"
                ),
                secret = mapOf("mfaCode" to "123456")
            )
        )
    }

    @Test
    fun `a sign-up has no secret`() {
        val event = uut.read(identityServerExample("account-signed-up.json"))

        assertThat(event.type).isEqualTo("AccountSignedUp")
        assertThat(event.account).isEqualTo(account)
        assertThat(event.secret).isEmpty()
    }

    @Test
    fun `fields this server does not know are ignored and a JSON null is no value`() {
        val event = uut.read(
            """{"id":"e-1","type":"SomethingNew","newField":1,"data":{"account":{"email":"a@b.c","phone":null}},"secret":null}"""
        )

        assertThat(event.account).isEqualTo(mapOf("email" to "a@b.c"))
        assertThat(event.secret).isEmpty()
    }

    @Test
    fun `a payload that is not an event, or has no id or type, is invalid`() {
        listOf("not json", """{"type":"AccountSignedUp"}""", """{"id":"e-1"}""").forEach {
            assertThatThrownBy { uut.read(it) }.isInstanceOf(InvalidEventException::class.java)
        }
    }

    @Test
    fun `the identity server's examples are read as the same events`() {
        val types = mapOf(
            "account-signed-up.json" to "AccountSignedUp",
            "email-verification-challenge-issued.json" to "EmailVerificationChallengeIssued",
            "reset-password-challenge-issued.json" to "ResetPasswordChallengeIssued"
        )

        types.forEach { (example, type) ->
            val event = uut.read(identityServerExample(example))

            assertThat(event.type).isEqualTo(type)
            assertThat(event.account).isEqualTo(account)
            assertThat(EventMessages.messageFor(event)).isNotNull()
        }
    }

    private fun authorizationServerExample(name: String) =
        Files.readString(Path.of("../auth-server/src/test/resources/authorization-server-events/$name"))

    private fun identityServerExample(name: String) =
        Files.readString(Path.of("../identity-server/src/test/resources/identity-server-events/$name"))
}
