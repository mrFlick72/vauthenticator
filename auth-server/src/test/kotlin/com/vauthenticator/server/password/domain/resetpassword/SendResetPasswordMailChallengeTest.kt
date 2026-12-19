package com.vauthenticator.server.password.domain.resetpassword

import com.vauthenticator.server.ticket.domain.TicketContext
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.support.RecordingEventsDispatcher
import com.vauthenticator.server.account.domain.profile
import com.vauthenticator.server.events.ResetPasswordChallengeIssuedEvent
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.support.AccountTestFixture.anAccount
import com.vauthenticator.server.ticket.domain.TicketCreator
import com.vauthenticator.server.ticket.domain.TicketId
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.verify
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@ExtendWith(MockKExtension::class)
class SendResetPasswordMailChallengeTest {

    lateinit var underTest: SendResetPasswordMailChallenge

    @MockK
    lateinit var accountRepository: AccountRepository

    @MockK
    lateinit var ticketCreator: TicketCreator

    private val eventsDispatcher = RecordingEventsDispatcher()
    private val dispatched = eventsDispatcher.dispatched
    private val now = Instant.parse("2026-12-19T10:00:00Z")

    @BeforeEach
    fun setUp() {
        underTest = SendResetPasswordMailChallenge(
            accountRepository,
            ticketCreator,
            eventsDispatcher,
            "https://vauthenticator.com",
            Clock.fixed(now, ZoneOffset.UTC),
            Duration.ofMinutes(15)
        )
    }

    @Test
    fun `when the reset password challenge is sent`() {
        val anAccount = anAccount()

        every { accountRepository.accountFor(anAccount.email) } returns anAccount
        every {
            ticketCreator.createTicketFor(anAccount, ClientAppId.empty(), TicketContext.resetPasswordContext())
        } returns TicketId("A_TICKET")

        underTest.sendResetPasswordMailFor(anAccount.email)

        val event = dispatched.single() as ResetPasswordChallengeIssuedEvent
        assertEquals(anAccount.email, event.principal)
        assertEquals(
            ResetPasswordChallenge(
                anAccount.profile(),
                "https://vauthenticator.com/reset-password/A_TICKET",
                now.plus(Duration.ofMinutes(15))
            ),
            event.payload
        )
    }

    @Test
    fun `nothing is issued for an unknown email`() {
        every { accountRepository.accountFor("unknown@domain.com") } returns null

        underTest.sendResetPasswordMailFor("unknown@domain.com")

        assertTrue(dispatched.isEmpty())
        verify(exactly = 0) { ticketCreator.createTicketFor(any(), any(), any()) }
    }

}