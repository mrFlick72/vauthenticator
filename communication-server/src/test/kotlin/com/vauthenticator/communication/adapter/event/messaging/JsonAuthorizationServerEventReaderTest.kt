package com.vauthenticator.communication.adapter.event.messaging

import com.vauthenticator.communication.adapter.event.messaging.JsonAuthorizationServerEventReader
import com.vauthenticator.communication.domain.event.AuthorizationServerEvent
import com.vauthenticator.communication.domain.event.InvalidEventException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

/**
 * The authorization server keeps the contract of its events Channel; its examples are read from that project, the
 * same ones its own contract test publishes, so the two servers cannot drift apart.
 */
class JsonAuthorizationServerEventReaderTest {

    private val uut = JsonAuthorizationServerEventReader()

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
        val event = uut.read(contractExample("mfa-challenge-issued-sms.json"))

        assertThat(event).isEqualTo(
            AuthorizationServerEvent(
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
        val event = uut.read(contractExample("account-signed-up.json"))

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

    private fun contractExample(name: String) =
        Files.readString(Path.of("../auth-server/src/test/resources/authorization-server-events/$name"))
}
