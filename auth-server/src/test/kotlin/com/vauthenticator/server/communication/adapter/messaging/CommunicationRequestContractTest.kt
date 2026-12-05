package com.vauthenticator.server.communication.adapter.messaging

import com.vauthenticator.server.account.domain.Date
import com.vauthenticator.server.account.domain.Phone
import com.vauthenticator.server.communication.domain.CommunicationRequestEMailSender
import com.vauthenticator.server.communication.domain.CommunicationRequestSmsSender
import com.vauthenticator.server.communication.domain.EMailType
import com.vauthenticator.server.communication.domain.SmsType
import com.vauthenticator.server.support.AccountTestFixture.anAccount
import org.junit.jupiter.api.Test
import org.skyscreamer.jsonassert.JSONAssert
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/**
 * The communication server owns the request contract. What this server publishes must be exactly the communication
 * server's own examples, read from that project so the two cannot drift apart.
 */
class CommunicationRequestContractTest {

    private val published = mutableListOf<Pair<String, String>>()
    private val sender = MessagingCommunicationRequestSender(
        { channel, key, payload -> published.add(key to payload).also { check(channel == "communication-requests") } },
        "communication-requests"
    )
    private val validUntil = Instant.parse("2026-12-05T10:15:30Z")
    private val account = anAccount().copy(
        username = "jane.doe@example.com",
        email = "jane.doe@example.com",
        firstName = "Jane",
        lastName = "Doe",
        authorities = setOf("ROLE_USER"),
        birthDate = Date.isoDateFor("1990-01-01"),
        phone = Phone.phoneFor("+39 333 1234567"),
        locale = null
    )

    private fun contractExample(name: String) =
        Files.readString(Path.of("../communication-server/src/test/resources/communication-requests/$name"))

    private fun clockFor(ttl: Duration) = Clock.fixed(validUntil.minus(ttl), ZoneOffset.UTC)

    @Test
    fun `a reset password email request is the contract's example`() {
        val ttl = Duration.ofMinutes(15)
        CommunicationRequestEMailSender(
            EMailType.RESET_PASSWORD, sender, clockFor(ttl), { "0b7c2f1e-6a51-4a7e-9a43-6f1c8a2d9e10" }, ttl
        ).sendFor(account, mapOf("resetPasswordLink" to "https://auth.example.com/reset-password/a-ticket"))

        val (key, payload) = published.single()
        check(key == "0b7c2f1e-6a51-4a7e-9a43-6f1c8a2d9e10")
        JSONAssert.assertEquals(contractExample("email-reset-password.json"), payload, true)
    }

    @Test
    fun `an MFA sms request is the contract's example`() {
        val ttl = Duration.ofSeconds(600)
        CommunicationRequestSmsSender(
            SmsType.MFA, sender, clockFor(ttl), { "5d0f7a44-2f1b-4c8e-8a0e-1b9d3c7e2a61" }, ttl
        ).sendFor(account, mapOf("phone" to "+39 333 1234567", "mfaCode" to "123456"))

        JSONAssert.assertEquals(contractExample("sms-mfa.json"), published.single().second, true)
    }
}
