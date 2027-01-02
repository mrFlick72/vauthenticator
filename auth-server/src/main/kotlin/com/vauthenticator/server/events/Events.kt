package com.vauthenticator.server.events

import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.login.failedloginlock.FailedLoginLockApplied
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

class FailedLoginLockAppliedEvent(
    userName: Email,
    clientAppId: ClientAppId,
    timeStamp: Instant,
    applied: FailedLoginLockApplied
) : VAuthenticatorEvent(userName.content, clientAppId.content, timeStamp, applied)
