package com.vauthenticator.server.account.domain.emailverification

import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.AccountNotFoundException
import com.vauthenticator.server.account.domain.AccountRepository
import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.account.domain.profile
import com.vauthenticator.server.events.EmailVerificationChallengeIssuedEvent
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.ticket.domain.TicketContext
import com.vauthenticator.server.ticket.domain.TicketCreator
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration

/**
 * Issues an email-verification challenge for an account whose email is not verified yet. It only says so, with an
 * event: how the account holder hears of it is up to the servers that react to it. The link works as long as its
 * Ticket, [ticketTtl].
 */
class IssueEmailVerificationChallenge(
    private val accountRepository: AccountRepository,
    private val ticketCreator: TicketCreator,
    private val eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
    private val frontChannelBaseUrl: String,
    private val clock: Clock,
    private val ticketTtl: Duration
) {

    private val logger = LoggerFactory.getLogger(IssueEmailVerificationChallenge::class.java)

    fun issueFor(email: String) {
        val account = accountRepository.accountFor(email)
            ?: run {
                logger.warn("account not found")
                throw AccountNotFoundException("account not found")
            }
        if (account.emailVerified) {
            return
        }

        val verificationTicket = ticketCreator.createTicketFor(
            account.email, ClientAppId.empty(), TicketContext.emailVerificationContext()
        )
        val now = clock.instant()
        eventsDispatcher.dispatch(
            EmailVerificationChallengeIssuedEvent(
                Email(account.email),
                ClientAppId.empty(),
                now,
                EmailVerificationChallenge(
                    account = account.profile(),
                    verificationEMailLink = "$frontChannelBaseUrl/email-verify/${verificationTicket.content}",
                    validUntil = now.plus(ticketTtl)
                )
            )
        )
    }

}
