package com.vauthenticator.server.account.domain.emailverification

import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import java.time.Instant

/** A Challenge Issued, published as `EmailVerificationChallengeIssued`. */
class EmailVerificationChallengeIssuedEvent(
    userName: Email,
    clientAppId: ClientAppId,
    timeStamp: Instant,
    challenge: EmailVerificationChallenge
) : VAuthenticatorEvent(userName.content, clientAppId.content, timeStamp, challenge)
