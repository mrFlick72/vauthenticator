package com.vauthenticator.server.mfa.domain

import com.vauthenticator.platform.events.EventsDispatcher
import com.vauthenticator.platform.events.VAuthenticatorEvent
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
    private val codeTtl: Duration
) {

    fun issueFor(userName: String, mfaDeviceId: MfaDeviceId) {
        mfaAccountMethodsRepository.findBy(mfaDeviceId)?.let {
            issueFor(
                userName,
                it.mfaMethod,
                it.mfaChannel
            )
        }
    }


    fun issueFor(userName: String) {
        val defaultDevice = mfaAccountMethodsRepository.getDefaultDevice(userName) ?: return
        mfaAccountMethodsRepository.findBy(defaultDevice)?.let {
            issueFor(
                userName,
                it.mfaMethod,
                it.mfaChannel
            )
        }
    }

    private fun issueFor(userName: String, mfaMethod: MfaMethod, mfaChannel: String) {
        val account = accountHolders.find(userName) ?: throw AccountNotFoundException("account not found")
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
