package com.vauthenticator.server.ticket.domain

import com.vauthenticator.platform.extensions.expirationTimeStampInSecondFromNow
import com.vauthenticator.server.support.AccountTestFixture
import com.vauthenticator.server.support.ClientAppFixture
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import com.vauthenticator.server.mfa.domain.MfaMethod.EMAIL_MFA_METHOD
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

private const val TICKET_ID = "A_TICKET_ID"

@ExtendWith(MockKExtension::class)
class TicketCreatorTest {
    private val ticketGenerator = { TICKET_ID }
    private val now = Instant.now()
    private val clock: Clock = Clock.fixed(now, ZoneId.systemDefault())

    @MockK
    private lateinit var ticketRepository: TicketRepository

    private val ttl = Duration.ofMinutes(5)
    private val clientAppId = ClientAppFixture.aClientAppId()
    private val account = AccountTestFixture.anAccountHolder()
    private val mfaEnrollmentContext = TicketContext.mfaContextFor(EMAIL_MFA_METHOD, account.email, "A_DEVICE_ID")

    @Test
    fun `happy path`() {
        val uut = TicketCreator(ticketGenerator, clock, ticketRepository, ttl)
        every { ticketRepository.store(ticketExpiringIn(Duration.ofMinutes(5), mfaEnrollmentContext)) } just runs

        val createTicketFor = uut.createTicketFor(account.email, clientAppId, mfaEnrollmentContext)

        Assertions.assertEquals(TICKET_ID, createTicketFor.content)
    }

    private fun ticketExpiringIn(ttl: Duration, context: TicketContext) = Ticket(
        TicketId(TICKET_ID),
        account.email,
        clientAppId.content,
        ttl.expirationTimeStampInSecondFromNow(clock),
        context
    )
}
