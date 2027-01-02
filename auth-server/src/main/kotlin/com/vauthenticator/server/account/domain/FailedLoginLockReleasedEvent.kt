package com.vauthenticator.server.account.domain

import com.vauthenticator.platform.events.VAuthenticatorEvent
import com.vauthenticator.server.oauth2.clientapp.domain.ClientAppId
import java.time.Instant

enum class FailedLoginLockReleaseReason { EXPIRED, ADMIN_UNLOCK }

data class FailedLoginLockRelease(val reason: FailedLoginLockReleaseReason, val lockedUntil: Instant)

class FailedLoginLockReleasedEvent(
    userName: Email,
    clientAppId: ClientAppId,
    timeStamp: Instant,
    release: FailedLoginLockRelease
) : VAuthenticatorEvent(userName.content, clientAppId.content, timeStamp, release)
