package com.vauthenticator.identity.account.domain.emailverification

import com.vauthenticator.identity.account.domain.AccountProfile
import com.vauthenticator.platform.events.SensitivePayload
import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Instant

/**
 * A Challenge Issued: the account holder proves their email by following [verificationEMailLink], which carries an
 * email-verification Ticket and works until [validUntil]. The link is the secret part of the event.
 */
data class EmailVerificationChallenge(
    val account: AccountProfile,
    val verificationEMailLink: String,
    val validUntil: Instant
) : SensitivePayload {
    override fun toString(): String = "EmailVerificationChallenge(*****)"
}

class EmailVerificationChallengeIssuedEvent(
    userName: String,
    clientAppId: String,
    timeStamp: Instant,
    challenge: EmailVerificationChallenge
) : VAuthenticatorEvent(userName, clientAppId, timeStamp, challenge)
