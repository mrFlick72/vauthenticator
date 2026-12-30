package com.vauthenticator.identity.password.domain.lifecycle

import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Instant

class PasswordLifeCycleActionAppliedEvent(
    userName: String,
    clientAppId: String,
    timeStamp: Instant,
    action: PasswordLifeCycleAction
) : VAuthenticatorEvent(userName, clientAppId, timeStamp, action)
