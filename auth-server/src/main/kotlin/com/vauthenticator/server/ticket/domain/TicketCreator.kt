package com.vauthenticator.server.ticket.domain

import com.vauthenticator.platform.extensions.expirationTimeStampInSecondFromNow
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import java.time.Clock
import java.time.Duration


class TicketCreator(
    private val ticketGenerator: () -> String,
    private val clock: Clock,
    private val ticketRepository: TicketRepository,
    private val ttl: Duration
) {
    fun createTicketFor(
        userName: String,
        clientAppId: ClientAppId,
        ticketContext: TicketContext
    ): TicketId {
        val ticketId = TicketId(ticketGenerator.invoke())
        val ticket = Ticket(
            ticketId,
            userName,
            clientAppId.content,
            ttl.expirationTimeStampInSecondFromNow(clock),
            ticketContext
        )
        ticketRepository.store(ticket)
        return ticketId
    }

}