package com.vauthenticator.server.mfa.domain

import com.vauthenticator.server.account.domain.AccountHolder
import com.vauthenticator.server.account.domain.AccountHolders

interface MfaVerifier {
    fun verifyMfaChallengeToBeAssociatedFor(
        userName: String,
        mfaDeviceId: MfaDeviceId,
        challenge: MfaChallenge
    )

    fun verifyAssociatedMfaChallengeFor(
        userName: String,
        challenge: MfaChallenge
    )

    fun verifyAssociatedMfaChallengeFor(
        userName: String,
        mfaDeviceId: MfaDeviceId,
        challenge: MfaChallenge
    )
}

class OtpMfaVerifier(
    private val accountHolders: AccountHolders,
    private val otpMfa: OtpMfa,
    private val mfaAccountMethodsRepository: MfaAccountMethodsRepository,
    private val associateVerifiedEmail: AssociateVerifiedEmail
) : MfaVerifier {
    override fun verifyMfaChallengeToBeAssociatedFor(
        userName: String,
        mfaDeviceId: MfaDeviceId,
        challenge: MfaChallenge
    ) {
        val mfaAccountMethod = accountDeviceFor(userName, mfaDeviceId)
        if (mfaAccountMethod.associated) {
            throw AssociatedMfaVerificationException("Mfa Challenge verification failed: this mfa method is already associated")
        }
        verify(accountFor(userName), mfaAccountMethod, challenge)
    }

    override fun verifyAssociatedMfaChallengeFor(userName: String, challenge: MfaChallenge) {
        val account = accountWithEmailAssociated(userName)
        val defaultDevice = mfaAccountMethodsRepository.getDefaultDevice(userName)
            ?: throw MfaDeviceNotFoundException("Mfa Challenge verification failed: no default mfa device")
        verifyAssociated(userName, account, defaultDevice, challenge)
    }

    override fun verifyAssociatedMfaChallengeFor(userName: String, mfaDeviceId: MfaDeviceId, challenge: MfaChallenge) =
        verifyAssociated(userName, accountWithEmailAssociated(userName), mfaDeviceId, challenge)

    private fun verifyAssociated(
        userName: String,
        account: AccountHolder,
        mfaDeviceId: MfaDeviceId,
        challenge: MfaChallenge
    ) {
        val mfaAccountMethod = accountDeviceFor(userName, mfaDeviceId)
        if (!mfaAccountMethod.associated) {
            throw UnAssociatedMfaVerificationException("Mfa Challenge verification failed: this mfa method has to be associated")
        }
        verify(account, mfaAccountMethod, challenge)
    }

    private fun accountWithEmailAssociated(userName: String): AccountHolder =
        accountFor(userName).also(associateVerifiedEmail::execute)

    private fun accountFor(userName: String): AccountHolder =
        accountHolders.find(userName)
            ?: throw MfaException("Mfa Challenge verification failed: account not found")

    private fun accountDeviceFor(userName: String, mfaDeviceId: MfaDeviceId): MfaAccountMethod =
        mfaAccountMethodsRepository.findBy(mfaDeviceId)
            ?.takeIf { it.userName == userName }
            ?: throw MfaDeviceNotFoundException("Mfa Challenge verification failed: mfa device not found")

    private fun verify(account: AccountHolder, mfaAccountMethod: MfaAccountMethod, challenge: MfaChallenge) =
        otpMfa.verify(account, mfaAccountMethod.mfaMethod, mfaAccountMethod.mfaChannel, challenge)

}
