package com.vauthenticator.identity.password.adapter

import com.vauthenticator.identity.password.domain.AccountPasswords
import com.vauthenticator.platform.cache.CacheOperation

/**
 * A completed mandatory change writes the account below the account cache, so the account is evicted
 * (`auth-server/docs/adr/0012`). The cache holds no password, so a plain change leaves it.
 */
class AccountCacheEvictingAccountPasswords(
    private val delegate: AccountPasswords,
    private val accountCacheOperation: CacheOperation<String, String>
) : AccountPasswords by delegate {

    override fun completeMandatoryChange(username: String, hash: String) {
        try {
            delegate.completeMandatoryChange(username, hash)
        } finally {
            accountCacheOperation.evict(username)
        }
    }
}
