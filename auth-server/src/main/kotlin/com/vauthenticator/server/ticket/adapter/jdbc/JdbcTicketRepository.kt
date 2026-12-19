package com.vauthenticator.server.ticket.adapter.jdbc
import com.vauthenticator.server.mfa.domain.MfaDeviceId
import com.vauthenticator.server.ticket.domain.Ticket
import com.vauthenticator.server.ticket.domain.TicketContext
import com.vauthenticator.server.ticket.domain.TicketId
import com.vauthenticator.server.ticket.domain.TicketRepository
import org.springframework.jdbc.core.simple.JdbcClient
import tools.jackson.databind.ObjectMapper
import java.time.Clock

class JdbcTicketRepository(
    private val jdbcClient: JdbcClient,
    private val objectMapper: ObjectMapper,
    private val clock: Clock
) : TicketRepository {

    override fun store(ticket: Ticket) {
        jdbcClient.sql(
            "INSERT INTO TICKET (ticket, ttl, user_name, client_application_id, context) VALUES (:ticket, :ttl, :userName, :clientAppId, :context)"
        )
            .param("ticket", ticket.ticketId.content)
            .param("ttl", ticket.ttl)
            .param("userName", ticket.userName)
            .param("clientAppId", ticket.clientAppId)
            .param("context", objectMapper.writeValueAsString(ticket.context.content))
            .update()
    }


    override fun loadFor(ticketId: TicketId): Ticket? =
        // an expired ticket is not redeemable even before the clean-up job deletes it
        jdbcClient.sql("SELECT * FROM TICKET WHERE ticket = :ticket AND ttl >= :now")
            .param("ticket", ticketId.content)
            .param("now", clock.instant().epochSecond)
            .query { rs, _ ->
                Ticket(
                    ticketId = TicketId(rs.getString("ticket")),
                    ttl = rs.getLong("ttl"),
                    userName = rs.getString("user_name"),
                    clientAppId = rs.getString("client_application_id"),
                    context = TicketContext(
                        objectMapper.readValue(
                            rs.getString("context"),
                            Map::class.java
                        ) as Map<String, String>
                    )

                )
            }
            .list()
            .firstOrNull()

    override fun delete(ticketId: TicketId) {
        jdbcClient.sql("DELETE FROM TICKET WHERE ticket=:ticket")
            .param("ticket", ticketId.content)
            .update()
    }

    override fun deleteMfaEnrollmentTicketsFor(userName: String, mfaDeviceId: MfaDeviceId) {
        jdbcClient.sql(
            "DELETE FROM TICKET WHERE user_name = :userName AND context::jsonb ->> :mfaDeviceIdKey = :mfaDeviceId AND context::jsonb ->> :purposeKey = :purpose"
        )
            .param("userName", userName)
            .param("mfaDeviceIdKey", Ticket.MFA_DEVICE_ID_CONTEXT_KEY)
            .param("mfaDeviceId", mfaDeviceId.content)
            .param("purposeKey", Ticket.PURPOSE_CONTEXT_KEY)
            .param("purpose", Ticket.MFA_ENROLLMENT_PURPOSE_CONTEXT_VALUE)
            .update()
    }

    override fun recordCodeAttempt(ticketId: TicketId): Int? =
        jdbcClient.sql("UPDATE TICKET SET code_attempts = code_attempts + 1 WHERE ticket = :ticket RETURNING code_attempts")
            .param("ticket", ticketId.content)
            .query { rs, _ -> rs.getInt("code_attempts") }
            .list()
            .firstOrNull()

}
