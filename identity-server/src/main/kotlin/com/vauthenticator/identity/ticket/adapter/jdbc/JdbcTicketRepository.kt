package com.vauthenticator.identity.ticket.adapter.jdbc

import com.vauthenticator.identity.ticket.domain.Ticket
import com.vauthenticator.identity.ticket.domain.TicketId
import com.vauthenticator.identity.ticket.domain.TicketPurpose
import com.vauthenticator.identity.ticket.domain.TicketRepository
import org.springframework.jdbc.core.simple.JdbcClient
import java.sql.ResultSet
import java.time.Clock
import java.time.Instant

// an expired ticket is not there, even before anything deletes it
private const val MATCHING = "ticket = :ticket AND purpose = :purpose AND ttl >= :now"
private const val COLUMNS = "ticket, ttl, user_name, client_application_id, purpose"

private const val INSERT_QUERY =
    "INSERT INTO TICKET ($COLUMNS) VALUES (:ticket, :ttl, :userName, :clientAppId, :purpose)"
private const val FIND_QUERY = "SELECT $COLUMNS FROM TICKET WHERE $MATCHING"

// one statement: of two that delete the same row, the second waits and then finds nothing
private const val REDEEM_QUERY = "DELETE FROM TICKET WHERE $MATCHING RETURNING $COLUMNS"

// expired as MATCHING has it
private const val DELETE_EXPIRED_QUERY = "DELETE FROM TICKET WHERE ttl < :now"

class JdbcTicketRepository(private val jdbcClient: JdbcClient, private val clock: Clock) : TicketRepository {

    override fun store(ticket: Ticket) {
        jdbcClient.sql(INSERT_QUERY)
            .param("ticket", ticket.id.content)
            .param("ttl", ticket.expiresAt.epochSecond)
            .param("userName", ticket.userName)
            .param("clientAppId", ticket.clientAppId)
            .param("purpose", ticket.purpose.name)
            .update()
    }

    override fun find(id: TicketId, purpose: TicketPurpose): Ticket? = ticketFor(FIND_QUERY, id, purpose)

    override fun redeem(id: TicketId, purpose: TicketPurpose): Ticket? = ticketFor(REDEEM_QUERY, id, purpose)

    override fun deleteExpired() {
        jdbcClient.sql(DELETE_EXPIRED_QUERY)
            .param("now", clock.instant().epochSecond)
            .update()
    }

    private fun ticketFor(query: String, id: TicketId, purpose: TicketPurpose): Ticket? =
        jdbcClient.sql(query)
            .param("ticket", id.content)
            .param("purpose", purpose.name)
            .param("now", clock.instant().epochSecond)
            .query { rs, _ -> ticketFrom(rs) }
            .list()
            .firstOrNull()

    private fun ticketFrom(rs: ResultSet) = Ticket(
        id = TicketId(rs.getString("ticket")),
        userName = rs.getString("user_name"),
        clientAppId = rs.getString("client_application_id"),
        expiresAt = Instant.ofEpochSecond(rs.getLong("ttl")),
        purpose = TicketPurpose.valueOf(rs.getString("purpose"))
    )
}
