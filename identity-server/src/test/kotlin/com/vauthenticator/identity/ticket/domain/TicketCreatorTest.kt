package com.vauthenticator.identity.ticket.domain

import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.EMAIL
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class TicketCreatorTest {
    private val now = Instant.parse("2026-12-30T10:00:00.750Z")
    private val ticketRepository = mockk<TicketRepository> { every { store(any()) } just runs }

    private val uut = TicketCreator(
        { "A_TICKET_ID" },
        Clock.fixed(now, ZoneOffset.UTC),
        ticketRepository,
        TicketLifetimes(resetPassword = Duration.ofMinutes(15), emailVerification = Duration.ofHours(24))
    )

    private fun ticketExpiringIn(lifetime: Duration, purpose: TicketPurpose) = Ticket(
        TicketId("A_TICKET_ID"),
        EMAIL,
        A_CLIENT_APP_ID,
        Instant.parse("2026-12-30T10:00:00Z").plus(lifetime),
        purpose
    )

    @Test
    fun `a reset password ticket lives for the reset password ttl`() {
        val id = uut.createTicketFor(EMAIL, A_CLIENT_APP_ID, TicketPurpose.RESET_PASSWORD)

        assertEquals(TicketId("A_TICKET_ID"), id)
        verify { ticketRepository.store(ticketExpiringIn(Duration.ofMinutes(15), TicketPurpose.RESET_PASSWORD)) }
    }

    @Test
    fun `an email verification ticket lives for the email verification ttl`() {
        uut.createTicketFor(EMAIL, A_CLIENT_APP_ID, TicketPurpose.EMAIL_VERIFICATION)

        verify { ticketRepository.store(ticketExpiringIn(Duration.ofHours(24), TicketPurpose.EMAIL_VERIFICATION)) }
    }

    @Test
    fun `a ticket does not show its id`() {
        val ticket = ticketExpiringIn(Duration.ofHours(1), TicketPurpose.RESET_PASSWORD)

        assertFalse(ticket.toString().contains("A_TICKET_ID"))
        assertFalse(ticket.id.toString().contains("A_TICKET_ID"))
    }
}
