package com.vauthenticator.identity.password.domain.resetpassword

import com.vauthenticator.identity.account.domain.AccountAdministration
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.identity.password.domain.Password
import com.vauthenticator.identity.password.domain.PasswordHasher
import com.vauthenticator.identity.password.domain.PasswordHistoryRepository
import com.vauthenticator.identity.password.domain.PasswordPolicy
import com.vauthenticator.identity.ticket.domain.InvalidTicketException
import com.vauthenticator.identity.ticket.domain.TicketId
import com.vauthenticator.identity.ticket.domain.TicketPurpose
import com.vauthenticator.identity.ticket.domain.TicketRepository
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Clock

/** The new password set with the ticket of a reset-password link: the ticket is the authorization. */
class ResetPassword(
    private val ticketRepository: TicketRepository,
    private val passwordPolicy: PasswordPolicy,
    private val passwordHasher: PasswordHasher,
    private val accountRepository: AccountRepository,
    private val accountAdministration: AccountAdministration,
    private val accountPasswords: AccountPasswords,
    private val passwordHistoryRepository: PasswordHistoryRepository,
    private val eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
    private val clock: Clock
) {
    fun execute(ticket: String, newPassword: String) {
        val id = TicketId(ticket)
        val found = ticketRepository.find(id, TicketPurpose.RESET_PASSWORD) ?: throw invalidTicket()
        // both before redeeming: a refused password leaves the link usable
        passwordPolicy.accept(found.userName, newPassword)
        val hash = passwordHasher.hash(newPassword)

        val redeemed = ticketRepository.redeem(id, TicketPurpose.RESET_PASSWORD) ?: throw invalidTicket()
        // as on the authorization server, a ticket of no account succeeds and changes nothing
        val account = accountRepository.accountFor(redeemed.userName) ?: return
        accountAdministration.checkSave(account, account)
        accountPasswords.change(account.username, hash)
        passwordHistoryRepository.store(account.username, Password(hash))
        eventsDispatcher.dispatch(ResetPasswordEvent(account.username, "", clock.instant()))
    }

    private fun invalidTicket() = InvalidTicketException("the ticket is not valid: unknown, used or expired")
}
