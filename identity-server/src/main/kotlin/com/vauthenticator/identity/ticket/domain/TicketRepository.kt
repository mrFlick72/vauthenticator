package com.vauthenticator.identity.ticket.domain

/** A ticket is found only for its own purpose, and not once it has expired (`auth-server/docs/adr/0014`). */
interface TicketRepository {
    fun store(ticket: Ticket)

    /** Does not consume the ticket. */
    fun find(id: TicketId, purpose: TicketPurpose): Ticket?

    /** Consumes the ticket: of several callers, only one gets it. */
    fun redeem(id: TicketId, purpose: TicketPurpose): Ticket?

    /** Removes the tickets that can no longer be redeemed. */
    fun deleteExpired()
}
