package com.vauthenticator.server.account.domain.emailverification

import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.support.AccountTestFixture
import com.vauthenticator.server.support.AdministrationFixture.accountAdministrationFor
import com.vauthenticator.server.support.AdministrationFixture.notAnAdministrator
import com.vauthenticator.server.support.TicketFixture
import com.vauthenticator.server.ticket.domain.InvalidTicketException
import com.vauthenticator.server.ticket.domain.Ticket
import com.vauthenticator.server.ticket.domain.TicketContext
import com.vauthenticator.server.ticket.domain.TicketId
import com.vauthenticator.server.ticket.domain.TicketRepository
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.junit5.MockKExtension
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val RAW_TICKET = "A_TICKET"

@ExtendWith(MockKExtension::class)
internal class VerifyEMailChallengeTest {

    @MockK
    lateinit var accountRepository: AccountRepository

    @MockK
    lateinit var ticketRepository: TicketRepository

    private val ticketId = TicketId(RAW_TICKET)
    private val account = AccountTestFixture.anAccount()
    private val verifiedAccount = account.copy(accountNonLocked = true, enabled = true, emailVerified = true)

    private lateinit var underTest: VerifyEMailChallenge

    @BeforeEach
    fun setup() {
        underTest = VerifyEMailChallenge(
            ticketRepository,
            accountRepository,
            accountAdministrationFor(notAnAdministrator)
        )
        every { ticketRepository.delete(ticketId) } just runs
        every { accountRepository.accountFor(account.email) } returns account
        every { accountRepository.save(any()) } just runs
    }

    @Test
    internal fun `a link verifies the email, unlocks and enables the account, and is used up`() {
        givenATicketWith(TicketContext.emailVerificationContext())

        underTest.verifyMail(RAW_TICKET)

        verify { accountRepository.save(verifiedAccount) }
        verify { ticketRepository.delete(ticketId) }
    }

    @Test
    internal fun `a link sent before the upgrade, whose ticket names an MFA device, verifies the email`() {
        givenATicketWith(
            TicketContext(
                mapOf(
                    "mfaDeviceId" to "AN_MFA_DEVICE_ID",
                    "mfaChannel" to account.email,
                    "mfaMethod" to "EMAIL_MFA_METHOD",
                    "selfAssociation" to "true",
                    "purpose" to "emailVerification"
                )
            )
        )

        underTest.verifyMail(RAW_TICKET)

        verify { accountRepository.save(verifiedAccount) }
        verify { ticketRepository.delete(ticketId) }
    }

    @Test
    internal fun `a ticket of another flow verifies nothing and is kept`() {
        listOf(
            TicketContext.resetPasswordContext(),
            TicketFixture.ticketContext(account.email),
            TicketContext.empty()
        ).forEach {
            givenATicketWith(it)
            assertThrows(InvalidTicketException::class.java) { underTest.verifyMail(RAW_TICKET) }
        }

        verify(exactly = 0) { accountRepository.save(any()) }
        verify(exactly = 0) { ticketRepository.delete(any()) }
    }

    @Test
    internal fun `when the account does not exist`() {
        givenATicketWith(TicketContext.emailVerificationContext())
        every { accountRepository.accountFor(account.email) } returns null

        assertThrows(InvalidTicketException::class.java) { underTest.verifyMail(RAW_TICKET) }
    }

    @Test
    internal fun `when the ticket does not exist`() {
        every { ticketRepository.loadFor(ticketId) } returns null

        assertThrows(InvalidTicketException::class.java) { underTest.verifyMail(RAW_TICKET) }
    }

    private fun givenATicketWith(context: TicketContext) {
        every { ticketRepository.loadFor(ticketId) } returns Ticket(ticketId, account.email, "", 200, context)
    }
}
