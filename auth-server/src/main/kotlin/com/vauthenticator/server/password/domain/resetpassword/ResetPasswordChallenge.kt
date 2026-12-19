package com.vauthenticator.server.password.domain.resetpassword

import com.vauthenticator.platform.events.SensitivePayload
import com.vauthenticator.server.account.domain.AccountProfile
import java.time.Instant

/**
 * A Challenge Issued: the account holder sets a new password by following [resetPasswordLink], which carries a
 * reset-password Ticket and works until [validUntil]. The link is the secret part of the event.
 */
data class ResetPasswordChallenge(
    val account: AccountProfile,
    val resetPasswordLink: String,
    val validUntil: Instant
) : SensitivePayload
