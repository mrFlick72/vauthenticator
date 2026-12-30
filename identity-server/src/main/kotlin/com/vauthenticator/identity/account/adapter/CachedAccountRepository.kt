package com.vauthenticator.identity.account.adapter

import com.vauthenticator.identity.account.domain.Account
import com.vauthenticator.identity.account.domain.AccountRepository
import com.vauthenticator.platform.cache.CacheContentConverter
import com.vauthenticator.platform.cache.CacheOperation

class CachedAccountRepository(
    private val cacheContentConverter: CacheContentConverter<Account>,
    private val cacheOperation: CacheOperation<String, String>,
    private val delegate: AccountRepository
) : AccountRepository by delegate {

    override fun accountFor(username: String): Account? =
        cacheOperation.get(username)
            ?.let { cacheContentConverter.getObjectFromCacheContentFor(it) }
            ?: delegate.accountFor(username)?.also {
                cacheOperation.put(
                    username,
                    cacheContentConverter.loadableContentIntoCacheFor(it)
                )
            }

    // evicts whatever the outcome, and after the write, so a later read loads what was written. A read that misses
    // before the write and stores after the eviction still leaves the old account until the ttl: no write starts from
    // the cache, since update reads the database.
    override fun update(username: String, change: (Account) -> Account): Account? =
        try {
            delegate.update(username, change)
        } finally {
            cacheOperation.evict(username)
        }

}
