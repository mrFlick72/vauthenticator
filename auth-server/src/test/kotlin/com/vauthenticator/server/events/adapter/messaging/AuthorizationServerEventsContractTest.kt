package com.vauthenticator.server.events.adapter.messaging

import com.vauthenticator.server.account.domain.Date
import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.account.domain.Phone
import com.vauthenticator.server.account.domain.emailverification.EmailVerificationChallenge
import com.vauthenticator.server.account.domain.emailverification.EmailVerificationChallengeIssuedEvent
import com.vauthenticator.server.account.domain.profile
import com.vauthenticator.server.account.domain.signup.SignUpEvent
import com.vauthenticator.server.account.domain.signup.SignedUpAccount
import com.vauthenticator.server.mfa.domain.IssuedMfaChallenge
import com.vauthenticator.server.mfa.domain.MfaChallengeIssuedEvent
import com.vauthenticator.server.mfa.domain.MfaMethod
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.password.domain.Password
import com.vauthenticator.server.password.domain.changepassword.ChangePasswordEvent
import com.vauthenticator.server.password.domain.resetpassword.ResetPasswordChallenge
import com.vauthenticator.server.password.domain.resetpassword.ResetPasswordChallengeIssuedEvent
import com.vauthenticator.server.support.AccountTestFixture.anAccount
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

    private val account = anAccount().copy(
        username = "jane.doe@example.com",
        email = "jane.doe@example.com",
        firstName = "Jane",
        lastName = "Doe",
        authorities = setOf("ROLE_USER"),
        birthDate = Date.isoDateFor("1990-01-01"),
        phone = Phone.phoneFor("+39 333 1234567"),
        locale = null
    ).profile()
    private val jane = Email("jane.doe@example.com")

    private fun contractExample(name: String) =
        Files.readString(Path.of("src/test/resources/authorization-server-events/$name"))

    private fun assertPublishedAs(example: String, id: String) {
        val (key, payload) = published.single()
        check(key == id)
        JSONAssert.assertEquals(contractExample(example), payload, true)
    }

    @Test
    fun `a sign-up is published without its password`() {
        nextId = "1f3e6c2a-8d4b-4f0e-9c7a-2b5d8e1f4a60"

        underTest.accept(
            SignUpEvent(
                jane, ClientAppId("a-client-app"), Instant.parse("2026-12-05T10:00:00Z"),
                SignedUpAccount(account, Password("AN_ENCODED_PASSWORD"))
            )
        )

        assertPublishedAs("account-signed-up.json", nextId)
        assertFalse(published.single().second.contains("AN_ENCODED_PASSWORD"))
    }

    @Test
    fun `an email verification challenge`() {
        nextId = "7a2c9e41-3b6d-4f8a-b1e0-5d4c3b2a1f09"

        underTest.accept(
            EmailVerificationChallengeIssuedEvent(
                jane, ClientAppId.empty(), Instant.parse("2026-12-05T10:00:00Z"),
                EmailVerificationChallenge(
                    account, "https://auth.example.com/email-verify/a-ticket", Instant.parse("2026-12-06T10:00:00Z")
                )
            )
        )

        assertPublishedAs("email-verification-challenge-issued.json", nextId)
    }

    @Test
    fun `a reset password challenge`() {
        nextId = "0b7c2f1e-6a51-4a7e-9a43-6f1c8a2d9e10"

        underTest.accept(
            ResetPasswordChallengeIssuedEvent(
                jane, ClientAppId.empty(), Instant.parse("2026-12-05T10:00:30Z"),
                ResetPasswordChallenge(
                    account, "https://auth.example.com/reset-password/a-ticket", Instant.parse("2026-12-05T10:15:30Z")
                )
            )
        )

        assertPublishedAs("reset-password-challenge-issued.json", nextId)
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
        val changePassword = ChangePasswordEvent(jane, ClientAppId.empty(), Instant.now(), Password("A_PASSWORD"))

        assertFalse(underTest.handleable(changePassword))
        assertTrue(underTest.handleable(mfaChallengeIssued(MfaMethod.SMS_MFA_METHOD, "+39 333 1234567")))
    }

    private fun mfaChallengeIssued(mfaMethod: MfaMethod, mfaChannel: String) = MfaChallengeIssuedEvent(
        jane, ClientAppId.empty(), Instant.parse("2026-12-05T10:05:30Z"),
        IssuedMfaChallenge(account, mfaMethod, mfaChannel, "123456", Instant.parse("2026-12-05T10:15:30Z"))
    )
}
