package com.vauthenticator.server.account.domain.emailverification

import com.vauthenticator.server.account.domain.AccountAdministration
import com.vauthenticator.server.account.domain.Account
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.ticket.domain.InvalidTicketException
import com.vauthenticator.server.ticket.domain.TicketId
import com.vauthenticator.server.ticket.domain.TicketRepository

class VerifyEMailChallenge(
    private val ticketRepository: TicketRepository,
    private val accountRepository: AccountRepository,
    private val accountAdministration: AccountAdministration
) {

    fun verifyMail(ticket: String) {
        val storedTicket = ticketRepository.loadFor(TicketId(ticket))
            // a ticket of another flow is left in place
            ?.takeIf { it.context.isForEmailVerification() }
            ?: throw InvalidTicketException("The ticket $ticket is not a valid ticket")
        ticketRepository.delete(storedTicket.ticketId)
        enableAccountFrom(storedTicket.userName)
    }

    private fun enableAccountFrom(email: String): Account =
        accountRepository.accountFor(email)
            ?.let { account ->
                val enabledAccount = makeAnAccountEnableForm(account)
                accountAdministration.checkSave(account, enabledAccount)
                accountRepository.save(enabledAccount)
                enabledAccount
            } ?: throw InvalidTicketException("The ticket associated with the username $email is not a valid ticket")


    private fun makeAnAccountEnableForm(account: Account) =
        account.unlock().copy(enabled = true, emailVerified = true)

}
