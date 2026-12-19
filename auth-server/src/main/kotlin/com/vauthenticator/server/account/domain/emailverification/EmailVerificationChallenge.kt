package com.vauthenticator.server.account.domain.emailverification

import com.vauthenticator.platform.events.SensitivePayload
import com.vauthenticator.server.account.domain.AccountProfile
import java.time.Instant

/**
 * A Challenge Issued: the account holder proves their email by following [verificationEMailLink], which carries an
 * email-verification Ticket and works until [validUntil]. The link is the secret part of the event.
 */
data class EmailVerificationChallenge(
    val account: AccountProfile,
    val verificationEMailLink: String,
    val validUntil: Instant
) : SensitivePayload
