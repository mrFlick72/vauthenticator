package com.vauthenticator.identity.password.domain.failedloginlock

import java.time.Instant

/**
 * Applies and lifts a Failed-Login Lock as conditional updates: applying it never overwrites an admin or lifecycle
 * lock, and of several logins after expiry only one releases it. Each method returns true only when this call changed
 * the account.
 */
interface FailedLoginLockRepository {
    fun lockUntilIfUnlocked(userName: String, lockedUntil: Instant): Boolean
    fun releaseIfLockedUntil(userName: String, lockedUntil: Instant): Boolean
}
