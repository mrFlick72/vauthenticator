package com.vauthenticator.identity.management

import com.vauthenticator.identity.ticket.domain.TicketRepository
import org.springframework.boot.actuate.endpoint.annotation.Endpoint
import org.springframework.boot.actuate.endpoint.annotation.WriteOperation
import org.springframework.http.ResponseEntity

/**
 * Removes the expired Tickets, which can no longer be redeemed anyway (`auth-server/docs/adr/0014`). The path is the
 * authorization server's, for operators only, on the management port.
 */
@Endpoint(id = "database-clean-up")
class TicketCleanUpEndPoint(private val ticketRepository: TicketRepository) {

    @WriteOperation
    fun cleanUp(): ResponseEntity<Unit> {
        ticketRepository.deleteExpired()
        return ResponseEntity.noContent().build()
    }
}
