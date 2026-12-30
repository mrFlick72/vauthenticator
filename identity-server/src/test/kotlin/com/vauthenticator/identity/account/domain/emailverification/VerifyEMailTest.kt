package com.vauthenticator.identity.account.domain.emailverification

import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.AccountFixture.anAccount
import com.vauthenticator.identity.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.identity.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils.jdbcClient
import com.vauthenticator.identity.support.JdbcUtils.resetDb
import com.vauthenticator.identity.support.holding
import com.vauthenticator.identity.ticket.adapter.jdbc.JdbcTicketRepository
import com.vauthenticator.identity.ticket.domain.InvalidTicketException
import com.vauthenticator.identity.ticket.domain.Ticket
import com.vauthenticator.identity.ticket.domain.TicketId
import com.vauthenticator.identity.ticket.domain.TicketPurpose
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant

private const val RAW_TICKET = "A_TICKET"

// the real ticket repository: which tickets it redeems is what these tests are about
class VerifyEMailTest {

    private val accountRepository = mockk<AccountRepository>()
    private val ticketRepository = JdbcTicketRepository(jdbcClient, Clock.systemUTC())

    private val uut =
        VerifyEMail(ticketRepository, accountRepository, accountAdministrationFor(notAnAdministrator))

    private val signedUp = anAccount().copy(accountNonLocked = false, enabled = false, emailVerified = false)

    @BeforeEach
    fun setUp() = resetDb()

    private fun aStoredTicket(purpose: TicketPurpose, expiresAt: Instant = Instant.now().plusSeconds(60)) =
        ticketRepository.store(Ticket(TicketId(RAW_TICKET), EMAIL, A_CLIENT_APP_ID, expiresAt, purpose))

    private fun tickets() = jdbcClient.sql("SELECT count(*) FROM TICKET").query(Int::class.java).single()

    @Test
    fun `verifying enables and unlocks the account`() {
        val written = accountRepository.holding(EMAIL, signedUp)
        aStoredTicket(TicketPurpose.EMAIL_VERIFICATION)

        uut.execute(RAW_TICKET)

        assertEquals(listOf(signedUp.copy(accountNonLocked = true, enabled = true, emailVerified = true)), written)
    }

    @Test
    fun `a reset-password ticket does not verify an email`() {
        aStoredTicket(TicketPurpose.RESET_PASSWORD)

        assertThrows(InvalidTicketException::class.java) { uut.execute(RAW_TICKET) }

        assertEquals(1, tickets())
        verify { accountRepository wasNot io.mockk.Called }
    }

    @Test
    fun `a ticket works once`() {
        val written = accountRepository.holding(EMAIL, signedUp)
        aStoredTicket(TicketPurpose.EMAIL_VERIFICATION)

        uut.execute(RAW_TICKET)
        assertThrows(InvalidTicketException::class.java) { uut.execute(RAW_TICKET) }

        assertEquals(1, written.size)
    }

    @Test
    fun `an expired ticket does not verify an email`() {
        aStoredTicket(TicketPurpose.EMAIL_VERIFICATION, Instant.now().minusSeconds(60))

        assertThrows(InvalidTicketException::class.java) { uut.execute(RAW_TICKET) }

        verify { accountRepository wasNot io.mockk.Called }
    }

    @Test
    fun `the ticket of an account that does not exist is not valid`() {
        accountRepository.holding(EMAIL, null)
        aStoredTicket(TicketPurpose.EMAIL_VERIFICATION)

        val error = assertThrows(InvalidTicketException::class.java) { uut.execute(RAW_TICKET) }

        assertFalse(error.message!!.contains(RAW_TICKET))
        assertFalse(error.message!!.contains(EMAIL))
        assertTrue(tickets() == 0)
    }
}
