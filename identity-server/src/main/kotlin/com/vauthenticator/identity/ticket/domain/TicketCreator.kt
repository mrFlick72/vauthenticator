package com.vauthenticator.identity.ticket.domain

import java.time.Clock
import java.time.Duration
import java.time.temporal.ChronoUnit

data class TicketLifetimes(val resetPassword: Duration, val emailVerification: Duration)

class TicketCreator(
    private val ticketGenerator: () -> String,
    private val clock: Clock,
    private val ticketRepository: TicketRepository,
    private val lifetimes: TicketLifetimes
) {
    fun createTicketFor(userName: String, clientAppId: String, purpose: TicketPurpose): TicketId {
        val id = TicketId(ticketGenerator.invoke())
        // whole seconds, as the repository keeps it
        val expiresAt = clock.instant().truncatedTo(ChronoUnit.SECONDS).plus(lifetimeOf(purpose))
        ticketRepository.store(Ticket(id, userName, clientAppId, expiresAt, purpose))
        return id
    }

    private fun lifetimeOf(purpose: TicketPurpose) = when (purpose) {
        TicketPurpose.RESET_PASSWORD -> lifetimes.resetPassword
        TicketPurpose.EMAIL_VERIFICATION -> lifetimes.emailVerification
    }
}
