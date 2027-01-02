package com.vauthenticator.server.password.domain.resetpassword

import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import java.time.Instant

/** A Challenge Issued, published as `ResetPasswordChallengeIssued`. */
class ResetPasswordChallengeIssuedEvent(
    userName: Email,
    clientAppId: ClientAppId,
    timeStamp: Instant,
    challenge: ResetPasswordChallenge
) : VAuthenticatorEvent(userName.content, clientAppId.content, timeStamp, challenge)
