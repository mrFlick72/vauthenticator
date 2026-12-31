package com.vauthenticator.identity.account.adapter.messaging

import com.vauthenticator.identity.account.domain.Date
import com.vauthenticator.identity.account.domain.FailedLoginLockRelease
import com.vauthenticator.identity.account.domain.FailedLoginLockReleaseReason
import com.vauthenticator.identity.account.domain.FailedLoginLockReleasedEvent
import com.vauthenticator.identity.account.domain.Phone
import com.vauthenticator.identity.account.domain.UserLocale
import com.vauthenticator.identity.account.domain.emailverification.EmailVerificationChallenge
import com.vauthenticator.identity.account.domain.emailverification.EmailVerificationChallengeIssuedEvent
import com.vauthenticator.identity.account.domain.profile
import com.vauthenticator.identity.account.domain.signup.SignUpEvent
import com.vauthenticator.identity.account.domain.signup.SignedUpAccount
import com.vauthenticator.identity.password.domain.changepassword.ChangePasswordEvent
import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLockApplied
import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLockAppliedEvent
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleAction
import com.vauthenticator.identity.password.domain.lifecycle.PasswordLifeCycleActionAppliedEvent
import com.vauthenticator.identity.password.domain.resetpassword.ResetPasswordChallenge
import com.vauthenticator.identity.password.domain.resetpassword.ResetPasswordChallengeIssuedEvent
import com.vauthenticator.identity.password.domain.resetpassword.ResetPasswordEvent
import com.vauthenticator.identity.support.AccountFixture.anAccount
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.skyscreamer.jsonassert.JSONAssert
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

private const val JANE = "jane.doe@example.com"

/**
 * This server keeps the contract of its events Channel (`docs/identity-server-events.md`). What it publishes must be
 * exactly its own examples, which its subscribers' tests will read too, so the two cannot drift apart.
 */
class IdentityServerEventsContractTest {

    private val published = mutableListOf<Pair<String, String>>()
    private var nextId = ""
    private val underTest = ChannelPublishingEventConsumer(
        { channel, key, payload -> published.add(key to payload).also { check(channel == "identity-server-events") } },
        "identity-server-events"
    ) { nextId }

    private val account = anAccount().copy(
        username = JANE,
        email = JANE,
        firstName = "Jane",
        lastName = "Doe",
        authorities = setOf("ROLE_USER"),
        birthDate = Date.isoDateFor("1990-01-01"),
        phone = Phone.phoneFor("+39 333 1234567"),
        locale = null
    )

    private fun contractExample(name: String) =
        Files.readString(Path.of("src/test/resources/identity-server-events/$name"))

    private fun assertPublishedAs(example: String, id: String) {
        val (key, payload) = published.single()
        check(key == id)
        JSONAssert.assertEquals(contractExample(example), payload, true)
    }

    private fun signUpEvent(locale: UserLocale? = null) = SignUpEvent(
        JANE, "a-client-app", Instant.parse("2026-12-05T10:00:00Z"),
        SignedUpAccount(account.copy(locale = locale).profile())
    )

    @Test
    fun `a sign-up`() {
        nextId = "1f3e6c2a-8d4b-4f0e-9c7a-2b5d8e1f4a60"

        underTest.accept(signUpEvent())

        assertPublishedAs("account-signed-up.json", nextId)
    }

    @Test
    fun `an email verification challenge`() {
        nextId = "7a2c9e41-3b6d-4f8a-b1e0-5d4c3b2a1f09"

        underTest.accept(
            EmailVerificationChallengeIssuedEvent(
                JANE, "", Instant.parse("2026-12-05T10:00:00Z"),
                EmailVerificationChallenge(
                    account.profile(), "https://auth.example.com/email-verify/a-ticket",
                    Instant.parse("2026-12-06T10:00:00Z")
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
                JANE, "", Instant.parse("2026-12-05T10:00:30Z"),
                ResetPasswordChallenge(
                    account.profile(), "https://auth.example.com/reset-password/a-ticket",
                    Instant.parse("2026-12-05T10:15:30Z")
                )
            )
        )

        assertPublishedAs("reset-password-challenge-issued.json", nextId)
    }

    // no example has one
    @Test
    fun `the locale of the account is its language tag`() {
        underTest.accept(signUpEvent(UserLocale.localeFrom("it-IT")))

        assertThat(published.single().second).contains(""""locale":"it-IT"""")
    }

    @Test
    fun `only the events on the list are published`() {
        val now = Instant.now()
        val inside = listOf(
            ChangePasswordEvent(JANE, "", now),
            ResetPasswordEvent(JANE, "", now),
            FailedLoginLockAppliedEvent(JANE, "", now, FailedLoginLockApplied(now)),
            FailedLoginLockReleasedEvent(
                JANE, "", now, FailedLoginLockRelease(FailedLoginLockReleaseReason.ADMIN_UNLOCK, now)
            ),
            PasswordLifeCycleActionAppliedEvent(JANE, "", now, PasswordLifeCycleAction.ACCOUNT_LOCK)
        )

        assertThat(inside).noneMatch { underTest.handleable(it) }
        assertThat(underTest.handleable(signUpEvent())).isTrue()
    }
}
