package com.vauthenticator.identity.account.domain.emailverification

import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.ticket.domain.InvalidTicketException
import com.vauthenticator.identity.ticket.domain.TicketId
import com.vauthenticator.identity.ticket.domain.TicketPurpose
import com.vauthenticator.identity.ticket.domain.TicketRepository

/** The account holder followed the link: the account is enabled and unlocked. */
class VerifyEMail(
    private val ticketRepository: TicketRepository,
    private val accountRepository: AccountRepository,
    private val accountAdministration: AccountAdministration
) {
    fun execute(ticket: String) {
        val redeemed = ticketRepository.redeem(TicketId(ticket), TicketPurpose.EMAIL_VERIFICATION)
            ?: throw InvalidTicketException("the ticket is not valid: unknown, used or expired")

        accountRepository.update(redeemed.userName) { stored ->
            val verified = stored.unlock().copy(enabled = true, emailVerified = true)
            accountAdministration.checkSave(stored, verified)
            verified
        } ?: throw InvalidTicketException("the ticket is not valid: it has no account")
    }
}
