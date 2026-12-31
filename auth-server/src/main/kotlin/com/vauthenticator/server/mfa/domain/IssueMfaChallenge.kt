package com.vauthenticator.server.mfa.domain

import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.AccountHolder
import com.vauthenticator.server.account.domain.AccountHolders
import com.vauthenticator.server.account.domain.AccountNotFoundException
import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.account.domain.profile
import com.vauthenticator.server.events.MfaChallengeIssuedEvent
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import java.time.Clock
import java.time.Duration

/**
 * Issues an MFA challenge on a device: a new code, announced with an event that names the MFA Method and MFA Channel.
 * Whether it reaches the account holder by email or SMS is up to the servers that react to it. The code is valid for
 * [codeTtl].
 */
class IssueMfaChallenge(
    private val accountHolders: AccountHolders,
    private val otpMfa: OtpMfa,
    private val eventsDispatcher: EventsDispatcher<VAuthenticatorEvent>,
    private val mfaAccountMethodsRepository: MfaAccountMethodsRepository,
    private val clock: Clock,
    private val codeTtl: Duration,
    private val associateVerifiedEmail: AssociateVerifiedEmail
) {

    fun issueFor(userName: String, mfaDeviceId: MfaDeviceId) =
        issueFor(accountWithEmailAssociated(userName), mfaDeviceId)

    fun issueFor(userName: String) {
        val account = accountWithEmailAssociated(userName)
        val defaultDevice = mfaAccountMethodsRepository.getDefaultDevice(userName) ?: return
        issueFor(account, defaultDevice)
    }

    private fun accountWithEmailAssociated(userName: String): AccountHolder? =
        accountHolders.find(userName)?.also(associateVerifiedEmail::execute)

    private fun issueFor(account: AccountHolder?, mfaDeviceId: MfaDeviceId) {
        val device = mfaAccountMethodsRepository.findBy(mfaDeviceId) ?: return
        issueFor(
            account ?: throw AccountNotFoundException("account not found"),
            device.mfaMethod,
            device.mfaChannel
        )
    }

    private fun issueFor(account: AccountHolder, mfaMethod: MfaMethod, mfaChannel: String) {
        val mfaSecret = otpMfa.generateSecretKeyFor(account, mfaMethod, mfaChannel)
        val mfaCode = otpMfa.getTOTPCode(mfaSecret).content()

        val now = clock.instant()
        eventsDispatcher.dispatch(
            MfaChallengeIssuedEvent(
                Email(account.email),
                ClientAppId.empty(),
                now,
                IssuedMfaChallenge(account.profile(), mfaMethod, mfaChannel, mfaCode, now.plus(codeTtl))
            )
        )
    }
}
