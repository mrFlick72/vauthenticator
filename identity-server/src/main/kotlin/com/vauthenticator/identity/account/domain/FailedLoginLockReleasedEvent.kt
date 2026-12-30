package com.vauthenticator.identity.account.domain

import com.vauthenticator.platform.events.VAuthenticatorEvent
import java.time.Instant

enum class FailedLoginLockReleaseReason { EXPIRED, ADMIN_UNLOCK }

data class FailedLoginLockRelease(val reason: FailedLoginLockReleaseReason, val lockedUntil: Instant)

class FailedLoginLockReleasedEvent(
    userName: String,
    clientAppId: String,
    timeStamp: Instant,
    release: FailedLoginLockRelease
) : VAuthenticatorEvent(userName, clientAppId, timeStamp, release)
