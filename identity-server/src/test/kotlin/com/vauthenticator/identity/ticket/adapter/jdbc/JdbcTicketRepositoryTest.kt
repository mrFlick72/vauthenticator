package com.vauthenticator.identity.ticket.adapter.jdbc

import com.vauthenticator.identity.support.A_CLIENT_APP_ID
import com.vauthenticator.identity.support.EMAIL
import com.vauthenticator.identity.support.JdbcUtils.jdbcClient
import com.vauthenticator.identity.support.JdbcUtils.resetDb
import com.vauthenticator.identity.ticket.domain.Ticket
import com.vauthenticator.identity.ticket.domain.TicketId
import com.vauthenticator.identity.ticket.domain.TicketPurpose.EMAIL_VERIFICATION
import com.vauthenticator.identity.ticket.domain.TicketPurpose.RESET_PASSWORD
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private val NOW: Instant = Instant.ofEpochSecond(150)

class JdbcTicketRepositoryTest {

    private val uut = JdbcTicketRepository(jdbcClient, Clock.fixed(NOW.plusMillis(900), ZoneOffset.UTC))

    private val id = TicketId("A_TICKET")
    private val ticket = Ticket(id, EMAIL, A_CLIENT_APP_ID, Instant.ofEpochSecond(200), RESET_PASSWORD)

    @BeforeEach
    fun setUp() = resetDb()

    private fun stored() = jdbcClient.sql("SELECT count(*) FROM TICKET").query(Int::class.java).single()

    @Test
    fun `a stored ticket keeps its expiry in epoch seconds`() {
        uut.store(ticket)

        val ttl = jdbcClient.sql("SELECT ttl FROM TICKET WHERE ticket = 'A_TICKET'").query(Long::class.java).single()
        assertEquals(200L, ttl)
    }

    @Test
    fun `a ticket is found without being consumed`() {
        uut.store(ticket)

        assertEquals(ticket, uut.find(id, RESET_PASSWORD))
        assertEquals(ticket, uut.find(id, RESET_PASSWORD))
    }

    @Test
    fun `a ticket is redeemed once`() {
        uut.store(ticket)

        assertEquals(ticket, uut.redeem(id, RESET_PASSWORD))
        assertNull(uut.redeem(id, RESET_PASSWORD))
        assertNull(uut.find(id, RESET_PASSWORD))
    }

    @Test
    fun `a ticket of another purpose is neither found nor redeemed`() {
        uut.store(ticket)

        assertNull(uut.find(id, EMAIL_VERIFICATION))
        assertNull(uut.redeem(id, EMAIL_VERIFICATION))
        assertEquals(1, stored())
    }

    @Test
    fun `an expired ticket is neither found nor redeemed`() {
        uut.store(ticket.copy(expiresAt = NOW.minusSeconds(1)))

        assertNull(uut.find(id, RESET_PASSWORD))
        assertNull(uut.redeem(id, RESET_PASSWORD))
    }

    @Test
    fun `a ticket that expires this very second is still valid`() {
        val expiringNow = ticket.copy(expiresAt = NOW)
        uut.store(expiringNow)

        assertEquals(expiringNow, uut.find(id, RESET_PASSWORD))
        assertEquals(expiringNow, uut.redeem(id, RESET_PASSWORD))
    }

    @Test
    fun `a missing ticket is not found`() {
        assertNull(uut.find(id, RESET_PASSWORD))
        assertNull(uut.redeem(id, RESET_PASSWORD))
    }

    @Test
    fun `the expired tickets are deleted, and one that expires this very second stays`() {
        uut.store(ticket.copy(id = TicketId("AN_EXPIRED_TICKET"), expiresAt = NOW.minusSeconds(1)))
        uut.store(ticket.copy(expiresAt = NOW))

        uut.deleteExpired()

        assertEquals(1, stored())
        assertEquals(id, uut.find(id, RESET_PASSWORD)?.id)
    }
}
