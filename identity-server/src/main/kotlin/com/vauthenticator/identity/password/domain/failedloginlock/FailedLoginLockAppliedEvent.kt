package com.vauthenticator.identity.password.domain.failedloginlock

import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Instant

data class FailedLoginLockApplied(val lockedUntil: Instant)

class FailedLoginLockAppliedEvent(
    userName: String,
    clientAppId: String,
    timeStamp: Instant,
    applied: FailedLoginLockApplied
) : VAuthenticatorEvent(userName, clientAppId, timeStamp, applied)
