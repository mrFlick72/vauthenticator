package com.vauthenticator.server.mfa.domain

import com.vauthenticator.server.account.domain.AccountHolder

/**
 * Makes the verified email of an account one of its associated MFA Devices, once per account and email: a device the
 * account holder revoked does not come back. Whatever uses the devices of an account calls it first.
 */
class AssociateVerifiedEmail(
    private val emailAssociationRepository: EmailAssociationRepository,
    private val mfaAccountMethodsRepository: MfaAccountMethodsRepository
) {

    fun execute(account: AccountHolder) {
        if (!account.emailVerified) {
            return
        }
        // also for an email associated already: from now on revoking it is final
        emailAssociationRepository.once(account.username, account.email) {
            val emailDevice = associatedDeviceOf(account) ?: mfaAccountMethodsRepository.save(
                account.username, MfaMethod.EMAIL_MFA_METHOD, account.email, true
            )
            // an account with an associated device always has a default one: login challenges go to it
            if (mfaAccountMethodsRepository.getDefaultDevice(account.username) == null) {
                mfaAccountMethodsRepository.setAsDefault(account.username, emailDevice.mfaDeviceId)
            }
        }
    }

    private fun associatedDeviceOf(account: AccountHolder) =
        mfaAccountMethodsRepository.findAll(account.username)
            .find { it.associated && it.mfaChannel == account.email }
}
