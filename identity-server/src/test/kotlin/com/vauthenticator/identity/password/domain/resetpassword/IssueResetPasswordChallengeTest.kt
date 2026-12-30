package com.vauthenticator.identity.password.domain.resetpassword

import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.profile
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.RecordingEventsDispatcher
import com.vauthenticator.identity.ticket.domain.TicketCreator
import com.vauthenticator.identity.ticket.domain.TicketId
import com.vauthenticator.identity.ticket.domain.TicketPurpose
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class IssueResetPasswordChallengeTest {

    private val now = Instant.parse("2026-12-19T10:00:00Z")
    private val accountRepository = mockk<AccountRepository>()
    private val ticketCreator = mockk<TicketCreator>()
    private val events = RecordingEventsDispatcher()

    private val uut = IssueResetPasswordChallenge(
        accountRepository,
        ticketCreator,
        events,
        "https://vauthenticator.com",
        Clock.fixed(now, ZoneOffset.UTC),
        Duration.ofMinutes(15)
    )

    @Test
    fun `a reset password challenge is issued with its link, valid as long as its ticket`() {
        every { accountRepository.accountFor(EMAIL) } returns anAccount()
        every { ticketCreator.createTicketFor(EMAIL, "", TicketPurpose.RESET_PASSWORD) } returns TicketId("A_TICKET")

        uut.execute(EMAIL)

        val event = events.dispatched.single() as ResetPasswordChallengeIssuedEvent
        assertEquals(EMAIL, event.principal)
        assertEquals(now, event.timeStamp)
        assertEquals(
            ResetPasswordChallenge(
                anAccount().profile(),
                "https://vauthenticator.com/reset-password/A_TICKET",
                now.plus(Duration.ofMinutes(15))
            ),
            event.payload
        )
        assertFalse(event.payload.toString().contains("A_TICKET"))
    }

    @Test
    fun `nothing is issued for an unknown email`() {
        every { accountRepository.accountFor("unknown@domain.com") } returns null

        uut.execute("unknown@domain.com")

        assertTrue(events.dispatched.isEmpty())
        verify { ticketCreator wasNot io.mockk.Called }
    }
}
