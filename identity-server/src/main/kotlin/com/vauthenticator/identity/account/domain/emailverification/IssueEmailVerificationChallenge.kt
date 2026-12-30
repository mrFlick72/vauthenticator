package com.vauthenticator.identity.account.domain.emailverification

import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.identity.account.domain.AccountNotFoundException
import com.vauthenticator.identity.account.domain.profile
import com.vauthenticator.identity.ticket.domain.TicketPurpose
import org.slf4j.LoggerFactory
import com.vauthenticator.identity.ticket.domain.TicketCreator
import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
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

    fun execute(email: String) {
        val account = accountRepository.accountFor(email)
            ?: run {
                logger.warn("account not found")
                throw AccountNotFoundException("account not found")
            }
        if (account.emailVerified) {
            return
        }

        val ticket = ticketCreator.createTicketFor(account.email, "", TicketPurpose.EMAIL_VERIFICATION)
        val now = clock.instant()
        eventsDispatcher.dispatch(
            EmailVerificationChallengeIssuedEvent(
                account.email,
                "",
                now,
                EmailVerificationChallenge(
                    account = account.profile(),
                    verificationEMailLink = "$frontChannelBaseUrl/email-verify/${ticket.content}",
                    validUntil = now.plus(ticketTtl)
                )
            )
        )
    }
}
