package com.vauthenticator.server.login.failedloginlock

import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import java.time.Instant

class FailedLoginLockAppliedEvent(
    userName: Email,
    clientAppId: ClientAppId,
    timeStamp: Instant,
    applied: FailedLoginLockApplied
) : VAuthenticatorEvent(userName.content, clientAppId.content, timeStamp, applied)
