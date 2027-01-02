package com.vauthenticator.server.mfa.domain

import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import java.time.Instant

/** A Challenge Issued, published as `MfaChallengeIssued`. */
class MfaChallengeIssuedEvent(
    userName: Email,
    clientAppId: ClientAppId,
    timeStamp: Instant,
    challenge: IssuedMfaChallenge
) : VAuthenticatorEvent(userName.content, clientAppId.content, timeStamp, challenge)
