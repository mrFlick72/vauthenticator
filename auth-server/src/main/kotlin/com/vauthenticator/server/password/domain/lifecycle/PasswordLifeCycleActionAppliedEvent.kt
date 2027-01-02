package com.vauthenticator.server.password.domain.lifecycle

import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.account.domain.Email
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import java.time.Instant

class PasswordLifeCycleActionAppliedEvent(
    userName: Email,
    clientAppId: ClientAppId,
    timeStamp: Instant,
    action: PasswordLifeCycleAction
) : VAuthenticatorEvent(userName.content, clientAppId.content, timeStamp, action)
