package com.vauthenticator.server.events.adapter.messaging

import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.events.MfaChallengeIssuedEvent
import com.vauthenticator.server.events.MfaDeviceRevokedEvent
import com.vauthenticator.server.mfa.domain.IssuedMfaChallenge
import com.vauthenticator.server.mfa.domain.MfaDeviceId
import com.vauthenticator.server.mfa.domain.MfaDeviceRevoked
import com.vauthenticator.server.mfa.domain.MfaMethod
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.support.AccountTestFixture.anAccountHolder
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.skyscreamer.jsonassert.JSONAssert
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/**
 * This server keeps the contract of its events Channel (`docs/authorization-server-events.md`). What it publishes must
 * be exactly its own examples, which the communication server's tests read too, so the two cannot drift apart.
 */
class AuthorizationServerEventsContractTest {

    private val published = mutableListOf<Pair<String, String>>()
    private var nextId = ""
    private val underTest = ChannelPublishingEventConsumer(
        { channel, key, payload -> published.add(key to payload).also { check(channel == "authorization-server-events") } },
        "authorization-server-events"
    ) { nextId }

    private val account = anAccountHolder().copy(
        username = "jane.doe@example.com",
        email = "jane.doe@example.com",
        firstName = "Jane",
        lastName = "Doe",
        authorities = setOf("ROLE_USER"),
        birthDate = "1990-01-01",
        phone = "+39 333 1234567",
        locale = null
    )
    private val jane = Email("jane.doe@example.com")

    private fun contractExample(name: String) =
        Files.readString(Path.of("src/test/resources/authorization-server-events/$name"))

    private fun assertPublishedAs(example: String, id: String) {
        val (key, payload) = published.single()
        check(key == id)
        JSONAssert.assertEquals(contractExample(example), payload, true)
    }

    @Test
    fun `an MFA challenge on an SMS device`() {
        nextId = "5d0f7a44-2f1b-4c8e-8a0e-1b9d3c7e2a61"

        underTest.accept(mfaChallengeIssued(MfaMethod.SMS_MFA_METHOD, "+39 333 1234567"))

        assertPublishedAs("mfa-challenge-issued-sms.json", nextId)
    }

    @Test
    fun `an MFA challenge on an email device`() {
        nextId = "9e8d7c6b-5a49-4382-9170-6f5e4d3c2b1a"

        underTest.accept(mfaChallengeIssued(MfaMethod.EMAIL_MFA_METHOD, "jane.mfa@example.com"))

        assertPublishedAs("mfa-challenge-issued-email.json", nextId)
    }

    @Test
    fun `only the events on the list are published`() {
        val deviceRevoked = MfaDeviceRevokedEvent(
            jane, ClientAppId.empty(), Instant.now(), MfaDeviceRevoked(MfaDeviceId("A_DEVICE"), MfaMethod.SMS_MFA_METHOD)
        )

        assertFalse(underTest.handleable(deviceRevoked))
        assertTrue(underTest.handleable(mfaChallengeIssued(MfaMethod.SMS_MFA_METHOD, "+39 333 1234567")))
    }

    private fun mfaChallengeIssued(mfaMethod: MfaMethod, mfaChannel: String) = MfaChallengeIssuedEvent(
        jane, ClientAppId.empty(), Instant.parse("2026-12-05T10:05:30Z"),
        IssuedMfaChallenge(account, mfaMethod, mfaChannel, "123456", Instant.parse("2026-12-05T10:15:30Z"))
    )
}
