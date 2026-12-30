package com.vauthenticator.identity.password.domain.resetpassword

import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.password.adapter.spring.BcryptPasswordHasher
import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.password.domain.Password
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.password.domain.PasswordPolicy
import com.vauthenticator.identity.password.domain.PasswordPolicyViolation
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.identity.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.RecordingEventsDispatcher
import com.vauthenticator.identity.support.aPasswordHasher
import com.vauthenticator.identity.ticket.domain.InvalidTicketException
import com.vauthenticator.identity.ticket.domain.Ticket
import com.vauthenticator.identity.ticket.domain.TicketId
import com.vauthenticator.identity.ticket.domain.TicketPurpose.RESET_PASSWORD
import com.vauthenticator.identity.ticket.domain.TicketRepository
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private const val RAW_TICKET = "A_TICKET"

class ResetPasswordTest {

    private val now = Instant.parse("2026-12-30T10:00:00Z")
    private val id = TicketId(RAW_TICKET)
    private val ticket = Ticket(id, EMAIL, "", now.plusSeconds(60), RESET_PASSWORD)

    private val ticketRepository = mockk<TicketRepository> {
        every { find(id, RESET_PASSWORD) } returns ticket
        every { redeem(id, RESET_PASSWORD) } returns ticket
    }
    private val passwordPolicy = mockk<PasswordPolicy> { every { accept(any(), any()) } just runs }
    private val accountRepository = mockk<AccountRepository> { every { accountFor(EMAIL) } returns anAccount() }
    private val accountPasswords = mockk<AccountPasswords> { every { change(any(), any()) } just runs }
    private val history = mockk<PasswordHistoryRepository> { every { store(any(), any()) } just runs }
    private val events = RecordingEventsDispatcher()

    private fun resetPasswordWith(hasher: PasswordHasher = aPasswordHasher) = ResetPassword(
        ticketRepository,
        passwordPolicy,
        hasher,
        accountRepository,
        accountAdministrationFor(notAnAdministrator),
        accountPasswords,
        history,
        events,
        Clock.fixed(now, ZoneOffset.UTC)
    )

    private fun nothingWasWritten() {
        verify { accountPasswords wasNot io.mockk.Called }
        verify { history wasNot io.mockk.Called }
        assertTrue(events.dispatched.isEmpty())
    }

    @Test
    fun `the ticket is redeemed, then the password changes, goes in the history and is published`() {
        resetPasswordWith().execute(RAW_TICKET, "a new password")

        verifyOrder {
            ticketRepository.find(id, RESET_PASSWORD)
            passwordPolicy.accept(EMAIL, "a new password")
            ticketRepository.redeem(id, RESET_PASSWORD)
            accountPasswords.change(EMAIL, "hash-of-a new password")
            history.store(EMAIL, Password("hash-of-a new password"))
        }
        val event = events.dispatched.single() as ResetPasswordEvent
        assertEquals(EMAIL, event.principal)
        assertEquals(now, event.timeStamp)
        assertEquals(PasswordWasReset, event.payload)
    }

    @Test
    fun `a password the policy refuses leaves the ticket usable`() {
        every { passwordPolicy.accept(EMAIL, "weak") } throws PasswordPolicyViolation("too short")

        assertThrows(PasswordPolicyViolation::class.java) { resetPasswordWith().execute(RAW_TICKET, "weak") }

        verify(exactly = 0) { ticketRepository.redeem(any(), any()) }
        nothingWasWritten()
    }

    @Test
    fun `a password longer than bcrypt reads leaves the ticket usable`() {
        val bcrypt = BcryptPasswordHasher(BCryptPasswordEncoder(4))

        val error = assertThrows(IllegalArgumentException::class.java) {
            resetPasswordWith(bcrypt).execute(RAW_TICKET, "a!".repeat(37))
        }

        assertFalse(error.message!!.contains("a!a!"))
        verify(exactly = 0) { ticketRepository.redeem(any(), any()) }
        nothingWasWritten()
    }

    @Test
    fun `a missing, expired or foreign ticket is not valid`() {
        every { ticketRepository.find(id, RESET_PASSWORD) } returns null

        val error = assertThrows(InvalidTicketException::class.java) {
            resetPasswordWith().execute(RAW_TICKET, "a new password")
        }

        assertFalse(error.message!!.contains(RAW_TICKET))
        verify { passwordPolicy wasNot io.mockk.Called }
        nothingWasWritten()
    }

    @Test
    fun `a ticket used meanwhile is not valid`() {
        every { ticketRepository.redeem(id, RESET_PASSWORD) } returns null

        assertThrows(InvalidTicketException::class.java) {
            resetPasswordWith().execute(RAW_TICKET, "a new password")
        }

        nothingWasWritten()
    }

    // as the authorization server answers: success, with nothing to change
    @Test
    fun `the ticket of an account that does not exist changes nothing`() {
        every { accountRepository.accountFor(EMAIL) } returns null

        resetPasswordWith().execute(RAW_TICKET, "a new password")

        nothingWasWritten()
    }
}
