package com.vauthenticator.server.mfa.domain

import com.vauthenticator.server.account.domain.AccountNotFoundException
import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.mask.SensitiveDataMaskerResolver
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.server.ticket.domain.TicketContext
import com.vauthenticator.server.ticket.domain.TicketCreator
import com.vauthenticator.server.ticket.domain.TicketId
import com.vauthenticator.server.ticket.domain.TicketRepository
import org.slf4j.LoggerFactory

class MfaMethodsEnrollment(
    private val accountHolders: AccountHolders,
    private val ticketCreator: TicketCreator,
    private val ticketRepository: TicketRepository,
    private val issueMfaChallenge: IssueMfaChallenge,
    private val mfaAccountMethodsRepository: MfaAccountMethodsRepository,
    private val sensitiveDataMaskerResolver: SensitiveDataMaskerResolver,
    private val associateVerifiedEmail: AssociateVerifiedEmail
) {

    private val logger = LoggerFactory.getLogger(MfaMethodsEnrollment::class.java)

    fun getEnrollmentsFor(
        userName: String,
        associationFilter: MfaDeviceAssociationFilter = MfaDeviceAssociationFilter.ASSOCIATED,
        withMaskedSensibleInformation: Boolean = false
    ): List<MfaDevice> {
        accountHolders.find(userName)?.let(associateVerifiedEmail::execute)
        val defaultMfaDevice = mfaAccountMethodsRepository.getDefaultDevice(userName)
        return mfaAccountMethodsRepository.findAll(userName)
            .filter { associationFilter.accepts(it.associated) }
            .map {
                val sensitiveDataMasker = sensitiveDataMaskerResolver.getSensitiveDataMasker(it.mfaMethod)
                MfaDevice(
                    if (withMaskedSensibleInformation) sensitiveDataMasker.mask(it.userName) else it.userName,
                    it.mfaMethod,
                    if (withMaskedSensibleInformation) sensitiveDataMasker.mask(it.mfaChannel) else it.mfaChannel,
                    it.mfaDeviceId,
                    it.mfaDeviceId == defaultMfaDevice,
                    it.associated
                )
            }
    }


    fun enroll(
        userName: String,
        mfaMethod: MfaMethod,
        mfaChannel: String,
        clientAppId: ClientAppId,
        sendChallengeCode: Boolean = true
    ): TicketId {
        val account = accountFor(userName)
        associateVerifiedEmail.execute(account)
        val mfaAccountMethod = enrolledDeviceFor(userName, mfaMethod, mfaChannel)
        if (mfaAccountMethod.associated) {
            throw MfaAssociationFailureException(
                MfaAssociationFailureReason.ALREADY_ASSOCIATED,
                "Mfa enrollment refused: the mfa device of this channel is already associated"
            )
        }

        // the latest enrollment replaces the pending ones: each ticket allows only a few codes against the same device secret
        ticketRepository.deleteMfaEnrollmentTicketsFor(userName, mfaAccountMethod.mfaDeviceId)

        if (sendChallengeCode) {
            issueMfaChallenge.issueFor(mfaAccountMethod.userName, mfaAccountMethod.mfaDeviceId)
        }

        return ticketCreator.createTicketFor(
            account.email,
            clientAppId,
            TicketContext.mfaContextFor(
                mfaDeviceId = mfaAccountMethod.mfaDeviceId.content,
                mfaMethod = mfaMethod,
                mfaChannel = mfaChannel
            )
        )
    }

    private fun accountFor(userName: String) =
        accountHolders.find(userName) ?: run {
            logger.warn("account not found")
            throw AccountNotFoundException("account not found")
        }

    private fun enrolledDeviceFor(userName: String, mfaMethod: MfaMethod, mfaChannel: String) =
        mfaAccountMethodsRepository.findBy(userName, mfaMethod, mfaChannel)
            ?: mfaAccountMethodsRepository.save(userName, mfaMethod, mfaChannel, false)
}
