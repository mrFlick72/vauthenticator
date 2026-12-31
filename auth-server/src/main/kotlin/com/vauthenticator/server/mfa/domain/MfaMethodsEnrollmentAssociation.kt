package com.vauthenticator.server.mfa.domain

import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.mfa.domain.MfaAssociationFailureReason.*
import com.vauthenticator.server.ticket.domain.*

const val MAX_ASSOCIATION_CODE_ATTEMPTS = 5

class MfaMethodsEnrollmentAssociation(
    private val ticketRepository: TicketRepository,
    private val mfaAccountMethodsRepository: MfaAccountMethodsRepository,
    private val mfaVerifier: MfaVerifier,
    private val accountHolders: AccountHolders,
    private val associateVerifiedEmail: AssociateVerifiedEmail
) {

    fun associate(userName: String, ticketId: String, code: String) {
        val ticket = ticketRepository.loadFor(TicketId(ticketId))
            // a ticket of another account or flow is left in place: it is not this caller's to consume
            ?.takeIf { it.userName == userName && it.context.isForMfaEnrollment() }
            ?: throw MfaAssociationFailureException(INVALID_TICKET, "The ticket $ticketId is not a valid ticket, it seems to be expired")
        accountHolders.find(userName)?.let(associateVerifiedEmail::execute)

        val (mfaMethod, mfaChannel, mfaDeviceId) = try {
            Triple(ticket.context.mfaMethod(), ticket.context.mfaChannel(), ticket.context.mfaDeviceId())
        } catch (e: InvalidTicketException) {
            throw MfaAssociationFailureException(INVALID_TICKET, e.message.orEmpty())
        }
        val enrolledMfaAccountMethod = mfaAccountMethodsRepository.findBy(userName, mfaMethod, mfaChannel)
            ?.takeIf { it.mfaDeviceId == mfaDeviceId }
            ?: run {
                revoke(ticket)
                throw MfaAssociationFailureException(INVALID_TICKET, "The ticket $ticketId is not a valid ticket, its mfa device no longer exists")
            }
        if (enrolledMfaAccountMethod.associated) {
            revoke(ticket)
            throw MfaAssociationFailureException(ALREADY_ASSOCIATED, "The ticket $ticketId is not a valid ticket, it seems that the mfa associated is already associated")
        }
        verify(ticket, code)
        val mfaAccountMethod = mfaAccountMethodsRepository.save(userName, mfaMethod, mfaChannel, true)
        // an account with an associated device always has a default one: login challenges go to it
        if (mfaAccountMethodsRepository.getDefaultDevice(userName) == null) {
            mfaAccountMethodsRepository.setAsDefault(userName, mfaAccountMethod.mfaDeviceId)
        }
        revoke(ticket)
    }

    private fun verify(ticket: Ticket, code: String) {
        // counted before the check, so parallel requests cannot get more codes checked than the limit
        val codeAttempts = ticketRepository.recordCodeAttempt(ticket.ticketId)
            ?: throw MfaAssociationFailureException(INVALID_TICKET, "The ticket ${ticket.ticketId.content} is not a valid ticket, it was consumed meanwhile")
        if (codeAttempts > MAX_ASSOCIATION_CODE_ATTEMPTS) {
            revoke(ticket)
            throw tooManyCodesFailureFor(ticket)
        }
        try {
            mfaVerifier.verifyMfaChallengeToBeAssociatedFor(
                ticket.userName,
                ticket.context.mfaDeviceId(),
                MfaChallenge(code)
            )
        } catch (e: WrongMfaCodeException) {
            // the wrong code that reaches the limit consumes the ticket: WRONG_CODE promises a ticket that can be retried
            if (codeAttempts == MAX_ASSOCIATION_CODE_ATTEMPTS) {
                revoke(ticket)
                throw tooManyCodesFailureFor(ticket)
            }
            throw MfaAssociationFailureException(WRONG_CODE, e.message.orEmpty())
        } catch (e: MfaException) {
            // not about the code (e.g. the device key cannot be resolved): retrying cannot succeed
            revoke(ticket)
            throw MfaAssociationFailureException(INVALID_TICKET, e.message.orEmpty())
        } catch (e: MfaDeviceNotFoundException) {
            revoke(ticket)
            throw MfaAssociationFailureException(INVALID_TICKET, e.message.orEmpty())
        } catch (e: AssociatedMfaVerificationException) {
            throw MfaAssociationFailureException(ALREADY_ASSOCIATED, e.message.orEmpty())
        }
    }

    private fun tooManyCodesFailureFor(ticket: Ticket) =
        MfaAssociationFailureException(INVALID_TICKET, "The ticket ${ticket.ticketId.content} is not a valid ticket, too many wrong codes")

    private fun revoke(ticket: Ticket) =
        ticketRepository.delete(ticket.ticketId)
}
