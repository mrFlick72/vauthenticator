package com.vauthenticator.server.events

import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.mfa.domain.IssuedMfaChallenge
import com.vauthenticator.server.mfa.domain.MfaDeviceRevoked
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import com.vauthenticator.platform.events.VAuthenticatorEvent
import org.springframework.security.authentication.event.AbstractAuthenticationEvent
import java.time.Instant

class VAuthenticatorAuthEvent(
    userName: Email,
    clientAppId: ClientAppId,
    timeStamp: Instant,
    payload: AbstractAuthenticationEvent
) : VAuthenticatorEvent(userName.content, clientAppId.content, timeStamp, payload)

/** A Challenge Issued, published as `MfaChallengeIssued`. */
class MfaChallengeIssuedEvent(
    userName: Email,
    clientAppId: ClientAppId,
    timeStamp: Instant,
    challenge: IssuedMfaChallenge
) : VAuthenticatorEvent(userName.content, clientAppId.content, timeStamp, challenge)

class MfaDeviceRevokedEvent(
    userName: Email,
    clientAppId: ClientAppId,
    timeStamp: Instant,
    mfaDeviceRevoked: MfaDeviceRevoked
) : VAuthenticatorEvent(userName.content, clientAppId.content, timeStamp, mfaDeviceRevoked)
