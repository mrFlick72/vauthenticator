package com.vauthenticator.server.ticket

import com.vauthenticator.server.ticket.adapter.jdbc.JdbcTicketRepository
import com.vauthenticator.server.ticket.domain.TicketCreator
import com.vauthenticator.server.ticket.domain.TicketRepository
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import tools.jackson.databind.ObjectMapper
import java.time.Clock
import java.time.Duration
import java.util.*

@Configuration(proxyBeanMethods = false)
class TicketConfig {

    @Bean("ticketRepository")
    fun jdbCTicketRepository(
        jdbcClient: JdbcClient,
        objectMapper: ObjectMapper,
        clock: Clock
    ) = JdbcTicketRepository(jdbcClient, objectMapper, clock)


    @Bean
    fun verificationTicketFactory(
        clock: Clock,
        ticketRepository: TicketRepository,
        @Value("\${ticket.ttl.mfa-enrollment:5m}") mfaEnrollmentTtl: Duration
    ) =
        TicketCreator(
            { UUID.randomUUID().toString() },
            clock,
            ticketRepository,
            mfaEnrollmentTtl
        )


}