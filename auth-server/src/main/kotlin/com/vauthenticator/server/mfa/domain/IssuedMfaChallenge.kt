package com.vauthenticator.server.mfa.domain

import com.vauthenticator.platform.events.SensitivePayload
import com.vauthenticator.server.account.domain.AccountProfile
import java.time.Instant

/**
 * A Challenge Issued: the account holder proves the second factor with [mfaCode], valid until [validUntil], for one
 * [mfaMethod] on one [mfaChannel] (the email address or phone number the code is meant for). The code is the secret
 * part of the event; how it reaches the channel is up to the servers that react to it.
 */
data class IssuedMfaChallenge(
    val account: AccountProfile,
    val mfaMethod: MfaMethod,
    val mfaChannel: String,
    val mfaCode: String,
    val validUntil: Instant
) : SensitivePayload
