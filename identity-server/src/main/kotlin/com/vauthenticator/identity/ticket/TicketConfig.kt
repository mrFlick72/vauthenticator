package com.vauthenticator.identity.ticket

import com.vauthenticator.identity.ticket.adapter.jdbc.JdbcTicketRepository
import com.vauthenticator.identity.ticket.domain.TicketCreator
import com.vauthenticator.identity.ticket.domain.TicketLifetimes
import com.vauthenticator.identity.ticket.domain.TicketRepository
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.simple.JdbcClient
import java.time.Clock
import java.time.Duration
import java.util.*

@Configuration(proxyBeanMethods = false)
class TicketConfig {

    @Bean
    fun ticketRepository(jdbcClient: JdbcClient, clock: Clock): TicketRepository =
        JdbcTicketRepository(jdbcClient, clock)

    // the keys and defaults the authorization server had, so an installation copies its own values
    @Bean
    fun ticketCreator(
        clock: Clock,
        ticketRepository: TicketRepository,
        @Value("\${ticket.ttl.reset-password:15m}") resetPasswordTtl: Duration,
        @Value("\${ticket.ttl.email-verification:24h}") emailVerificationTtl: Duration
    ) = TicketCreator(
        { UUID.randomUUID().toString() },
        clock,
        ticketRepository,
        TicketLifetimes(resetPasswordTtl, emailVerificationTtl)
    )
}
