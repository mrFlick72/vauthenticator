package com.vauthenticator.identity.account.domain.emailverification

import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.profile
import com.vauthenticator.identity.account.domain.signup.SignUpEvent
import com.vauthenticator.identity.account.domain.signup.SignedUpAccount
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.RecordingEventsDispatcher
import com.vauthenticator.identity.ticket.domain.TicketCreator
import com.vauthenticator.identity.ticket.domain.TicketId
import com.vauthenticator.identity.ticket.domain.TicketPurpose
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class IssueEmailVerificationChallengeTest {

    private val now = Instant.parse("2026-12-19T10:00:00Z")
    private val accountRepository = mockk<AccountRepository>()
    private val ticketCreator = mockk<TicketCreator>()
    private val events = RecordingEventsDispatcher()

    private val uut = IssueEmailVerificationChallenge(
        accountRepository,
        ticketCreator,
        events,
        "https://vauthenticator.com",
        Clock.fixed(now, ZoneOffset.UTC),
        Duration.ofHours(24)
    )

    @Test
    fun `an email verification challenge is issued with its link, valid as long as its ticket`() {
        every { accountRepository.accountFor(EMAIL) } returns anAccount()
        every { ticketCreator.createTicketFor(EMAIL, "", TicketPurpose.EMAIL_VERIFICATION) } returns
            TicketId("A_TICKET")

        uut.execute(EMAIL)

        val event = events.dispatched.single() as EmailVerificationChallengeIssuedEvent
        assertEquals(EMAIL, event.principal)
        assertEquals(now, event.timeStamp)
        assertEquals(
            EmailVerificationChallenge(
                anAccount().profile(),
                "https://vauthenticator.com/email-verify/A_TICKET",
                now.plus(Duration.ofHours(24))
            ),
            event.payload
        )
        assertFalse(event.payload.toString().contains("A_TICKET"))
    }

    @Test
    fun `nothing is issued for an email already verified`() {
        every { accountRepository.accountFor(EMAIL) } returns anAccount().copy(emailVerified = true)

        uut.execute(EMAIL)

        assertTrue(events.dispatched.isEmpty())
        verify { ticketCreator wasNot io.mockk.Called }
    }

    @Test
    fun `an unknown email is an error`() {
        every { accountRepository.accountFor(EMAIL) } returns null

        assertThrows(AccountNotFoundException::class.java) { uut.execute(EMAIL) }
    }

    @Test
    fun `a sign up is followed by the challenge`() {
        val issueChallenge = mockk<IssueEmailVerificationChallenge> { every { execute(EMAIL) } just runs }
        val consumer = IssueEmailVerificationChallengeUponSignUpEventConsumer(issueChallenge)
        val signUp = SignUpEvent(EMAIL, A_CLIENT_APP_ID, now, SignedUpAccount(anAccount().profile()))

        assertTrue(consumer.handleable(signUp))
        consumer.accept(signUp)

        verify { issueChallenge.execute(EMAIL) }
    }
}
