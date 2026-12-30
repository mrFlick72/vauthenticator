package com.vauthenticator.identity.password.adapter

import com.vauthenticator.identity.password.domain.failedloginlock.FailedLoginLockRepository
import com.vauthenticator.platform.cache.CacheOperation
import java.time.Instant

/**
 * The Failed-Login Lock updates the account table directly, below the account cache, so the cached account is
 * evicted after each update (`auth-server/docs/adr/0012`).
 */
class AccountCacheEvictingFailedLoginLockRepository(
    private val delegate: FailedLoginLockRepository,
    private val accountCacheOperation: CacheOperation<String, String>
) : FailedLoginLockRepository {

    override fun lockUntilIfUnlocked(userName: String, lockedUntil: Instant): Boolean =
        try {
            delegate.lockUntilIfUnlocked(userName, lockedUntil)
        } finally {
            accountCacheOperation.evict(userName)
        }

    override fun releaseIfLockedUntil(userName: String, lockedUntil: Instant): Boolean =
        try {
            delegate.releaseIfLockedUntil(userName, lockedUntil)
        } finally {
            accountCacheOperation.evict(userName)
        }
}
