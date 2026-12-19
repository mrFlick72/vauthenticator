package com.vauthenticator.server.password.domain.resetpassword

import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.account.domain.profile
import com.vauthenticator.server.events.ResetPasswordChallengeIssuedEvent
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.ticket.domain.TicketContext
import com.vauthenticator.server.ticket.domain.TicketCreator
import java.time.Clock
import java.time.Duration

/**
 * Issues a reset-password challenge, with an event; nothing happens for an unknown email, so the caller cannot learn
 * which accounts exist. The link works as long as its Ticket, [ticketTtl].
 */
class SendResetPasswordMailChallenge(
    private val accountRepository: AccountRepository,
    private val ticketFactory: TicketCreator,
    private val eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
    private val frontChannelBaseUrl: String,
    private val clock: Clock,
    private val ticketTtl: Duration
) {

    fun sendResetPasswordMailFor(email: String) {
        accountRepository.accountFor(username = email)?.let {
            val ticket = ticketFactory.createTicketFor(it, ClientAppId.empty(), TicketContext.resetPasswordContext())
            val now = clock.instant()
            eventsDispatcher.dispatch(
                ResetPasswordChallengeIssuedEvent(
                    Email(it.email),
                    ClientAppId.empty(),
                    now,
                    ResetPasswordChallenge(
                        account = it.profile(),
                        resetPasswordLink = "$frontChannelBaseUrl/reset-password/${ticket.content}",
                        validUntil = now.plus(ticketTtl)
                    )
                )
            )
        }
    }

}
