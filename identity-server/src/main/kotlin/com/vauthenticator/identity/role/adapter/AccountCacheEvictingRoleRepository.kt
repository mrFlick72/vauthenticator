package com.vauthenticator.identity.role.adapter

import com.vauthenticator.platform.cache.CacheOperation
import com.vauthenticator.identity.role.domain.RoleRepository

/**
 * Deleting a role cascades into the accounts that hold it, below the account cache, so the whole account cache is
 * cleared after a delete (`auth-server/docs/adr/0012`).
 */
class AccountCacheEvictingRoleRepository(
    private val delegate: RoleRepository,
    private val accountCacheOperation: CacheOperation<String, String>
) : RoleRepository by delegate {

    override fun delete(role: String) {
        delegate.delete(role)
        accountCacheOperation.evictAll()
    }
}
