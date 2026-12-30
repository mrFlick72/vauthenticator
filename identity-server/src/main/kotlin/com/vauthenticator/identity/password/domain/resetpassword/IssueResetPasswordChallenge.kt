package com.vauthenticator.identity.password.domain.resetpassword

import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.profile
import com.vauthenticator.identity.ticket.domain.TicketPurpose
import com.vauthenticator.identity.ticket.domain.TicketCreator
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Clock
import java.time.Duration

/**
 * Issues a reset-password challenge, with an event; nothing happens for an unknown email, so the caller cannot learn
 * which accounts exist. The link works as long as its Ticket, [ticketTtl].
 */
class IssueResetPasswordChallenge(
    private val accountRepository: AccountRepository,
    private val ticketCreator: TicketCreator,
    private val eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
    private val frontChannelBaseUrl: String,
    private val clock: Clock,
    private val ticketTtl: Duration
) {
    fun execute(email: String) {
        val account = accountRepository.accountFor(email) ?: return
        val ticket = ticketCreator.createTicketFor(account.email, "", TicketPurpose.RESET_PASSWORD)
        val now = clock.instant()
        eventsDispatcher.dispatch(
            ResetPasswordChallengeIssuedEvent(
                account.email,
                "",
                now,
                ResetPasswordChallenge(
                    account = account.profile(),
                    resetPasswordLink = "$frontChannelBaseUrl/reset-password/${ticket.content}",
                    validUntil = now.plus(ticketTtl)
                )
            )
        )
    }
}
